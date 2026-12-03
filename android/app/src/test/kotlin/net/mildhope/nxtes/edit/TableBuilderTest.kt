package net.mildhope.nxtes.edit

import net.mildhope.nxtes.data.ShapeKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TableBuilderTest {
    private var n = 0
    private fun build(rows: Int, columns: Int, header: Boolean, cx: Float = 300f, cy: Float = 400f) =
        TableBuilder.build(rows, columns, cx, cy, 600f, 800f, 0xFF000000.toInt(), header) { "s${n++}" }

    @Test
    fun aTableHasItsRulesAndABorder() {
        val shapes = build(4, 3, header = true)
        assertEquals(1 + 3 + 2 + 1, shapes.size)
        assertEquals(ShapeKind.RECTANGLE, shapes.last().kind)
        assertTrue(shapes.first().fill != 0)
    }

    @Test
    fun aTableStaysOnThePage() {
        val border = build(3, 8, header = false, cx = 590f, cy = 790f).last()
        assertTrue(border.xs.all { it in 0f..600f })
        assertTrue(border.ys.all { it in 0f..800f })
    }
}
