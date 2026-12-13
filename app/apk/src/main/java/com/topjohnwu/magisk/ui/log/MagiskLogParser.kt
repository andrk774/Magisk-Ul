package com.topjohnwu.magisk.ui.log

data class MagiskLogEntry(
    val timestamp: String = "",
    val pid: Int = 0,
    val tid: Int = 0,
    val level: Char = 'I',
    val message: String = "",
    val isParsed: Boolean = false,
)

object MagiskLogParser {

    // Logcat format: "MM-DD HH:MM:SS.mmm  PID  TID LEVEL TAG     : message"
    // Magisk log format: "MM-DD HH:MM:SS.mmm  PID  TID LEVEL : message"
    private val logRegex = Regex(
        """(\d{2}-\d{2}\s+\d{2}:\d{2}:\d{2}\.\d{3})\s+(\d+)\s+(\d+)\s+([VDIWEF])\s+(?::\s*)?(.*)"""
    )

    fun parse(raw: String, checkActive: () -> Unit = {}): List<MagiskLogEntry> {
        if (raw.isBlank()) return emptyList()

        val lines = raw.lineSequence()
        val result = mutableListOf<MagiskLogEntry>()

        var continuation: StringBuilder? = null
        fun finishEntry() {
            val text = continuation ?: return
            result[result.lastIndex] = result.last().copy(message = text.toString())
            continuation = null
        }
        for ((index, line) in lines.withIndex()) {
            if (index % 128 == 0) checkActive()
            if (line.isBlank()) continue

            val match = logRegex.find(line)
            if (match != null) {
                finishEntry()
                result.add(
                    MagiskLogEntry(
                        timestamp = match.groupValues[1],
                        pid = match.groupValues[2].toIntOrNull() ?: 0,
                        tid = match.groupValues[3].toIntOrNull() ?: 0,
                        level = match.groupValues[4].firstOrNull() ?: 'I',
                        message = match.groupValues[5],
                        isParsed = true,
                    )
                )
            } else if (result.isNotEmpty() && result.last().isParsed) {
                val buffer = continuation ?: StringBuilder(result.last().message).also {
                    continuation = it
                }
                buffer.append('\n').append(line.trimEnd())
            } else {
                result.add(
                    MagiskLogEntry(message = line.trimEnd())
                )
            }
        }
        finishEntry()
        return result
    }
}
