package net.mildhope.nxtes.edit

import net.mildhope.nxtes.data.Shape
import net.mildhope.nxtes.data.ShapeKind
import net.mildhope.nxtes.data.Table

/** Lays out new tables, and the ruled grids of generated notes. */
object TableBuilder {
    const val ROW_HEIGHT = 28f
    const val COLUMN_WIDTH = 110f
    const val LINE_WIDTH = 1.5f

    fun build(
        rows: Int,
        columns: Int,
        centerX: Float,
        centerY: Float,
        pageWidth: Float,
        pageHeight: Float,
        color: Int,
        header: Boolean,
        id: String,
    ): Table {
        val width = minOf(columns * COLUMN_WIDTH, pageWidth * 0.85f)
        val height = rows * ROW_HEIGHT
        val left = (centerX - width / 2).coerceIn(0f, (pageWidth - width).coerceAtLeast(0f))
        val top = (centerY - height / 2).coerceIn(0f, (pageHeight - height).coerceAtLeast(0f))
        val fill = if (header) (color and 0xFFFFFF) or 0x33000000 else 0
        return Table(id, left, top, List(columns) { width / columns }, List(rows) { ROW_HEIGHT }, List(rows * columns) { "" }, color, fill)
    }

    /** A grid with the given column widths and row heights from [left],[top], the first row tinted with [fill]. */
    fun grid(left: Float, top: Float, widths: List<Float>, heights: List<Float>, color: Int, fill: Int, newId: () -> String): List<Shape> {
        val right = left + widths.sum()
        val bottom = top + heights.sum()
        fun box(x0: Float, y0: Float, x1: Float, y1: Float, f: Int) =
            Shape(newId(), ShapeKind.RECTANGLE, floatArrayOf(x0, x1, x1, x0), floatArrayOf(y0, y0, y1, y1), color, LINE_WIDTH / 2, f)
        fun line(x0: Float, y0: Float, x1: Float, y1: Float) =
            Shape(newId(), ShapeKind.LINE, floatArrayOf(x0, x1), floatArrayOf(y0, y1), color, LINE_WIDTH / 2)
        val shapes = mutableListOf<Shape>()
        if (heights.isNotEmpty()) shapes += box(left, top, right, top + heights[0], fill)
        var y = top
        for (r in 0 until heights.size - 1) {
            y += heights[r]
            shapes += line(left, y, right, y)
        }
        var x = left
        for (c in 0 until widths.size - 1) {
            x += widths[c]
            shapes += line(x, top, x, bottom)
        }
        shapes += box(left, top, right, bottom, 0)
        return shapes
    }
}
