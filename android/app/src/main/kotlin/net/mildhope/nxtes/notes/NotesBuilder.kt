package net.mildhope.nxtes.notes

import kotlinx.serialization.Serializable
import net.mildhope.nxtes.data.Background
import net.mildhope.nxtes.data.InkStroke
import net.mildhope.nxtes.data.PageContent
import net.mildhope.nxtes.data.Pattern
import net.mildhope.nxtes.data.Pen
import net.mildhope.nxtes.data.Shape
import net.mildhope.nxtes.data.ShapeKind
import net.mildhope.nxtes.data.Table
import net.mildhope.nxtes.data.TextAlignment
import net.mildhope.nxtes.data.TextBox
import net.mildhope.nxtes.edit.TableBuilder
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/** Notes to lay out in the style of an existing page: parts, each starting on a copy of that page. */
@Serializable
data class NotesSpec(
    val name: String? = null,
    val title: String? = null,
    /** A page pattern to use instead of the styled page's own. */
    val pattern: Pattern? = null,
    /** Added fonts to swap in, by name: the source's text in the key's font is set in the value's. */
    val fonts: Map<String, String> = emptyMap(),
    val parts: List<NotesPart>,
)

@Serializable
data class NotesPart(val label: String, val blocks: List<NotesBlock>)

/**
 * One block of notes. [type] is heading, subheading, paragraph, term (with [term] and optional
 * [example]), bullet, warning, formula or table ([rows], the first being the header).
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

    /** How far into [box], as laid out, the character at [index] starts. */
    fun offset(box: TextBox, index: Int): Float = width(box, box.text.take(index))
}

/**
 * Lays notes out over copies of a styled first page. The page's text boxes, top to bottom, are the
 * title, the week or part line and a heading; ink over the heading is its highlight. Body text takes
 * the commonest text style of [samples], and terms the commonest highlighter there. A source with
 * no text past its first page lends only its title: body, highlighters and margin come from the
 * rest of that page.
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
    private val accent: Int
    private val muted: Int
    private val termMark: InkStroke?
    private val warnMark: InkStroke?
    private val headMark: InkStroke?
    private val onePage: Boolean
    private val tableLine: Int
    private val tableFill: Int?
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
        val texts = samples.flatMap { it.objects.filterIsInstance<TextBox>() }
        onePage = texts.isEmpty() && slots.size > 1
        val loose = first.strokes.filter { it.id !in used }
        extras = if (onePage) loose.filter { it.pen != Pen.HIGHLIGHTER } else loose
        val pageBoxes = slots.drop(1).flatMap { it.boxes }
        val plain = (if (onePage) {
            pageBoxes.groupBy { Triple(it.font, it.size, it.color) }.maxByOrNull { g -> g.value.sumOf { it.text.length } }?.value?.first()
                ?.copy(bold = false, italic = false, underline = false, background = 0)
        } else {
            texts.groupBy { Triple(it.font, it.size, it.color) }.maxByOrNull { it.value.size }?.value?.first()
        })
            ?: slots.getOrNull(2)?.boxes?.first()?.copy(bold = false, size = 12f, color = INK, background = 0)
            ?: TextBox("", "", 0f, 0f, 0f, 0f, size = 12f)
        val marks = if (onePage) {
            (slots.drop(1).flatMap { it.marks } + loose).filter { it.pen == Pen.HIGHLIGHTER }
        } else {
            samples.flatMap { it.strokes }.filter { it.pen == Pen.HIGHLIGHTER }
        }
        val byColor = marks.groupBy { it.color }.entries.sortedByDescending { it.value.size }
        termMark = byColor.getOrNull(0)?.value?.first() ?: slots.getOrNull(2)?.marks?.firstOrNull()
        // On a one-page source the rarest colour marks headings, as a section title is marked once.
        val rare = byColor.takeIf { onePage && it.size >= 3 }?.last()?.value?.first()
        headMark = rare ?: byColor.getOrNull(1)?.value?.first() ?: termMark
        warnMark = if (rare != null) byColor[1].value.first() else headMark
        val sourceTable = (listOf(first) + samples).flatMap { it.objects.filterIsInstance<Table>() }.firstOrNull()
        tableFill = sourceTable?.fill?.takeIf { it != 0 }

        step = when (background?.pattern) {
            Pattern.LINED_WIDE -> 30f
            Pattern.LINED_NARROW -> 17f
            else -> 22f
        }
        val single = plain.copy(lineSpacing = 1f)
        body = single.copy(lineSpacing = step / measure.lineHeight(single), align = TextAlignment.JUSTIFIED)
        accent = termMark?.color?.let(::darken) ?: plain.color
        muted = (plain.color and 0xFFFFFF) or (MUTED_ALPHA shl 24)
        tableLine = sourceTable?.color ?: body.color
        top = 72f
        val leftmost = if (onePage) pageBoxes.minOfOrNull { it.x } else slots.firstOrNull()?.left
        val margin = leftmost?.coerceIn(SIDE, width / 4) ?: SIDE
        columns = when (background?.pattern) {
            Pattern.COLUMNS, Pattern.COLUMNS_LINED, Pattern.COLUMNS_DOTTED, Pattern.COLUMNS_GRAPH ->
                listOf(margin to width / 2 - GUTTER, width / 2 + GUTTER to width - SIDE)
            else -> listOf(margin to width - margin)
        }
    }

    private val pages = mutableListOf<MutableList<Any>>()
    private var pendingHeading: Triple<MutableList<Any>, List<Any>, () -> Unit>? = null
    private var column = 0
    private var lastGroup: String? = null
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
                objects = items.filterIsInstance<Table>() + items.filterIsInstance<Shape>() + items.filterIsInstance<TextBox>(),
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
            val sample = slot.boxes.first()
            val centred = kotlin.math.abs(sample.centerX - width / 2) < width * 0.1f
            val dx = if (title != null && centred) (measure.width(sample, sample.text) - measure.width(sample, title)) / 2 else 0f
            page.addAll(slot.boxes.map { it.copy(id = newId(), text = title ?: it.text, x = it.x + dx) })
            page.addAll(slot.marks.map { copyStroke(it, 0f, 0f, dx) })
        }
        if (onePage) {
            cursor = titleSlot?.bottom ?: top
            emphasised(label)
            return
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
            breakColumn()
            y = boxTop(style)
        }
        val box = style.copy(id = newId(), text = value, x = left + indent, y = y, width = w, height = h, rotation = 0f, background = 0)
        page.add(box)
        cursor = y + h
        return box
    }

    /** A bold line with [headMark] behind it. */
    private fun emphasised(value: String, blankBefore: Boolean = false): List<Any> {
        val box = text(body.copy(bold = true, size = body.size * HEAD_SCALE, align = TextAlignment.LEFT), value, blankBefore = blankBefore)
        return listOfNotNull(box, mark(headMark, box, 0f, min(measure.width(box, value), box.width)))
    }

    private fun mark(sample: InkStroke?, box: TextBox, from: Float, to: Float): InkStroke? {
        sample ?: return null
        val baseline = box.y + measure.ascent(box)
        val mid = baseline - measure.ascent(box) * 0.35f
        val size = min(sample.size, measure.ascent(box) * 1.1f)
        val n = 8
        val stroke = InkStroke(
            newId(), sample.pen, sample.color, size, sample.tool, sample.noiseSeed, sample.created,
            FloatArray(n) { box.x + from - 2f + (to - from + 4f) * it / (n - 1) },
            FloatArray(n) { mid + if (it % 2 == 0) 0.4f else -0.4f },
            IntArray(n) { it * 16 },
        )
        page.add(stroke)
        return stroke
    }

    private fun place(block: NotesBlock) {
        if (block.type == "heading" || block.type == "subheading") lastGroup = null
        val group = when (block.type) {
            "term", "bullet", "table", "formula" -> block.type
            "warning" -> "warning${blockCount++}"
            "heading", "subheading" -> null
            else -> "text"
        }
        if (group != null && lastGroup != null && group != lastGroup && cursor > top) cursor += step
        if (group != null) lastGroup = group
        when (block.type) {
            "heading" -> return heading(block.text)
            "subheading" -> return subheading(block.text)
            "term" -> {
                val term = block.term.orEmpty()
                val box = text(body, if (term.isEmpty()) block.text else "$term – ${block.text}")
                if (term.isNotEmpty()) mark(termMark, box, 0f, min(measure.offset(box, term.length), box.width))
                block.example?.let { text(body.copy(color = muted), "ex: $it", indent = EXAMPLE_INDENT) }
            }
            "bullet" -> text(body, "• ${block.text}", indent = BULLET_INDENT)
            "warning" -> callout(block.text)
            "formula" -> text(body.copy(bold = true, color = accent, align = TextAlignment.CENTER), block.text)
            "table" -> table(block.rows)
            else -> text(body, block.text)
        }
        pendingHeading = null
    }

    private var blockCount = 0

    /** A tinted box around a warning, with the text kept off its edges. */
    private fun callout(value: String) {
        val box = text(body, "Atenção: $value", indent = CALLOUT_PAD * 2)
        val color = warnMark?.color ?: accent
        val x0 = box.x - CALLOUT_PAD * 2
        val x1 = right
        val y0 = box.y - CALLOUT_PAD
        val y1 = box.y + box.height + CALLOUT_PAD
        page.add(page.indexOf(box), Shape(
            newId(), ShapeKind.RECTANGLE, floatArrayOf(x0, x1, x1, x0), floatArrayOf(y0, y0, y1, y1),
            (color and 0xFFFFFF) or (CALLOUT_EDGE shl 24), 1f, (color and 0xFFFFFF) or (CALLOUT_FILL shl 24),
        ))
        mark(warnMark, box, 0f, measure.offset(box, "Atenção:".length))
    }

    private fun subheading(value: String) {
        val box = text(body.copy(bold = true, color = accent, align = TextAlignment.LEFT), value, blankBefore = true)
        pendingHeading = Triple(page, listOf(box)) { subheading(value) }
    }

    private fun heading(value: String) {
        pendingHeading = null
        if (onePage) {
            val style = body.copy(bold = true, size = body.size * HEAD_SCALE, align = TextAlignment.LEFT)
            if (!fits(measure.height(style, value, right - left) + step * 2, boxTop(style) + step)) newPage()
            val items = emphasised(value, blankBefore = cursor > top)
            pendingHeading = Triple(page, items) { heading(value) }
            return
        }
        val slot = slots.getOrNull(2) ?: return run { text(body.copy(bold = true, size = body.size * 1.3f), value, blankBefore = true) }
        val first = slot.boxes.first()
        val oldWidth = measure.width(first, first.text)
        if (cursor > top && pages.last().any { it is TextBox && it.y > slot.top }) cursor += step
        if (!fits(measure.height(first, value, right - left) + step, boxTop(first))) newPage()
        val x = left + (first.x - columns[0].first)
        val newWidth = min(measure.width(first, value), right - x)
        val w = min(newWidth + 8f, right - x)
        val h = measure.height(first, value, w)
        val y = boxTop(first)
        val dy = y - first.y
        val dx = x - first.x
        val items = slot.boxes.map { it.copy(id = newId(), text = value, x = it.x + dx, y = it.y + dy, width = w, height = h) } +
            slot.marks.map { copyStroke(it, dy, newWidth - oldWidth, dx) }
        page.addAll(items)
        cursor = y + h
        pendingHeading = Triple(page, items) { heading(value) }
    }

    private fun rule(y: Float) = top + ceil(((y - top) / step).coerceAtLeast(0f)) * step

    private fun table(rows: List<List<String>>) {
        if (rows.isEmpty()) return
        val cols = rows.maxOf { it.size }
        fun cell(r: Int, c: Int) = rows[r].getOrElse(c) { "" }
        val avail = right - left
        val pad = CELL_PAD * 2 + WORD_SLACK
        fun words(base: TextBox) = (0 until cols).sumOf { c ->
            rows.indices.maxOf { r -> cell(r, c).split(' ').maxOf { measure.width(if (r == 0 && rows.size > 1) base.copy(bold = true) else base, it) } }.toDouble()
        }.toFloat()
        val base = body.copy(size = body.size * TABLE_SCALE, lineSpacing = 1f, align = TextAlignment.LEFT)
        val fit = ((avail - cols * pad) / words(base)).coerceIn(MIN_TABLE_SHRINK, 1f)
        val style = base.copy(size = base.size * fit)
        val header = style.copy(bold = true)
        fun styleOf(r: Int) = if (r == 0 && rows.size > 1) header else style
        val natural = FloatArray(cols) { c -> rows.indices.maxOf { measure.width(styleOf(it), cell(it, c)) } + CELL_PAD * 2 }
        val longest = FloatArray(cols) { c ->
            rows.indices.maxOf { r -> cell(r, c).split(' ').maxOf { measure.width(styleOf(r), it) } } + pad
        }
        val widths = when {
            natural.sum() <= avail -> natural
            longest.sum() >= avail -> FloatArray(cols) { longest[it] * avail / longest.sum() }
            else -> {
                val spare = avail - longest.sum()
                val want = FloatArray(cols) { natural[it] - longest[it] }
                FloatArray(cols) { longest[it] + spare * want[it] / want.sum().coerceAtLeast(1f) }
            }
        }
        val textHeights = rows.indices.map { r -> (0 until cols).maxOf { c -> measure.height(styleOf(r), cell(r, c), widths[c] - CELL_PAD * 2) } }
        val heights = textHeights.map { ceil((it + CELL_PAD * 2 - 0.5f) / step) * step }
        val hasHeader = rows.size > 1
        val fill = if (hasHeader) tableFill ?: termMark?.color?.let { (it and 0xFFFFFF) or 0x40000000 } ?: 0x22000000 else 0
        var segTop = rule(cursor + 2f)
        val firstNeed = heights[0] + if (hasHeader) heights[1] else 0f
        if (!fits(firstNeed, segTop)) {
            breakColumn()
            segTop = rule(cursor + 2f)
        }
        pendingHeading = null
        var y = segTop
        val seg = mutableListOf<Float>()
        val segCells = mutableListOf<String>()
        fun addRow(r: Int) {
            for (c in 0 until cols) segCells += cell(r, c)
            seg += heights[r]
            y += heights[r]
        }
        fun flush() {
            page.add(0, Table(newId(), left, segTop, widths.toList(), seg.toList(), segCells.toList(), tableLine, fill, style.size, style.font, style.color, TableBuilder.LINE_WIDTH / 2))
            segCells.clear()
        }
        if (hasHeader) addRow(0)
        for (r in (if (hasHeader) 1 else 0) until rows.size) {
            if (seg.size > (if (hasHeader) 1 else 0) && !fits(heights[r], y)) {
                flush()
                seg.clear()
                newPage()
                segTop = rule(cursor + 2f)
                y = segTop
                if (hasHeader) addRow(0)
            }
            addRow(r)
        }
        flush()
        cursor = y + 2f
    }

    /** Moves on to the next column, taking along a heading that would otherwise end it. */
    private fun darken(color: Int): Int {
        fun ch(shift: Int) = ((color shr shift and 0xFF) * ACCENT_SHADE).toInt() shl shift
        return 0xFF shl 24 or ch(16) or ch(8) or ch(0)
    }

    private fun breakColumn() {
        val carried = pendingHeading
        carried?.let { (list, items, _) -> list.removeAll(items.toSet()) }
        newPage()
        carried?.third?.invoke()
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
        const val WORD_SLACK = 4f
        const val MIN_TABLE_SHRINK = 0.7f
        const val ACCENT_SHADE = 0.55f
        const val MUTED_ALPHA = 0x99
        const val CALLOUT_PAD = 4f
        const val CALLOUT_EDGE = 0xAA
        const val CALLOUT_FILL = 0x26
        const val INK = 0xFF1C1B1F.toInt()
        const val HEAD_SCALE = 1.15f
    }
}
