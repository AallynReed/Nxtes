package net.mildhope.nxtes.edit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TableBuilderTest {
    private fun build(rows: Int, columns: Int, header: Boolean, cx: Float = 300f, cy: Float = 400f) =
        TableBuilder.build(rows, columns, cx, cy, 600f, 800f, 0xFF000000.toInt(), header, "t")

    @Test
    fun aTableIsOneObjectWithEmptyCells() {
        val table = build(4, 3, header = true)
        assertEquals(4, table.rows)
        assertEquals(3, table.columns)
        assertEquals(12, table.cells.size)
        assertTrue(table.fill != 0)
    }

    @Test
    fun aTableStaysOnThePage() {
        val table = build(3, 8, header = false, cx = 590f, cy = 790f)
        assertTrue(table.x >= 0f && table.x + table.width <= 600f)
        assertTrue(table.y >= 0f && table.y + table.height <= 800f)
        assertEquals(0, table.fill)
    }
}
