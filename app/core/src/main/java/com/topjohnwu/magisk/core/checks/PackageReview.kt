package com.topjohnwu.magisk.core.checks

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import com.android.apksig.ApkVerifier
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.CancellationException

enum class Verdict { MATCH, ROTATION, FOREIGN_PACKAGE, FOREIGN_SIGNER, INVALID, NO_SPACE, OVERSIZE, IO }
class ReviewFailure(val verdict: Verdict) : IOException(verdict.name)

object PackageReview {
    val lastRejection = kotlinx.coroutines.flow.MutableStateFlow<Verdict?>(null)
    fun compare(
        current: Set<String>, candidate: Set<String>, samePackage: Boolean,
        api: Int, ancestorsWithData: Set<String> = emptySet()
    ): Verdict = when {
        !samePackage -> Verdict.FOREIGN_PACKAGE
        current.isEmpty() || candidate.isEmpty() -> Verdict.INVALID
        current == candidate -> Verdict.MATCH
        api >= 28 && current.size == 1 && candidate.size == 1 &&
            current.single() in ancestorsWithData -> Verdict.ROTATION
        else -> Verdict.FOREIGN_SIGNER
    }

    fun fingerprint(data: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }

    @Suppress("DEPRECATION")
    private fun signers(info: PackageInfo): Set<String> {
        val keys = if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else info.signatures
        return keys?.map { fingerprint(it.toByteArray()) }?.toSet().orEmpty()
    }

    @Suppress("DEPRECATION")
    private fun flags() = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES
        else PackageManager.GET_SIGNATURES

    @Suppress("DEPRECATION")
    fun installed(context: Context) = signers(
        context.packageManager.getPackageInfo(context.packageName, flags())
    )

    fun verify(context: Context, file: File): Verdict {
        try {
            val info = context.packageManager.getPackageArchiveInfo(file.path, flags()) ?: return Verdict.INVALID
            if (info.packageName != context.packageName) return Verdict.FOREIGN_PACKAGE
            val api = Build.VERSION.SDK_INT
            val result = ApkVerifier.Builder(file).setMinCheckedPlatformVersion(api)
                .setMaxCheckedPlatformVersion(api).build().verify()
            if (!result.isVerified) return Verdict.INVALID
            val candidate = result.signerCertificates.map { fingerprint(it.encoded) }.toSet()
            if (candidate != signers(info)) return Verdict.INVALID
            val lineage = result.signingCertificateLineage
            val ancestors = if (api >= 28 && lineage != null && candidate.size == 1 &&
                lineage.isCertificateLatestInLineage(result.signerCertificates.single())) {
                lineage.certificatesInLineage.filter { lineage.getSignerCapabilities(it).hasInstalledData() }
                    .map { fingerprint(it.encoded) }.toSet()
            } else emptySet()
            return compare(installed(context), candidate, true, api, ancestors)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return Verdict.INVALID
        } catch (_: LinkageError) {
            return Verdict.INVALID
        }
    }
}

// Checks are read-only. Do not count reclaimable cache or ask Android to evict other data.
fun reviewBudget(folder: File) =
    (android.os.StatFs(folder.path).availableBytes - 8L * 1024 * 1024).coerceAtLeast(0L)

// Copy once into private storage. All later checks and consumers see the same bytes.
fun stageFile(input: InputStream, target: File, maxBytes: Long, check: () -> Unit = {}) {
    input.use { src ->
        val folder = requireNotNull(target.parentFile)
        try {
            target.outputStream().use { output ->
                val buffer = ByteArray(65536)
                var size = 0L
                var available = 0L
                while (true) {
                    check()
                    val n = src.read(buffer)
                    if (n < 0) break
                    size += n
                    if (size > maxBytes) throw ReviewFailure(Verdict.OVERSIZE)
                    if (size == n.toLong()) available = reviewBudget(folder)
                    if (n > available) throw ReviewFailure(Verdict.NO_SPACE)
                    output.write(buffer, 0, n)
                    available -= n
                }
            }
        } catch (e: IOException) {
            if (e !is ReviewFailure &&
                (e.cause as? android.system.ErrnoException)?.errno == android.system.OsConstants.ENOSPC
            ) {
                throw ReviewFailure(Verdict.NO_SPACE).also { it.initCause(e) }
            }
            throw e
        }
    }
}
