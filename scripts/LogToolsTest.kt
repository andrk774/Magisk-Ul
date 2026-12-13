package com.topjohnwu.magisk.ui.log

fun main() {
    val raw = "header\n03-02 14:05:22.123  8  9 E : SECRET abc\r\n  line  \n" +
        "03-02 14:05:24.123  8  9 I : ok"
    val rows = MagiskLogParser.parse(raw)
    check(rows.size == 3 && rows[1].message == "SECRET abc\n  line")
    check(filterEntries(rows, "ABC", true).single() == rows[1])
    check(filterEntries(rows, "ok", true).isEmpty())
    check(filterEntries(rows, "", false) === rows)
    for (json in listOf(true, false)) {
        val text = issueSummary(rows, 28, json)
        check(!text.contains("SECRET") && !text.contains("03-02"))
        if (json) check(text.contains("\"E\": 1") && text.contains("\"other\": 1"))
    }
    check(digestFile("abc".byteInputStream()) ==
        "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
    check(MagiskLogParser.parse(" \r\n").isEmpty())
    val big = MagiskLogParser.parse(raw + "\nabc".repeat(100000))
    check(big.last().message.length == 400002)
    println("Parser, 100000 continuations, filters, aggregate exports and SHA-256 OK")
    val stream = object : java.io.InputStream() {
        var left = (1L shl 32) + 1
        override fun read() = error("Expected buffered reads")
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (left == 0L) return -1
            val n = minOf(left, len.toLong()).toInt()
            b.fill(0, off, off + n)
            left -= n
            return n
        }
    }
    check(digestFile(stream) == "fbb82f7b353676bb562eb82157fcf0ea42c36492ca13ee56dbf82c08b6802c5c")
    println("SHA-256 of 4294967297 zero bytes OK")
    var count = 0
    val cancelled = runCatching {
        MagiskLogParser.parse(raw.repeat(1000)) {
            if (++count == 3) throw java.util.concurrent.CancellationException()
        }
    }
    check(cancelled.exceptionOrNull() is java.util.concurrent.CancellationException)
    val sample = (raw + "\n").repeat(1000)
    repeat(150) {
        val parsed = MagiskLogParser.parse(sample)
        check(filterEntries(parsed, "abc", true).size == 1000)
        check(!issueSummary(parsed, 28, true).contains("SECRET"))
    }
    println("PASS cancellation and 150 log read/filter/export cycles")
}
