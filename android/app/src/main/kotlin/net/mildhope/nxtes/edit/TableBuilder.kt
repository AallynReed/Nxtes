package net.mildhope.nxtes.edit

import net.mildhope.nxtes.data.Table

/** Lays out new tables. */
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
}
