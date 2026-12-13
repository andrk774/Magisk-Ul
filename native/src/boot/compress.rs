use crate::ffi::FileFormat;
use crate::format::{check_fmt, detect_bcj_filter};
use base::nix::fcntl::OFlag;
use base::{Chunker, FileOrStd, LoggedResult, Utf8CStr, Utf8CString, WriteExt, log_err};
use bzip2::Compression as BzCompression;
use bzip2::read::MultiBzDecoder;
use bzip2::write::BzEncoder;
use flate2::Compression as GzCompression;
use flate2::read::MultiGzDecoder;
use flate2::write::GzEncoder;
use lz4::block::CompressionMode;
use lz4::liblz4::BlockChecksum;
use lz4::{
    BlockMode, BlockSize, ContentChecksum, Decoder as LZ4FrameDecoder, Encoder as LZ4FrameEncoder,
    EncoderBuilder as LZ4FrameEncoderBuilder,
};
use lzma_rust2::{CheckType, LzmaOptions, LzmaReader, LzmaWriter, XzOptions, XzReader, XzWriter};
use std::cmp::min;
use std::fs::File;
use std::io::{Cursor, Read, Write};
use std::mem::ManuallyDrop;
use std::ops::DerefMut;
use std::os::fd::{AsRawFd, FromRawFd, RawFd};
use std::os::unix::fs::MetadataExt;

pub trait WriteFinish<W: Write>: Write {
    fn finish(self: Box<Self>) -> std::io::Result<W>;
}

// Boilerplate for existing types

macro_rules! finish_impl {
    ($($t:ty),*) => {$(
        impl<W: Write> WriteFinish<W> for $t {
            fn finish(self: Box<Self>) -> std::io::Result<W> {
                Self::finish(*self)
            }
        }
    )*}
}

finish_impl!(GzEncoder<W>, BzEncoder<W>, XzWriter<W>, LzmaWriter<W>);

impl<W: Write> WriteFinish<W> for LZ4FrameEncoder<W> {
    fn finish(self: Box<Self>) -> std::io::Result<W> {
        let (w, r) = Self::finish(*self);
        r?;
        Ok(w)
    }
}

// LZ4BlockArchive format
//
// len:  |   4   |          4            |           n           | ... |           4             |
// data: | magic | compressed block size | compressed block data | ... | total uncompressed size |

// LZ4BlockEncoder

const LZ4_BLOCK_SIZE: usize = 0x800000;
const LZ4HC_CLEVEL_MAX: i32 = 12;
const LZ4_MAGIC: u32 = 0x184c2102;

struct LZ4BlockEncoder<W: Write> {
    write: W,
    chunker: Chunker,
    out_buf: Box<[u8]>,
    total: u32,
    started: bool,
    is_lg: bool,
}

impl<W: Write> LZ4BlockEncoder<W> {
    fn new(write: W, is_lg: bool) -> Self {
        let out_sz = lz4::block::compress_bound(LZ4_BLOCK_SIZE).unwrap_or(LZ4_BLOCK_SIZE);
        LZ4BlockEncoder {
            write,
            chunker: Chunker::new(LZ4_BLOCK_SIZE),
            // SAFETY: all bytes will be initialized before it is used
            out_buf: unsafe { Box::new_uninit_slice(out_sz).assume_init() },
            total: 0,
            started: false,
            is_lg,
        }
    }

    fn encode_block(write: &mut W, out_buf: &mut [u8], chunk: &[u8]) -> std::io::Result<()> {
        let compressed_size = lz4::block::compress_to_buffer(
            chunk,
            Some(CompressionMode::HIGHCOMPRESSION(LZ4HC_CLEVEL_MAX)),
            false,
            out_buf,
        )?;
        let block_size = compressed_size as u32;
        write.write_pod(&block_size)?;
        write.write_all(&out_buf[..compressed_size])
    }
}

impl<W: Write> Write for LZ4BlockEncoder<W> {
    fn write(&mut self, buf: &[u8]) -> std::io::Result<usize> {
        self.write_all(buf)?;
        Ok(buf.len())
    }

    fn flush(&mut self) -> std::io::Result<()> {
        Ok(())
    }

    fn write_all(&mut self, mut buf: &[u8]) -> std::io::Result<()> {
        if !self.started {
            self.write.write_pod(&LZ4_MAGIC)?;
            self.started = true;
        }

        self.total += buf.len() as u32;
        while !buf.is_empty() {
            let (b, chunk) = self.chunker.add_data(buf);
            buf = b;
            if let Some(chunk) = chunk {
                Self::encode_block(&mut self.write, &mut self.out_buf, chunk)?;
            }
        }
        Ok(())
    }
}

impl<W: Write> WriteFinish<W> for LZ4BlockEncoder<W> {
    fn finish(mut self: Box<Self>) -> std::io::Result<W> {
        if !self.started {
            self.write.write_pod(&LZ4_MAGIC)?;
        }
        let chunk = self.chunker.get_available();
        if !chunk.is_empty() {
            Self::encode_block(&mut self.write, &mut self.out_buf, chunk)?;
        }
        if self.is_lg {
            self.write.write_pod(&self.total)?;
        }
        Ok(self.write)
    }
}

// LZ4BlockDecoder

struct LZ4BlockDecoder<R: Read> {
    read: R,
    in_buf: Box<[u8]>,
    out_buf: Box<[u8]>,
    out_len: usize,
    out_pos: usize,
}

impl<R: Read> LZ4BlockDecoder<R> {
    fn new(read: R) -> Self {
        let compressed_sz = lz4::block::compress_bound(LZ4_BLOCK_SIZE).unwrap_or(LZ4_BLOCK_SIZE);
        Self {
            read,
            in_buf: unsafe { Box::new_uninit_slice(compressed_sz).assume_init() },
            out_buf: unsafe { Box::new_uninit_slice(LZ4_BLOCK_SIZE).assume_init() },
            out_len: 0,
            out_pos: 0,
        }
    }
}

impl<R: Read> Read for LZ4BlockDecoder<R> {
    fn read(&mut self, buf: &mut [u8]) -> std::io::Result<usize> {
        if self.out_pos == self.out_len {
            // Legacy streams can end immediately after the magic. A partially
            // read length, however, is not a clean end of stream.
            let block_size = loop {
                let mut field = [0u8; 4];
                if self.read.read(&mut field[..1])? == 0 {
                    return Ok(0);
                }
                self.read.read_exact(&mut field[1..])?;
                let size = u32::from_le_bytes(field);
                if size != LZ4_MAGIC {
                    break size as usize;
                }
            };

            if block_size > self.in_buf.len() {
                // This may be the LG format trailer, EOF
                return Ok(0);
            }

            // Read the entire compressed block
            let compressed_block = &mut self.in_buf[..block_size];
            let len = self.read.read(compressed_block)?;
            if len == 0 {
                // An LG stream may end with its uncompressed size.
                return Ok(0);
            }
            self.read.read_exact(&mut compressed_block[len..])?;

            self.out_len = lz4::block::decompress_to_buffer(
                compressed_block,
                Some(LZ4_BLOCK_SIZE as i32),
                &mut self.out_buf,
            )?;
            self.out_pos = 0;
        }
        let copy_len = min(buf.len(), self.out_len - self.out_pos);
        buf[..copy_len].copy_from_slice(&self.out_buf[self.out_pos..self.out_pos + copy_len]);
        self.out_pos += copy_len;
        Ok(copy_len)
    }
}

// Top-level APIs

pub fn get_encoder<'a, W: Write + 'a>(
    format: FileFormat,
    w: W,
) -> std::io::Result<Box<dyn WriteFinish<W> + 'a>> {
    Ok(match format {
        FileFormat::XZ => {
            let mut opt = XzOptions::with_preset(6);
            opt.set_check_sum_type(CheckType::Crc32);
            Box::new(XzWriter::new(w, opt)?)
        }
        FileFormat::LZMA => Box::new(LzmaWriter::new_use_header(
            w,
            &LzmaOptions::with_preset(6),
            None,
        )?),
        FileFormat::BZIP2 => Box::new(BzEncoder::new(w, BzCompression::best())),
        FileFormat::LZ4 => {
            let encoder = LZ4FrameEncoderBuilder::new()
                .block_size(BlockSize::Max4MB)
                .block_mode(BlockMode::Independent)
                .checksum(ContentChecksum::ChecksumEnabled)
                .block_checksum(BlockChecksum::BlockChecksumEnabled)
                .level(9)
                .auto_flush(true)
                .build(w)?;
            Box::new(encoder)
        }
        FileFormat::LZ4_LEGACY => Box::new(LZ4BlockEncoder::new(w, false)),
        FileFormat::LZ4_LG => Box::new(LZ4BlockEncoder::new(w, true)),
        FileFormat::GZIP => Box::new(GzEncoder::new(w, GzCompression::best())),
        _ => unreachable!(),
    })
}

pub fn get_encoder_bcj_detection<'a, W: Write + 'a>(
    format: FileFormat,
    w: W,
    in_bytes: &[u8],
) -> std::io::Result<Box<dyn WriteFinish<W> + 'a>> {
    if format == FileFormat::XZ {
        let mut opt = XzOptions::with_preset(6);
        opt.set_check_sum_type(CheckType::Crc32);
        if let Some(filter) = detect_bcj_filter(in_bytes) {
            opt.prepend_pre_filter(filter, 0);
        }
        Ok(Box::new(XzWriter::new(w, opt)?))
    } else {
        get_encoder(format, w)
    }
}

pub fn get_decoder<'a, R: Read + 'a>(
    format: FileFormat,
    r: R,
) -> std::io::Result<Box<dyn Read + 'a>> {
    Ok(match format {
        FileFormat::XZ => Box::new(XzReader::new(r, true)),
        FileFormat::LZMA => Box::new(LzmaReader::new_mem_limit(r, u32::MAX, None)?),
        FileFormat::BZIP2 => Box::new(MultiBzDecoder::new(r)),
        FileFormat::LZ4 => Box::new(LZ4FrameDecoder::new(r)?),
        FileFormat::LZ4_LG | FileFormat::LZ4_LEGACY => Box::new(LZ4BlockDecoder::new(r)),
        FileFormat::GZIP => Box::new(MultiGzDecoder::new(r)),
        _ => unreachable!(),
    })
}

// C++ FFI

pub fn compress_bytes(format: FileFormat, in_bytes: &[u8], out_fd: RawFd) {
    let mut out_file = unsafe { ManuallyDrop::new(File::from_raw_fd(out_fd)) };

    let _ = || -> LoggedResult<()> {
        let mut encoder = get_encoder_bcj_detection(format, out_file.deref_mut(), in_bytes)?;
        std::io::copy(&mut Cursor::new(in_bytes), encoder.deref_mut())?;
        encoder.finish()?;
        Ok(())
    }();
}

pub fn decompress_bytes(format: FileFormat, in_bytes: &[u8], out_fd: RawFd) -> bool {
    let mut out_file = unsafe { ManuallyDrop::new(File::from_raw_fd(out_fd)) };

    (|| -> LoggedResult<()> {
        let mut decoder = get_decoder(format, in_bytes)?;
        std::io::copy(decoder.as_mut(), out_file.deref_mut())?;
        Ok(())
    })()
    .is_ok()
}

// Command-line entry points

// In automatic naming mode the input is removed after success. Never publish
// a partial replacement, even if decoding fails at the end of a later member.
fn write_result(
    input: &File,
    infile: &Utf8CStr,
    outfile: &Utf8CStr,
    replace_input: bool,
    produce: impl FnOnce(&File) -> LoggedResult<()>,
) -> LoggedResult<()> {
    if !replace_input {
        if outfile == "-" {
            return produce(FileOrStd::StdOut.as_file());
        }
        let file = outfile.create(OFlag::O_WRONLY, 0o644)?;
        let dst = file.metadata()?;
        if dst.is_file() {
            let src = input.metadata()?;
            if (src.dev(), src.ino()) == (dst.dev(), dst.ino()) {
                return log_err!("Input and output refer to the same file");
            }
            // The 32-bit static runtime does not pass both halves of off64_t
            // on i686. Use the single-word syscall for a zero length.
            #[cfg(target_arch = "x86")]
            {
                // SAFETY: file owns the checked descriptor throughout this call.
                if unsafe { base::libc::syscall(base::libc::SYS_ftruncate, file.as_raw_fd(), 0i32) }
                    < 0
                {
                    return Err(std::io::Error::last_os_error().into());
                }
            }
            #[cfg(not(target_arch = "x86"))]
            file.set_len(0)?;
        }
        return produce(&file);
    }

    let tmp = Utf8CString::from(format!("{outfile}.tmp.{}", std::process::id()));
    let file = tmp.create(OFlag::O_WRONLY | OFlag::O_EXCL, 0o644)?;
    let result = (|| -> LoggedResult<()> {
        produce(&file)?;
        // The static runtime has syscall but no fsync wrapper.
        // SAFETY: file owns a valid descriptor until the following drop.
        if unsafe { base::libc::syscall(base::libc::SYS_fsync, file.as_raw_fd()) } < 0 {
            return Err(std::io::Error::last_os_error().into());
        }
        drop(file);
        tmp.rename_to(outfile)?;
        Ok(())
    })();
    if result.is_err() {
        tmp.remove().ok();
    }
    result?;
    infile.remove()?;
    Ok(())
}

pub(crate) fn decompress_cmd(infile: &Utf8CStr, outfile: Option<&Utf8CStr>) -> LoggedResult<()> {
    let in_std = infile == "-";

    let mut buf = [0u8; 4096];

    let input = if in_std {
        FileOrStd::StdIn
    } else {
        FileOrStd::File(infile.open(OFlag::O_RDONLY)?)
    };

    // A pipe can return the header in multiple pieces. Format detection
    // needs at most 14 bytes, including the empty BZIP2 trailer.
    let mut len = 0;
    while len < 14 {
        match input.as_file().read(&mut buf[len..]) {
            Ok(0) => break,
            Ok(n) => len += n,
            Err(e) if e.kind() == std::io::ErrorKind::Interrupted => continue,
            Err(e) => return Err(e.into()),
        }
    }
    let buf = &buf[..len];

    let format = check_fmt(buf);

    eprintln!("Detected format: {format}");

    if !format.is_compressed() {
        return log_err!("Input file is not a supported type!");
    }

    // If user did not provide outfile, infile has to be either
    // <path>.[ext], or "-". Outfile will be either <path> or "-".
    // If the input does not have proper format, abort.

    let automatic = outfile.is_none() && !in_std;
    let default_out;
    let dest = if let Some(path) = outfile {
        path
    } else if in_std {
        base::cstr!("-")
    } else {
        let Some((path, ext)) = infile.rsplit_once('.') else {
            return log_err!("Missing archive extension");
        };
        if path.is_empty() || ext != format.ext() {
            return log_err!("Input file is not a supported type!");
        }
        default_out = Utf8CString::from(path);
        eprintln!("Decompressing to [{default_out}]");
        &default_out
    };

    let mut decoder = get_decoder(format, Cursor::new(buf).chain(input.as_file()))?;
    write_result(input.as_file(), infile, dest, automatic, |mut output| {
        std::io::copy(decoder.as_mut(), &mut output)?;
        Ok(())
    })
}

pub(crate) fn compress_cmd(
    method: FileFormat,
    infile: &Utf8CStr,
    outfile: Option<&Utf8CStr>,
) -> LoggedResult<()> {
    let in_std = infile == "-";

    let input = if in_std {
        FileOrStd::StdIn
    } else {
        FileOrStd::File(infile.open(OFlag::O_RDONLY)?)
    };

    let automatic = outfile.is_none() && !in_std;
    let default_out;
    let dest = if let Some(path) = outfile {
        path
    } else if in_std {
        base::cstr!("-")
    } else {
        default_out = Utf8CString::from(format!("{infile}.{}", method.ext()));
        eprintln!("Compressing to [{default_out}]");
        &default_out
    };

    let mut buf = [0u8; 4096];
    let len = input.as_file().read(&mut buf)?;
    let buf = &buf[..len];

    write_result(input.as_file(), infile, dest, automatic, |output| {
        let mut encoder = get_encoder_bcj_detection(method, output, buf)?;
        let mut reader = Cursor::new(buf).chain(input.as_file());
        std::io::copy(&mut reader, encoder.as_mut())?;
        encoder.finish()?;
        Ok(())
    })
}
