package net.mildhope.nxtes.edit

import net.mildhope.nxtes.data.Shape
import net.mildhope.nxtes.data.ShapeKind

/** Builds a table as shapes: a tinted header band, the inner rules, then the border on top. */
object TableBuilder {
    const val ROW_HEIGHT = 32f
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
        newId: () -> String,
    ): List<Shape> {
        val width = minOf(columns * COLUMN_WIDTH, pageWidth * 0.85f)
        val height = rows * ROW_HEIGHT
        val left = (centerX - width / 2).coerceIn(0f, (pageWidth - width).coerceAtLeast(0f))
        val top = (centerY - height / 2).coerceIn(0f, (pageHeight - height).coerceAtLeast(0f))
        val right = left + width
        val bottom = top + height
        fun box(x0: Float, y0: Float, x1: Float, y1: Float, fill: Int) =
            Shape(newId(), ShapeKind.RECTANGLE, floatArrayOf(x0, x1, x1, x0), floatArrayOf(y0, y0, y1, y1), color, LINE_WIDTH, fill)
        fun line(x0: Float, y0: Float, x1: Float, y1: Float) =
            Shape(newId(), ShapeKind.LINE, floatArrayOf(x0, x1), floatArrayOf(y0, y1), color, LINE_WIDTH)
        val shapes = mutableListOf<Shape>()
        if (header) shapes += box(left, top, right, top + ROW_HEIGHT, (color and 0xFFFFFF) or 0x33000000)
        for (r in 1 until rows) shapes += line(left, top + r * ROW_HEIGHT, right, top + r * ROW_HEIGHT)
        for (c in 1 until columns) shapes += line(left + c * width / columns, top, left + c * width / columns, bottom)
        shapes += box(left, top, right, bottom, 0)
        return shapes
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
