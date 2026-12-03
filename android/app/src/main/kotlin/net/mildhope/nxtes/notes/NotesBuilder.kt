package net.mildhope.nxtes.notes

import kotlinx.serialization.Serializable
import net.mildhope.nxtes.data.Background
import net.mildhope.nxtes.data.InkStroke
import net.mildhope.nxtes.data.PageContent
import net.mildhope.nxtes.data.Pattern
import net.mildhope.nxtes.data.Pen
import net.mildhope.nxtes.data.Shape
import net.mildhope.nxtes.data.ShapeKind
import net.mildhope.nxtes.data.TextBox
import net.mildhope.nxtes.edit.TableBuilder
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/** Notes to lay out in the style of an existing page: parts, each starting on a copy of that page. */
@Serializable
data class NotesSpec(val name: String? = null, val title: String? = null, val parts: List<NotesPart>)

@Serializable
data class NotesPart(val label: String, val blocks: List<NotesBlock>)

/**
 * One block of notes. [type] is heading, subheading, paragraph, term (with [term] and optional
 * [example]), bullet, warning or table ([rows], the first being the header).
 */
@Serializable
data class NotesBlock(
    val type: String,
    val text: String = "",
    val term: String? = null,
    val example: String? = null,
    val rows: List<List<String>> = emptyList(),
)

/** Measures text set in a text box's style. */
interface TextMeasure {
    /** The height of [text] wrapped at [width]. */
    fun height(style: TextBox, text: String, width: Float): Float

    /** The width of [text] on one line. */
    fun width(style: TextBox, text: String): Float

    /** The distance from a box's top to its first baseline. */
    fun ascent(style: TextBox): Float

    /** The distance between baselines at a line spacing of 1. */
    fun lineHeight(style: TextBox): Float
}

/**
 * Lays notes out over copies of a styled first page. The page's text boxes, top to bottom, are the
 * title, the week or part line and a heading; ink over the heading is its highlight. Body text takes
 * the commonest text style of [samples], and terms the commonest highlighter there.
 */
class NotesLayout(
    private val first: PageContent,
    private val samples: List<PageContent>,
    private val width: Float,
    private val height: Float,
    private val background: Background?,
    private val measure: TextMeasure,
    private val newId: () -> String,
) {
    private class Slot(val boxes: List<TextBox>, val marks: List<InkStroke>) {
        val top get() = boxes.minOf { it.y }
        val bottom get() = boxes.maxOf { it.y + it.height }
        val left get() = boxes.minOf { it.x }
    }

    private val slots: List<Slot>
    private val extras: List<InkStroke>
    private val body: TextBox
    private val termMark: InkStroke?
    private val warnMark: InkStroke?
    private val step: Float
    private val top: Float
    private val bottom = height - BOTTOM
    private val columns: List<Pair<Float, Float>>

    init {
        val boxes = first.objects.filterIsInstance<TextBox>().sortedBy { it.y }
        val groups = mutableListOf<MutableList<TextBox>>()
        for (box in boxes) {
            val same = groups.lastOrNull()?.takeIf { g -> g.any { it.text.trim() == box.text.trim() && overlaps(it, box) } }
            if (same != null) same += box else groups += mutableListOf(box)
        }
        val used = mutableSetOf<String>()
        slots = groups.map { group ->
            val left = group.minOf { it.x } - MARK_SLOP
            val right = group.maxOf { it.x + it.width } + MARK_SLOP
            val y0 = group.minOf { it.y } - MARK_SLOP
            val y1 = group.maxOf { it.y + it.height } + MARK_SLOP
            val marks = first.strokes.filter { s -> s.id !in used && s.x.any { it in left..right } && s.y.any { it in y0..y1 } }
            used += marks.map { it.id }
            Slot(group, marks)
        }
        extras = first.strokes.filter { it.id !in used }

        val texts = samples.flatMap { it.objects.filterIsInstance<TextBox>() }
        val plain = texts.groupBy { Triple(it.font, it.size, it.color) }.maxByOrNull { it.value.size }?.value?.first()
            ?: slots.getOrNull(2)?.boxes?.first()?.copy(bold = false, size = 12f, color = INK, background = 0)
            ?: TextBox("", "", 0f, 0f, 0f, 0f, size = 12f)
        val marks = samples.flatMap { it.strokes }.filter { it.pen == Pen.HIGHLIGHTER }
        val byColor = marks.groupBy { it.color }.entries.sortedByDescending { it.value.size }
        termMark = byColor.getOrNull(0)?.value?.first() ?: slots.getOrNull(2)?.marks?.firstOrNull()
        warnMark = byColor.getOrNull(1)?.value?.first() ?: termMark

        step = when (background?.pattern) {
            Pattern.LINED_WIDE -> 30f
            Pattern.LINED_NARROW -> 17f
            else -> 22f
        }
        val single = plain.copy(lineSpacing = 1f)
        body = single.copy(lineSpacing = step / measure.lineHeight(single))
        top = 72f
        val margin = slots.firstOrNull()?.left?.coerceIn(SIDE, width / 4) ?: SIDE
        columns = when (background?.pattern) {
            Pattern.COLUMNS, Pattern.COLUMNS_LINED, Pattern.COLUMNS_DOTTED, Pattern.COLUMNS_GRAPH ->
                listOf(margin to width / 2 - GUTTER, width / 2 + GUTTER to width - SIDE)
            else -> listOf(margin to width - margin)
        }
    }

    private val pages = mutableListOf<MutableList<Any>>()
    private var column = 0
    private var cursor = 0f

    private val left get() = columns[column].first
    private val right get() = columns[column].second

    /** The content of each page, the first of every part being a copy of the styled page. */
    fun build(spec: NotesSpec): List<PageContent> {
        for (part in spec.parts) {
            startPart(part.label, spec.title)
            for (block in part.blocks) place(block)
        }
        return pages.map { items ->
            PageContent(
                strokes = items.filterIsInstance<InkStroke>(),
                objects = items.filterIsInstance<Shape>() + items.filterIsInstance<TextBox>(),
            )
        }
    }

    private fun startPart(label: String, title: String?) {
        val page = mutableListOf<Any>()
        pages += page
        column = 0
        page.addAll(extras.map { copyStroke(it, 0f, 0f, 0f) })
        val titleSlot = slots.getOrNull(0)
        val weekSlot = slots.getOrNull(1)
        titleSlot?.let { slot ->
            page.addAll(slot.boxes.map { it.copy(id = newId(), text = title ?: it.text) })
            page.addAll(slot.marks.map { copyStroke(it, 0f, 0f, 0f) })
        }
        if (weekSlot != null) {
            page.addAll(weekSlot.boxes.map { box ->
                val w = max(box.width, min(measure.width(box, label) + 8f, right - box.x))
                box.copy(id = newId(), text = label, width = w, height = measure.height(box, label, w))
            })
            page.addAll(weekSlot.marks.map { copyStroke(it, 0f, 0f, 0f) })
        }
        cursor = slots.getOrNull(2)?.top ?: ((weekSlot ?: titleSlot)?.bottom ?: top)
    }

    private fun newPage() {
        if (column + 1 < columns.size) {
            column++
        } else {
            pages += mutableListOf<Any>()
            column = 0
        }
        cursor = top - step
    }

    private val page get() = pages.last()

    /** The top of a box whose first baseline sits just above the next free rule. */
    private fun boxTop(style: TextBox): Float {
        var rule = top + ceil(((cursor - top) / step).coerceAtLeast(0f)) * step
        if (rule - measure.ascent(style) < cursor) rule += step
        return rule - BASELINE_GAP - measure.ascent(style)
    }

    private fun fits(height: Float, at: Float) = at + height <= bottom

    private fun text(style: TextBox, value: String, indent: Float = 0f, blankBefore: Boolean = false): TextBox {
        if (blankBefore) cursor += step
        val w = right - left - indent
        val h = measure.height(style, value, w)
        var y = boxTop(style)
        if (!fits(h, y)) {
            newPage()
            y = boxTop(style)
        }
        val box = style.copy(id = newId(), text = value, x = left + indent, y = y, width = w, height = h, rotation = 0f, background = 0)
        page.add(box)
        cursor = y + h
        return box
    }

    private fun mark(sample: InkStroke?, box: TextBox, from: Float, to: Float) {
        sample ?: return
        val baseline = box.y + measure.ascent(box)
        val mid = baseline - measure.ascent(box) * 0.35f
        val size = min(sample.size, measure.ascent(box) * 1.1f)
        val n = 8
        page.add(InkStroke(
            newId(), sample.pen, sample.color, size, sample.tool, sample.noiseSeed, sample.created,
            FloatArray(n) { box.x + from - 2f + (to - from + 4f) * it / (n - 1) },
            FloatArray(n) { mid + if (it % 2 == 0) 0.4f else -0.4f },
            IntArray(n) { it * 16 },
        ))
    }

    private fun place(block: NotesBlock) {
        when (block.type) {
            "heading" -> heading(block.text)
            "subheading" -> text(body.copy(bold = true), block.text, blankBefore = true)
            "term" -> {
                val term = block.term.orEmpty()
                val box = text(body, if (term.isEmpty()) block.text else "$term – ${block.text}")
                if (term.isNotEmpty()) mark(termMark, box, 0f, min(measure.width(body, term), box.width))
                block.example?.let { text(body, "ex: $it", indent = EXAMPLE_INDENT) }
            }
            "bullet" -> text(body, "• ${block.text}", indent = BULLET_INDENT)
            "warning" -> {
                val box = text(body, "Atenção: ${block.text}")
                mark(warnMark, box, 0f, measure.width(body, "Atenção:"))
            }
            "table" -> table(block.rows)
            else -> text(body, block.text)
        }
    }

    private fun heading(value: String) {
        val slot = slots.getOrNull(2) ?: return run { text(body.copy(bold = true, size = body.size * 1.3f), value, blankBefore = true) }
        val first = slot.boxes.first()
        val oldWidth = measure.width(first, first.text)
        val x = left + (first.x - columns[0].first)
        val newWidth = min(measure.width(first, value), right - x)
        val w = min(newWidth + 8f, right - x)
        val h = measure.height(first, value, w)
        if (pages.last().any { it is TextBox && it.y > slot.top }) cursor += step
        var y = boxTop(first)
        if (!fits(h + step, y)) {
            newPage()
            y = boxTop(first)
        }
        val dy = y - first.y
        val dx = x - first.x
        page.addAll(slot.boxes.map { it.copy(id = newId(), text = value, x = it.x + dx, y = it.y + dy, width = w, height = h) })
        page.addAll(slot.marks.map { copyStroke(it, dy, newWidth - oldWidth, dx) })
        cursor = y + h
    }

    private fun table(rows: List<List<String>>) {
        if (rows.isEmpty()) return
        val cols = rows.maxOf { it.size }
        val style = body.copy(size = body.size * TABLE_SCALE, lineSpacing = 1f)
        val header = style.copy(bold = true)
        val avail = right - left
        val natural = FloatArray(cols) { c -> rows.withIndex().maxOf { (r, row) -> measure.width(if (r == 0) header else style, row.getOrElse(c) { "" }) } + CELL_PAD * 2 }
        val total = natural.sum()
        val widths = if (total <= avail) natural else {
            val floor = avail / cols * 0.6f
            val extra = natural.map { max(0f, it - floor) }
            val share = (avail - floor * cols) / extra.sum().coerceAtLeast(1f)
            FloatArray(cols) { floor + extra[it] * share }
        }
        val heights = rows.withIndex().map { (r, row) ->
            (0 until cols).maxOf { c -> measure.height(if (r == 0) header else style, row.getOrElse(c) { "" }, widths[c] - CELL_PAD * 2) } + CELL_PAD * 2
        }
        val tableHeight = heights.sum()
        cursor += step / 2
        var y = cursor
        if (!fits(tableHeight, y)) {
            newPage()
            y = cursor + step / 2
        }
        val color = body.color
        val fill = termMark?.color?.let { (it and 0xFFFFFF) or 0x40000000 } ?: 0x22000000
        page.addAll(TableBuilder.grid(left, y, widths.toList(), heights, color, fill, newId))
        var rowTop = y
        rows.forEachIndexed { r, row ->
            var x = left
            for (c in 0 until cols) {
                val s = if (r == 0) header else style
                val cell = row.getOrElse(c) { "" }
                if (cell.isNotEmpty()) {
                    val w = widths[c] - CELL_PAD * 2
                    page.add(s.copy(id = newId(), text = cell, x = x + CELL_PAD, y = rowTop + CELL_PAD, width = w, height = measure.height(s, cell, w), rotation = 0f, background = 0))
                }
                x += widths[c]
            }
            rowTop += heights[r]
        }
        cursor = y + tableHeight + step / 2
    }

    /** A copy of [s] moved by [dx],[dy], its right end pulled out by [stretch]. */
    private fun copyStroke(s: InkStroke, dy: Float, stretch: Float, dx: Float): InkStroke {
        val x0 = s.x.min()
        val x1 = s.x.max()
        val span = (x1 - x0).coerceAtLeast(1f)
        val k = ((span + stretch) / span).coerceAtLeast(0.2f)
        return InkStroke(
            newId(), s.pen, s.color, s.size, s.tool, s.noiseSeed, s.created,
            FloatArray(s.pointCount) { x0 + dx + (s.x[it] - x0) * k }, FloatArray(s.pointCount) { s.y[it] + dy }, s.t,
            s.pressure, s.tilt, s.orientation,
        )
    }

    private fun overlaps(a: TextBox, b: TextBox) =
        a.x < b.x + b.width && b.x < a.x + a.width && a.y < b.y + b.height && b.y < a.y + a.height

    companion object {
        const val BOTTOM = 36f
        const val SIDE = 36f
        const val GUTTER = 12f
        const val MARK_SLOP = 6f
        const val BASELINE_GAP = 3f
        const val EXAMPLE_INDENT = 14f
        const val BULLET_INDENT = 6f
        const val CELL_PAD = 4f
        const val TABLE_SCALE = 0.85f
        const val INK = 0xFF1C1B1F.toInt()
    }
}
