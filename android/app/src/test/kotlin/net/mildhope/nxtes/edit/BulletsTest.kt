package net.mildhope.nxtes.edit

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.junit.Assert.assertEquals
import org.junit.Test

class BulletsTest {
    private fun v(text: String, at: Int = text.length) = TextFieldValue(text, TextRange(at))

    @Test
    fun toggleBulletsAndUnbulletsTheCursorLine() {
        val on = Bullets.toggle(v("um\ndois", 4))
        assertEquals("um\n• dois", on.text)
        assertEquals(TextRange(6), on.selection)
        assertEquals("um\ndois", Bullets.toggle(on).text)
    }

    @Test
    fun toggleCoversEveryLineTheSelectionTouches() {
        val on = Bullets.toggle(TextFieldValue("a\nb\nc", TextRange(0, 3)))
        assertEquals("• a\n• b\nc", on.text)
    }

    @Test
    fun enterAfterABulletStartsAnother() {
        val old = v("• um")
        val next = Bullets.afterTyping(old, v("• um\n"))
        assertEquals("• um\n• ", next.text)
        assertEquals(TextRange(7), next.selection)
    }

    @Test
    fun enterOnAnEmptyBulletEndsTheList() {
        val old = v("• um\n• ")
        val next = Bullets.afterTyping(old, v("• um\n• \n"))
        assertEquals("• um\n", next.text)
        assertEquals(TextRange(5), next.selection)
    }

    @Test
    fun plainLinesAreLeftAlone() {
        val typed = v("um\n")
        assertEquals(typed, Bullets.afterTyping(v("um"), typed))
    }
}
