package net.mildhope.nxtes.notes

import net.mildhope.nxtes.data.InkStroke
import net.mildhope.nxtes.data.InputTool
import net.mildhope.nxtes.data.Pen
import org.junit.Assert.assertEquals
import org.junit.Test

class InkFollowTest {
    /** "ab cd" with each letter [w] wide; [wrap] puts "cd" on a second line. */
    private fun glyphs(w: Float, wrap: Boolean): Glyphs {
        val line = if (wrap) intArrayOf(0, 0, 0, 1, 1) else IntArray(5)
        val left = if (wrap) floatArrayOf(0f, w, 2 * w, 0f, w) else FloatArray(5) { it * w }
        return Glyphs(
            left = left,
            right = FloatArray(5) { left[it] + w },
            line = line,
            blank = BooleanArray(5) { it == 2 },
            tops = if (wrap) floatArrayOf(0f, 20f) else floatArrayOf(0f),
            baselines = if (wrap) floatArrayOf(15f, 35f) else floatArrayOf(15f),
        )
    }

    private fun stroke(vararg xs: Float) = InkStroke(
        "s", Pen.HIGHLIGHTER, 0, 10f, InputTool.STYLUS, 0, 0L,
        xs, FloatArray(xs.size) { 210f }, IntArray(xs.size) { it * 10 },
    )

    @Test
    fun aPointKeepsItsPlaceInItsLetter() {
        val (x, y, line) = followPoint(15f, 12f, glyphs(10f, false), glyphs(20f, false))!!
        assertEquals(30f, x, 0.01f)
        assertEquals(12f, y, 0.01f)
        assertEquals(0, line)
    }

    @Test
    fun inkSplitsWhereItsWordsNowWrap() {
        val pieces = followStroke(stroke(102f, 118f, 132f, 148f), glyphs(10f, false), glyphs(10f, true), 100f, 200f, 100f, 200f) { "n" }
        assertEquals(2, pieces.size)
        assertEquals(listOf(102f, 118f), pieces[0].x.toList())
        assertEquals(listOf(102f, 118f), pieces[1].x.toList())
        assertEquals(230f, pieces[1].y[0], 0.01f)
        assertEquals(0, pieces[1].t[0])
    }

    @Test
    fun aPointBetweenWordsStaysBetweenThem() {
        val (x, _, _) = followPoint(25f, 12f, glyphs(10f, false), glyphs(20f, false))!!
        assertEquals(50f, x, 0.01f)
    }

    @Test
    fun onlyInkOverTheWritingCounts() {
        val g = glyphs(10f, false)
        assertEquals(true, overText(12f, 10f, g))
        assertEquals(false, overText(12f, 40f, g))
        assertEquals(false, overText(70f, 10f, g))
    }
}
