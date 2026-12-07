package net.mildhope.nxtes.notes

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Typeface
import android.text.StaticLayout
import android.text.TextPaint
import net.mildhope.nxtes.data.Document
import net.mildhope.nxtes.data.InkStroke
import net.mildhope.nxtes.data.LibraryStore
import net.mildhope.nxtes.data.PageContent
import net.mildhope.nxtes.data.Pen
import net.mildhope.nxtes.data.Table
import net.mildhope.nxtes.data.TextAlignment
import net.mildhope.nxtes.data.TextBox
import net.mildhope.nxtes.page.PagePainter
import net.mildhope.nxtes.page.PageResources
import java.util.UUID

/**
 * A copy of [sourceId] whose text in the added font [fromBlob] is set in [toBlob] instead. Each box
 * keeps its line spacing and baseline, shrinking a little if its text would take more lines, and
 * highlighter and underline ink over that text moves with the words it was on.
 */
fun LibraryStore.copyWithFont(sourceId: String, fromBlob: String, toBlob: String, name: String, typeface: (documentId: String, font: String) -> Typeface): Document {
    val copyId = duplicate(sourceId) { name }
    val from = PageContent.FONT_BLOB + fromBlob
    val to = useFont(copyId, toBlob)
    val resources = object : PageResources {
        override fun bitmap(blob: String): Bitmap? = null

        override fun typeface(font: String) = typeface(copyId, font)
    }
    val changed = state.value.document(copyId)!!.pages.associate { page ->
        page.id to readPage(copyId, page.id).let { it.withFont(from, to, resources) ?: it }
    }
    writePages(copyId, changed)
    return state.value.document(copyId)!!
}

private fun PageContent.withFont(from: String, to: String, resources: PageResources): PageContent? {
    val swapped = mutableListOf<Pair<TextBox, TextBox>>()
    val objects = objects.map {
        when {
            it is TextBox && it.font == from -> refit(it, to, resources).also { new -> swapped += it to new }
            it is Table && it.font == from -> it.copy(font = to)
            else -> it
        }
    }
    if (objects == this.objects) return null
    val glyphs = swapped.filter { (old, _) -> old.rotation == 0f && old.text.isNotBlank() }
        .map { (old, new) -> Triple(old, new, glyphs(old, resources) to glyphs(new, resources)) }
    val strokes = strokes.flatMap { stroke ->
        val (old, new, g) = glyphs.map { it to pointsOver(stroke, it.third.first, it.first.x, it.first.y) }
            .filter { (b, hits) -> hits * 2 >= stroke.pointCount && marks(stroke, b.third.first) }
            .maxByOrNull { it.second }?.first ?: return@flatMap listOf(stroke)
        followStroke(stroke, g.first, g.second, old.x, old.y, new.x, new.y) { UUID.randomUUID().toString() }
    }
    return copy(objects = objects, strokes = strokes)
}

/** Whether the stroke is a highlighter, or flat like an underline. */
private fun marks(stroke: InkStroke, glyphs: Glyphs): Boolean {
    val pitch = if (glyphs.tops.size > 1) glyphs.tops[1] - glyphs.tops[0] else glyphs.baselines[0] - glyphs.tops[0]
    return stroke.pen == Pen.HIGHLIGHTER || stroke.pen == Pen.MARKER || strokeHeight(stroke) <= pitch * FLAT
}

/** [box] in [font], spaced so its lines fall where they did and no wider than it was. */
private fun refit(box: TextBox, font: String, resources: PageResources): TextBox {
    val old = PagePainter.textLayout(box, resources)
    fun spaced(size: Float): TextBox {
        val b = box.copy(font = font, size = size)
        return b.copy(lineSpacing = box.lineSpacing * pitch(box, resources) / pitch(b, resources))
    }
    var fitted = spaced(box.size)
    var layout = PagePainter.textLayout(fitted, resources)
    var tries = 0
    while (layout.lineCount > old.lineCount && tries++ < MAX_TRIES) {
        val paint = paint(fitted, resources)
        val ratio = (0 until old.lineCount).minOf { line ->
            val text = box.text.substring(old.getLineStart(line), old.getLineEnd(line)).trimEnd()
            val width = paint.measureText(text)
            if (width <= 0f) 1f else old.getLineWidth(line) / width
        }
        fitted = spaced(fitted.size * minOf(ratio, SHRINK))
        layout = PagePainter.textLayout(fitted, resources)
    }
    val dy = old.getLineBaseline(0) - layout.getLineBaseline(0)
    return fitted.copy(y = box.y + dy, height = maxOf(layout.height.toFloat(), box.height))
}

private fun paint(box: TextBox, resources: PageResources) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
    textSize = box.size
    typeface = Typeface.create(resources.typeface(box.font), PagePainter.typefaceStyle(box.bold, box.italic))
    letterSpacing = box.letterSpacing
}

private fun pitch(box: TextBox, resources: PageResources) = paint(box, resources).fontMetrics.let { it.descent - it.ascent }

private fun glyphs(box: TextBox, resources: PageResources): Glyphs {
    val layout: StaticLayout = PagePainter.textLayout(box, resources)
    val n = box.text.length
    val line = IntArray(n) { layout.getLineForOffset(it) }
    val left = FloatArray(n) { layout.getPrimaryHorizontal(it) }
    val right = FloatArray(n) { i ->
        val end = if (i + 1 < n && line[i + 1] == line[i]) layout.getPrimaryHorizontal(i + 1) else left[i] + layout.paint.measureText(box.text, i, i + 1)
        maxOf(end, left[i])
    }
    if (box.align == TextAlignment.JUSTIFIED) justify(box, layout, left, right)
    return Glyphs(
        left = left,
        right = right,
        line = line,
        blank = BooleanArray(n) { box.text[it].isWhitespace() },
        tops = FloatArray(layout.lineCount) { layout.getLineTop(it).toFloat() },
        baselines = FloatArray(layout.lineCount) { layout.getLineBaseline(it).toFloat() },
    )
}

/** Spreads a justified box's characters the way it's drawn, when the layout reports them unspread. */
private fun justify(box: TextBox, layout: StaticLayout, left: FloatArray, right: FloatArray) {
    val text = box.text
    val width = box.width.toInt().coerceAtLeast(1).toFloat()
    for (line in 0 until layout.lineCount) {
        val start = layout.getLineStart(line)
        val end = layout.getLineEnd(line)
        if (line == layout.lineCount - 1 || text.getOrNull(end - 1) == '\n') continue
        val lastInk = (end - 1 downTo start).firstOrNull { !text[it].isWhitespace() } ?: continue
        val spaces = (start until lastInk).count { text[it] == ' ' }
        val slack = width - right[lastInk]
        if (spaces == 0 || slack <= 1f) continue
        val extra = slack / spaces
        var seen = 0
        for (i in start until end) {
            left[i] += extra * seen
            right[i] += extra * seen
            if (text[i] == ' ' && i < lastInk) {
                seen++
                right[i] += extra
            }
        }
    }
}

/** Ink no taller than this many lines counts as an underline. */
private const val FLAT = 0.4f

/** Each try at fitting shrinks the text by at least this much. */
private const val SHRINK = 0.98f
private const val MAX_TRIES = 8
