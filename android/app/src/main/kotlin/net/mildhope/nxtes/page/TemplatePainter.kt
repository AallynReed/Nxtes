package net.mildhope.nxtes.page

import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Typeface
import net.mildhope.nxtes.data.Background
import net.mildhope.nxtes.data.Paper
import net.mildhope.nxtes.data.Pattern
import java.text.DateFormatSymbols
import java.util.Calendar
import kotlin.math.max

/** Draws generated page backgrounds. The canvas is in page points; sizes below are points too. */
object TemplatePainter {
    private const val LINE = 22f
    private const val LEGAL_LINE = 20f
    private const val GRID = 14.17f
    private const val TOP = 72f
    private const val BOTTOM = 36f
    private const val SIDE = 36f
    private const val GUTTER = 12f
    private const val RULE_WIDTH = 0.6f
    private const val STRUCTURE_WIDTH = 1f
    private const val DOT_RADIUS = 0.9f
    private const val WIDE_LINE = 30f
    private const val NARROW_LINE = 17f
    private const val HAND_STEP = 8f
    private const val HAND_GAP = 14f
    private const val STAFF_LINE = 6f
    private const val STAFF_GAP = 40f
    private const val CHECK_LINE = 28f
    private const val CHECK_BOX = 12f
    private const val HOUR_COLUMN = 40f
    private const val LABEL_SIZE = 9f

    /** Monday to Sunday, in the device's language. */
    private fun weekdays(): List<String> {
        val names = DateFormatSymbols.getInstance().weekdays
        return listOf(Calendar.MONDAY, Calendar.TUESDAY, Calendar.WEDNESDAY, Calendar.THURSDAY, Calendar.FRIDAY, Calendar.SATURDAY, Calendar.SUNDAY)
            .map { names[it].replaceFirstChar(Char::uppercase) }
    }

    private class Colors(val paper: Int, val rule: Int, val structure: Int, val margin: Int)

    private val colors = mapOf(
        Paper.WHITE to Colors(0xFFFFFFFF.toInt(), 0xFFC5D3E3.toInt(), 0xFF9FB4CC.toInt(), 0xFFE8A3A3.toInt()),
        Paper.YELLOW to Colors(0xFFFDF5D3.toInt(), 0xFFD6CC9E.toInt(), 0xFFB3A877.toInt(), 0xFFE39A8E.toInt()),
        Paper.DARK to Colors(0xFF2A2A2A.toInt(), 0xFF4C4C4C.toInt(), 0xFF6A6A6A.toInt(), 0xFF7A4A4A.toInt()),
        Paper.CREAM to Colors(0xFFF8F1E3.toInt(), 0xFFD9CBB0.toInt(), 0xFFB8A584.toInt(), 0xFFE0A090.toInt()),
        Paper.KRAFT to Colors(0xFFE3CDA8.toInt(), 0xFFC2A57C.toInt(), 0xFF9C7C55.toInt(), 0xFFB5654A.toInt()),
        Paper.BLUSH to Colors(0xFFFBEDEB.toInt(), 0xFFE5C7C3.toInt(), 0xFFC9A19C.toInt(), 0xFFD98A8A.toInt()),
        Paper.SAGE to Colors(0xFFEEF2E6.toInt(), 0xFFCBD6BC.toInt(), 0xFFA3B38F.toInt(), 0xFFD19A8A.toInt()),
        Paper.LAVENDER to Colors(0xFFF2EEF8.toInt(), 0xFFD3CBE5.toInt(), 0xFFAE9FCF.toInt(), 0xFFD99AAE.toInt()),
        Paper.SKY to Colors(0xFFEDF4FA.toInt(), 0xFFC5D6E6.toInt(), 0xFF9FB6CC.toInt(), 0xFFE8A3A3.toInt()),
    )

    fun paperColor(paper: Paper): Int = colors.getValue(paper).paper

    /** [pxPerPt] keeps hairlines at least a pixel wide when drawn small, as in thumbnails. */
    fun draw(canvas: Canvas, background: Background, width: Float, height: Float, pxPerPt: Float) {
        val c = colors.getValue(background.paper)
        val hairline = 1f / pxPerPt
        val rule = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c.rule; strokeWidth = max(RULE_WIDTH, hairline) }
        val structure = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c.structure; strokeWidth = max(STRUCTURE_WIDTH, hairline) }
        val margin = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c.margin; strokeWidth = max(RULE_WIDTH, hairline) }
        val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = c.structure
            strokeCap = Paint.Cap.ROUND
            strokeWidth = max(DOT_RADIUS * 2, hairline * 1.5f)
        }
        canvas.drawRect(0f, 0f, width, height, Paint().apply { color = c.paper })

        fun lines(left: Float, right: Float, top: Float, bottom: Float, step: Float = LINE) {
            var y = top
            while (y <= bottom) {
                canvas.drawLine(left, y, right, y, rule)
                y += step
            }
        }

        fun grid(left: Float, right: Float, top: Float, bottom: Float) {
            var x = left
            while (x <= right) {
                canvas.drawLine(x, top, x, bottom, rule)
                x += GRID
            }
            lines(left, right, top, bottom, GRID)
        }

        fun dots(left: Float, right: Float, top: Float, bottom: Float) {
            val columns = ((right - left) / GRID).toInt() + 1
            val rows = ((bottom - top) / GRID).toInt() + 1
            val points = FloatArray(columns * rows * 2)
            for (row in 0 until rows) {
                for (column in 0 until columns) {
                    val i = (row * columns + column) * 2
                    points[i] = left + column * GRID
                    points[i + 1] = top + row * GRID
                }
            }
            canvas.drawPoints(points, dot)
        }

        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = c.structure
            textSize = LABEL_SIZE
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }

        fun label(value: String, x: Float, y: Float) = canvas.drawText(value, x, y, text)

        fun column(pattern: Pattern, left: Float, right: Float) {
            when (pattern) {
                Pattern.COLUMNS_LINED -> lines(left, right, TOP, height - BOTTOM)
                Pattern.COLUMNS_DOTTED -> dots(left, right, TOP, height - BOTTOM)
                Pattern.COLUMNS_GRAPH -> grid(left, right, TOP, height - BOTTOM)
                else -> Unit
            }
        }

        when (val pattern = background.pattern) {
            Pattern.PLAIN -> Unit
            Pattern.LINED -> lines(0f, width, TOP, height - BOTTOM)
            Pattern.DOTTED -> dots(SIDE, width - SIDE, SIDE, height - SIDE)
            Pattern.GRAPH -> grid(SIDE, width - SIDE, SIDE, height - SIDE)
            Pattern.LEGAL -> {
                lines(0f, width, TOP, height - BOTTOM, LEGAL_LINE)
                canvas.drawLine(0f, TOP - LEGAL_LINE, width, TOP - LEGAL_LINE, margin)
                canvas.drawLine(SIDE * 2, 0f, SIDE * 2, height, margin)
                canvas.drawLine(SIDE * 2 + 3, 0f, SIDE * 2 + 3, height, margin)
            }
            Pattern.CORNELL -> {
                val summary = height * 0.8f
                val cue = width * 0.3f
                lines(cue, width, TOP + LINE, summary - LINE)
                canvas.drawLine(0f, TOP, width, TOP, structure)
                canvas.drawLine(cue, TOP, cue, summary, structure)
                canvas.drawLine(0f, summary, width, summary, structure)
            }
            Pattern.VERTICAL -> {
                var x = width - SIDE
                while (x >= SIDE) {
                    canvas.drawLine(x, TOP, x, height - BOTTOM, rule)
                    x -= LINE
                }
            }
            Pattern.LINED_WIDE -> lines(0f, width, TOP, height - BOTTOM, WIDE_LINE)
            Pattern.LINED_NARROW -> lines(0f, width, TOP, height - BOTTOM, NARROW_LINE)
            Pattern.HANDWRITING -> {
                val dashed = Paint(rule).apply { pathEffect = DashPathEffect(floatArrayOf(3f, 3f), 0f) }
                var y = TOP
                while (y + HAND_STEP * 3 <= height - BOTTOM) {
                    canvas.drawLine(SIDE, y, width - SIDE, y, rule)
                    canvas.drawLine(SIDE, y + HAND_STEP, width - SIDE, y + HAND_STEP, dashed)
                    canvas.drawLine(SIDE, y + HAND_STEP * 2, width - SIDE, y + HAND_STEP * 2, structure)
                    canvas.drawLine(SIDE, y + HAND_STEP * 3, width - SIDE, y + HAND_STEP * 3, rule)
                    y += HAND_STEP * 3 + HAND_GAP
                }
            }
            Pattern.MUSIC -> {
                var y = TOP
                while (y + STAFF_LINE * 4 <= height - BOTTOM) {
                    for (i in 0..4) canvas.drawLine(SIDE, y + i * STAFF_LINE, width - SIDE, y + i * STAFF_LINE, structure)
                    y += STAFF_LINE * 4 + STAFF_GAP
                }
            }
            Pattern.CHECKLIST -> {
                val box = Paint(structure).apply { style = Paint.Style.STROKE }
                var y = TOP + CHECK_LINE
                while (y <= height - BOTTOM) {
                    canvas.drawLine(SIDE + CHECK_BOX + 10f, y, width - SIDE, y, rule)
                    canvas.drawRoundRect(SIDE, y - CHECK_BOX - 4f, SIDE + CHECK_BOX, y - 4f, 2f, 2f, box)
                    y += CHECK_LINE
                }
            }
            Pattern.DAILY -> {
                val left = SIDE + HOUR_COLUMN
                canvas.drawLine(SIDE, TOP, width - SIDE, TOP, structure)
                val hours = 7..22
                val step = (height - BOTTOM - TOP) / hours.count()
                hours.forEachIndexed { i, hour ->
                    val y = TOP + (i + 1) * step
                    canvas.drawLine(SIDE, y, width - SIDE, y, rule)
                    label("%d:00".format(hour), SIDE + 2f, TOP + i * step + LABEL_SIZE + 3f)
                }
                canvas.drawLine(left, TOP, left, height - BOTTOM, structure)
            }
            Pattern.WEEKLY -> {
                val days = weekdays()
                canvas.drawLine(SIDE, TOP, width - SIDE, TOP, structure)
                val middle = width / 2
                val rows = 4
                val step = (height - BOTTOM - TOP) / rows
                for (i in 0 until 8) {
                    val column = i / rows
                    val row = i % rows
                    val left = if (column == 0) SIDE else middle + GUTTER / 2
                    val right = if (column == 0) middle - GUTTER / 2 else width - SIDE
                    val top = TOP + row * step + GUTTER / 2
                    val bottom = TOP + (row + 1) * step - GUTTER / 2
                    canvas.drawRoundRect(left, top, right, bottom, 6f, 6f, Paint(structure).apply { style = Paint.Style.STROKE })
                    if (i < 7) label(days[i], left + 8f, top + LABEL_SIZE + 6f)
                    lines(left + 8f, right - 8f, top + LABEL_SIZE + 16f, bottom - 6f)
                }
            }
            Pattern.MONTHLY -> {
                val days = weekdays()
                val top = TOP + LABEL_SIZE + 10f
                canvas.drawLine(SIDE, TOP, width - SIDE, TOP, structure)
                val cell = (width - SIDE * 2) / 7
                val rowHeight = (height - BOTTOM - top) / 6
                for (d in 0 until 7) label(days[d].take(3), SIDE + d * cell + 4f, TOP + LABEL_SIZE + 4f)
                for (r in 0..6) canvas.drawLine(SIDE, top + r * rowHeight, width - SIDE, top + r * rowHeight, if (r == 0 || r == 6) structure else rule)
                for (c in 0..7) canvas.drawLine(SIDE + c * cell, top, SIDE + c * cell, height - BOTTOM, if (c == 0 || c == 7) structure else rule)
            }
            Pattern.COLUMNS, Pattern.COLUMNS_LINED, Pattern.COLUMNS_DOTTED, Pattern.COLUMNS_GRAPH -> {
                val middle = width / 2
                column(pattern, SIDE, middle - GUTTER)
                column(pattern, middle + GUTTER, width - SIDE)
                canvas.drawLine(middle, SIDE, middle, height - SIDE, structure)
            }
        }
    }
}
