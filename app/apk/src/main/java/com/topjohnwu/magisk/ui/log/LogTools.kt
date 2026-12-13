package com.topjohnwu.magisk.ui.log

import java.io.InputStream
import java.security.MessageDigest

internal fun filterEntries(
    entries: List<MagiskLogEntry>,
    query: String,
    warningsOnly: Boolean,
    checkActive: () -> Unit = {},
): List<MagiskLogEntry> {
    val term = query.trim()
    if (term.isEmpty() && !warningsOnly) return entries
    return entries.filterIndexed { index, entry ->
        if (index % 128 == 0) checkActive()
        (!warningsOnly || entry.level in "WEF") &&
            (term.isEmpty() || entry.message.contains(term, ignoreCase = true) ||
                entry.timestamp.contains(term))
    }
}

// Only aggregate counters. Never interpolate messages, device identifiers or file paths.
internal fun issueSummary(entries: List<MagiskLogEntry>, sdk: Int, json: Boolean): String {
    val totals = linkedMapOf("androidApi" to sdk, "entries" to entries.size)
    for (level in "VDIWEF") totals[level.toString()] = 0
    totals["other"] = 0
    for (entry in entries) {
        val key = if (entry.isParsed && entry.level in "VDIWEF") entry.level.toString() else "other"
        totals[key] = totals.getValue(key) + 1
    }
    return if (json) totals.entries.joinToString(", ", "{", "}") { "\"${it.key}\": ${it.value}" }
    else totals.entries.joinToString("\n") { "${it.key} = ${it.value}" }
}

internal fun digestFile(input: InputStream, checkActive: () -> Unit = {}): String {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(65536)
    while (true) {
        checkActive()
        val n = input.read(buffer)
        if (n < 0) break
        digest.update(buffer, 0, n)
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}
