package net.mildhope.nxtes.ai

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle

private val BULLET = Regex("""^(\s*)[-*+]\s+""")
private val NUMBERED = Regex("""^(\s*)(\d+)[.)]\s+""")
private val HEADING = Regex("""^#{1,6}\s+""")
private val RULE = Regex("""^\s*([-*_])\s*(\1\s*){2,}$""")

/** The markdown Claude writes in chat, as styled text: headings, lists, bold, italics and code. */
fun chatMarkdown(text: String): AnnotatedString = buildAnnotatedString {
    var inCode = false
    text.lines().forEachIndexed { i, raw ->
        if (raw.trimStart().startsWith("```")) {
            inCode = !inCode
            return@forEachIndexed
        }
        if (i > 0 && length > 0) append('\n')
        when {
            inCode -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) { append(raw) }
            RULE.matches(raw) -> append("—")
            HEADING.containsMatchIn(raw) -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { inline(raw.replace(HEADING, "")) }
            BULLET.containsMatchIn(raw) -> {
                val m = BULLET.find(raw)!!
                append(m.groupValues[1]); append("• ")
                inline(raw.substring(m.range.last + 1))
            }
            NUMBERED.containsMatchIn(raw) -> {
                val m = NUMBERED.find(raw)!!
                append(m.groupValues[1]); append(m.groupValues[2]); append(". ")
                inline(raw.substring(m.range.last + 1))
            }
            else -> inline(raw)
        }
    }
}

private fun AnnotatedString.Builder.inline(line: String) {
    var i = 0
    while (i < line.length) {
        val rest = line.substring(i)
        val span = when {
            rest.startsWith("**") || rest.startsWith("__") -> rest.take(2) to SpanStyle(fontWeight = FontWeight.Bold)
            rest.startsWith("`") -> "`" to SpanStyle(fontFamily = FontFamily.Monospace)
            (rest.startsWith("*") || rest.startsWith("_")) && rest.length > 1 && !rest[1].isWhitespace() &&
                (i == 0 || !line[i - 1].isLetterOrDigit()) -> rest.take(1) to SpanStyle(fontStyle = FontStyle.Italic)
            else -> null
        }
        if (span != null) {
            val (mark, style) = span
            val end = line.indexOf(mark, i + mark.length)
            if (end > i + mark.length) {
                withStyle(style) {
                    if (mark == "`") append(line.substring(i + 1, end)) else inline(line.substring(i + mark.length, end))
                }
                i = end + mark.length
                continue
            }
        }
        append(line[i])
        i++
    }
}
