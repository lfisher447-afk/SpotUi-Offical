package com.music.echo.metadata.cleaner

/**
 * Decodes HTML entities and drops orphan entity fragments (e.g., "Sabin Rai, amp; The Pharaoh")
 * from YouTube Music / InnerTube API display text at the parse boundary.
 */
object ApiText {
    private val numericEntityRegex = Regex("&#(x?[0-9a-fA-F]+);")
    private val orphanAmpRegex = Regex("""(?i)(?:^|(?<=[\s,;/|(\-]))amp;(?=\s|$|[,\-)/|])""")
    private val orphanQuotRegex = Regex("""(?i)(?:^|(?<=[\s,;/|(\-]))quot;(?=\s|$|[,\-)/|])""")
    private val multiSpaceRegex = Regex("""\s{2,}""")

    private val namedEntities = mapOf(
        "&amp;" to "&",
        "&AMP;" to "&",
        "&quot;" to "\"",
        "&QUOT;" to "\"",
        "&apos;" to "'",
        "&#39;" to "'",
        "&#039;" to "'",
        "&lt;" to "<",
        "&gt;" to ">",
        "&nbsp;" to " ",
        "&ndash;" to "–",
        "&mdash;" to "—",
        "&hellip;" to "…",
    )

    fun clean(raw: String?): String {
        if (raw.isNullOrEmpty()) return ""
        var text: String = raw
        // Decode up to 2 passes to handle double-encoded "&amp;amp;" cleanly.
        repeat(2) {
            var updated = text
            for ((entity, replacement) in namedEntities) {
                if (updated.contains(entity)) {
                    updated = updated.replace(entity, replacement)
                }
            }
            updated = numericEntityRegex.replace(updated) { match ->
                val token = match.groupValues[1]
                val codePoint = if (token.startsWith("x", ignoreCase = true)) {
                    token.substring(1).toIntOrNull(16)
                } else {
                    token.toIntOrNull(10)
                }
                if (codePoint != null && Character.isValidCodePoint(codePoint)) {
                    String(Character.toChars(codePoint))
                } else {
                    match.value
                }
            }
            if (updated == text) return@repeat
            text = updated
        }
        text = orphanAmpRegex.replace(text, "&")
        text = orphanQuotRegex.replace(text, "\"")
        // Clean stray ", & " or " & , " artifacts left when YouTube split runs around "&amp;"
        text = text.replace(", & ", " & ")
            .replace(" , ", ", ")
            .replace(multiSpaceRegex, " ")
            .trim()
        return text
    }
}
