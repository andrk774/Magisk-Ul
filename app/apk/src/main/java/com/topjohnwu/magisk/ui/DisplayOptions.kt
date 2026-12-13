package com.topjohnwu.magisk.ui

internal data class DisplayOptions(
    val black: Boolean = false,
    val contrast: Boolean = false,
    val reducedMotion: Boolean = false,
    val compactHome: Boolean = false,
    val textSize: Int = 0,
) {
    fun encode() = listOf("display-v1", black, contrast, reducedMotion, compactHome, textSize)
        .joinToString("|")

    companion object {
        fun decode(text: String): DisplayOptions? {
            if (text.length > 80) return null
            val p = text.trim().split('|')
            if (p.size != 6 || p[0] != "display-v1") return null
            val result = DisplayOptions(
                p[1].toBooleanStrictOrNull() ?: return null,
                p[2].toBooleanStrictOrNull() ?: return null,
                p[3].toBooleanStrictOrNull() ?: return null,
                p[4].toBooleanStrictOrNull() ?: return null,
                p[5].toIntOrNull()?.takeIf { it in 0..2 } ?: return null,
            )
            return result.takeIf { it.encode() == text.trim() }
        }
    }
}

internal fun useTwoColumns(expanded: Boolean, fold: Boolean, fontScale: Float) =
    fold || (expanded && fontScale < 1.5f)

internal fun choiceLabel(items: List<String>, selected: Int) = items.getOrNull(selected).orEmpty()
