package com.topjohnwu.magisk.core.checks

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.CancellationException
import java.util.zip.CRC32
import java.util.zip.ZipFile

enum class ZipProblem { BROKEN, MISSING, AMBIGUOUS, INVALID, LIMIT, SPACE }
class ZipFailure(val reason: ZipProblem) : IOException(reason.name)
data class ModuleReview(val id: String, val name: String, val author: String, val version: String,
    val versionCode: Int?, val bytes: Long, val expanded: Long)

object ModuleReviewer {
    const val MAX_INPUT = 512L * 1024 * 1024
    private const val MAX_EXPANDED = 1536L * 1024 * 1024
    private fun fail(p: ZipProblem): Nothing = throw ZipFailure(p)

    fun review(file: File, available: Long, check: () -> Unit = {}): ModuleReview {
        try {
            if (file.length() > MAX_INPUT) fail(ZipProblem.LIMIT)
            ZipFile(file).use { zip ->
                if (zip.size() > 20000) fail(ZipProblem.LIMIT)
                val all = zip.entries().asSequence().toList()
                val props = all.filter { it.name.substringAfterLast('/').equals("module.prop", true) }
                if (props.size > 1) fail(ZipProblem.AMBIGUOUS)
                if (props.singleOrNull()?.name != "module.prop") fail(ZipProblem.MISSING)
                val seen = HashSet<String>()
                var total = 0L
                val buffer = ByteArray(65536)
                val description = ByteArrayOutputStream()
                for (entry in all) {
                    check()
                    if (!seen.add(entry.name)) fail(ZipProblem.AMBIGUOUS)
                    if (entry.isDirectory) continue
                    val prop = entry.name == "module.prop"
                    if (entry.size < 0 || entry.crc < 0) fail(ZipProblem.BROKEN)
                    if (entry.size > MAX_EXPANDED - total || (prop && entry.size > 65536)) fail(ZipProblem.LIMIT)
                    if (total + entry.size > available) fail(ZipProblem.SPACE)
                    val crc = CRC32()
                    var count = 0L
                    zip.getInputStream(entry).use { data ->
                        while (true) {
                            check()
                            val n = data.read(buffer)
                            if (n < 0) break
                            count += n
                            if (count > entry.size) fail(ZipProblem.BROKEN)
                            crc.update(buffer, 0, n)
                            if (prop) description.write(buffer, 0, n)
                        }
                    }
                    if (count != entry.size || crc.value != entry.crc) fail(ZipProblem.BROKEN)
                    total += count
                }
                val fields = mutableMapOf<String, String>()
                for (line in description.toString("UTF-8").removePrefix("\uFEFF").lineSequence()) {
                    if ('=' !in line || line.trimStart().startsWith('#')) continue
                    val key = line.substringBefore('=').trim()
                    if (key !in setOf("id","name","author","version","versionCode")) continue
                    if (key in fields) fail(ZipProblem.AMBIGUOUS)
                    fields[key] = line.substringAfter('=').trim()
                        .filterNot { it.isISOControl() || it.category == CharCategory.FORMAT }
                }
                val id = fields["id"] ?: fail(ZipProblem.INVALID)
                if (!id.matches(Regex("[a-zA-Z][a-zA-Z0-9._-]{0,127}"))) fail(ZipProblem.INVALID)
                fun field(key: String) = fields[key].orEmpty().take(100).ifBlank { "—" }
                return ModuleReview(id, field("name"), field("author"), field("version"),
                    fields["versionCode"]?.toIntOrNull()?.takeIf { it >= 0 }, file.length(), total)
            }
        } catch (e: ZipFailure) {
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            fail(ZipProblem.BROKEN)
        }
    }
}
