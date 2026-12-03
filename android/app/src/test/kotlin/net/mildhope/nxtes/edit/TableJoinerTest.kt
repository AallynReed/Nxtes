package net.mildhope.nxtes.edit

import net.mildhope.nxtes.data.PageContent
import net.mildhope.nxtes.data.Shape
import net.mildhope.nxtes.data.ShapeKind
import net.mildhope.nxtes.data.Table
import net.mildhope.nxtes.data.TextBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class TableJoinerTest {
    private val ink = 0xFF333333.toInt()
    private fun rect(id: String, l: Float, t: Float, r: Float, b: Float, fill: Int = 0) =
        Shape(id, ShapeKind.RECTANGLE, floatArrayOf(l, r, r, l), floatArrayOf(t, t, b, b), ink, 0.75f, fill)
    private fun line(id: String, x0: Float, y0: Float, x1: Float, y1: Float) =
        Shape(id, ShapeKind.LINE, floatArrayOf(x0, x1), floatArrayOf(y0, y1), ink, 0.75f)

    @Test
    fun joinsAGridAndItsTextIntoOneTable() {
        val content = PageContent(
            objects = listOf(
                rect("head", 10f, 10f, 210f, 30f, fill = 0x22000000),
                line("h1", 10f, 30f, 210f, 30f),
                line("h2", 10f, 50f, 210f, 50f),
                line("v1", 110f, 10f, 110f, 70f),
                rect("border", 10f, 10f, 210f, 70f),
                TextBox("a", "Termo", 14f, 14f, 90f, 12f, bold = true),
                TextBox("b", "Definição", 114f, 54f, 90f, 12f, size = 9f),
                TextBox("far", "fora", 400f, 400f, 50f, 12f),
            ),
        )
        val joined = TableJoiner.join(content).objects
        assertEquals(2, joined.size)
        val table = joined.first() as Table
        assertEquals(listOf(100f, 100f), table.widths)
        assertEquals(listOf(20f, 20f, 20f), table.heights)
        assertEquals(listOf("Termo", "", "", "", "", "Definição"), table.cells)
        assertEquals(0x22000000, table.fill)
        assertEquals(9f, table.size)
    }

    @Test
    fun leavesAPlainRectangleAlone() {
        val content = PageContent(objects = listOf(rect("r", 0f, 0f, 50f, 50f), line("l", 100f, 0f, 200f, 0f)))
        assertSame(content.objects, TableJoiner.join(content).objects)
    }
}
