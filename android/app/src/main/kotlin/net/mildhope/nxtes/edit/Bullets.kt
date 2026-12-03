package net.mildhope.nxtes.edit

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

/** Bulleted lines in a text box: each starts with [MARK]. */
object Bullets {
    const val MARK = "• "

    private fun lineStart(text: String, at: Int) = text.lastIndexOf('\n', at - 1) + 1

    /** Whether the line the cursor is on is bulleted. */
    fun on(value: TextFieldValue) = value.text.startsWith(MARK, lineStart(value.text, value.selection.min))

    /** Bullets the lines the selection touches, or unbullets them when they all are. */
    fun toggle(value: TextFieldValue): TextFieldValue {
        val text = value.text
        val starts = generateSequence(lineStart(text, value.selection.min)) { s ->
            text.indexOf('\n', s).takeIf { it in 0 until value.selection.max }?.plus(1)
        }.toList()
        val remove = starts.all { text.startsWith(MARK, it) }
        val out = StringBuilder(text)
        var a = value.selection.start
        var b = value.selection.end
        starts.asReversed().forEach { s ->
            if (remove) {
                out.delete(s, s + MARK.length)
                if (a > s) a = maxOf(s, a - MARK.length)
                if (b > s) b = maxOf(s, b - MARK.length)
            } else if (!text.startsWith(MARK, s)) {
                out.insert(s, MARK)
                if (a >= s) a += MARK.length
                if (b >= s) b += MARK.length
            }
        }
        return TextFieldValue(out.toString(), TextRange(a, b))
    }

    /** After a line break typed at the end of a bulleted line, bullets the new line; on an empty bullet it ends the list. */
    fun afterTyping(old: TextFieldValue, new: TextFieldValue): TextFieldValue {
        val c = new.selection.start
        if (!new.selection.collapsed || new.text.length != old.text.length + 1 || c < 1 || new.text[c - 1] != '\n') return new
        if (new.text.removeRange(c - 1, c) != old.text) return new
        val s = lineStart(new.text, c - 1)
        val line = new.text.substring(s, c - 1)
        if (!line.startsWith(MARK)) return new
        if (line == MARK) return TextFieldValue(old.text.removeRange(s, s + MARK.length), TextRange(s))
        return TextFieldValue(new.text.substring(0, c) + MARK + new.text.substring(c), TextRange(c + MARK.length))
    }
}
