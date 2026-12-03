package net.mildhope.nxtes.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class TableTest {
    private val table = Table("t", 10f, 20f, listOf(100f, 50f), listOf(30f, 30f, 30f), listOf("a", "b", "c", "d", "e", "f"), 0xFF000000.toInt())

    @Test
    fun findsTheCellUnderAPoint() {
        assertEquals(0 to 0, table.cellAt(15f, 25f))
        assertEquals(2 to 1, table.cellAt(155f, 105f))
        assertNull(table.cellAt(5f, 25f))
    }

    @Test
    fun rowsGoInAndOutWithTheirText() {
        val more = table.insertRow(0)
        assertEquals(4, more.rows)
        assertEquals(listOf("a", "b", "", "", "c", "d", "e", "f"), more.cells)
        assertEquals(listOf("a", "b", "e", "f"), table.removeRow(1).cells)
        assertEquals(listOf("", "", "a", "b", "c", "d", "e", "f"), table.insertRow(-1).cells)
    }

    @Test
    fun columnsGoInAndOutWithTheirText() {
        val more = table.insertColumn(0)
        assertEquals(listOf(100f, 100f, 50f), more.widths)
        assertEquals(listOf("a", "", "b", "c", "", "d", "e", "", "f"), more.cells)
        assertEquals(listOf("a", "c", "e"), table.removeColumn(1).cells)
    }

    @Test
    fun theLastRowOrColumnStays() {
        val one = Table("t", 0f, 0f, listOf(10f), listOf(10f), listOf("x"), 0)
        assertSame(one, one.removeRow(0))
        assertSame(one, one.removeColumn(0))
    }

    @Test
    fun stretchingKeepsTheCentre() {
        val wide = table.transformed(Affine.around(table.x + table.width / 2, table.y + table.height / 2, 2f, 0f))
        assertEquals(listOf(200f, 100f), wide.widths)
        assertEquals(table.x + table.width / 2, wide.x + wide.width / 2, 0.01f)
    }

    @Test
    fun survivesSaving() {
        val back = PageCodec.decode(PageCodec.encode(PageContent(objects = listOf(table.copy(fill = 0x33000000))))).objects.single()
        assertEquals(table.copy(fill = 0x33000000), back)
    }
}
