package net.mildhope.nxtes.notes

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.graphics.Bitmap
import android.text.TextPaint
import kotlinx.serialization.json.Json
import net.mildhope.nxtes.data.Background
import net.mildhope.nxtes.data.Document
import net.mildhope.nxtes.data.LibraryStore
import net.mildhope.nxtes.data.PageContent
import net.mildhope.nxtes.data.Paper
import net.mildhope.nxtes.data.PaperSize
import net.mildhope.nxtes.data.Table
import net.mildhope.nxtes.data.TemplateChoice
import net.mildhope.nxtes.data.TextBox
import net.mildhope.nxtes.page.PagePainter
import net.mildhope.nxtes.page.PageResources
import java.util.UUID

private val json = Json { ignoreUnknownKeys = true }

/** Measures with the fonts the document has. */
class PaintMeasure(private val typeface: (String) -> Typeface) : TextMeasure {
    private val resources = object : PageResources {
        override fun bitmap(blob: String): Bitmap? = null

        override fun typeface(font: String) = this@PaintMeasure.typeface(font)
    }

    private fun paint(style: TextBox) = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG).apply {
        textSize = style.size
        typeface = Typeface.create(typeface(style.font), PagePainter.typefaceStyle(style.bold, style.italic))
        letterSpacing = style.letterSpacing
    }

    override fun height(style: TextBox, text: String, width: Float): Float =
        PagePainter.textLayout(style.copy(text = text, width = width), resources).height.toFloat()

    override fun width(style: TextBox, text: String) = paint(style).measureText(text)

    override fun ascent(style: TextBox) = -paint(style).fontMetrics.ascent

    override fun lineHeight(style: TextBox) = paint(style).fontMetrics.let { it.descent - it.ascent }

    override fun offset(box: TextBox, index: Int) = PagePainter.textLayout(box, resources).getPrimaryHorizontal(index)
}

/**
 * Makes a new document from the notes in [uri], laid out in the style of [sourceId]: its first page
 * starts every part, its other pages lend the body text and highlighter. The source is left as it is.
 */
fun LibraryStore.createNotes(context: Context, sourceId: String, uri: Uri, typeface: (documentId: String, font: String) -> Typeface): Document {
    val spec = context.contentResolver.openInputStream(uri)!!.use { json.decodeFromString<NotesSpec>(it.readBytes().decodeToString()) }
    val swaps = spec.fonts.map { (from, to) -> font(from) to font(to) }
    val copyId = duplicate(sourceId) { spec.name ?: "$it · apontamentos" }
    val keys = swaps.associate { (from, to) -> PageContent.FONT_BLOB + from.blob to useFont(copyId, to.blob) }
    spec.pattern?.let { pattern ->
        val page = state.value.document(copyId)!!.pages.first()
        val size = PaperSize.entries.minBy { kotlin.math.abs(it.width - minOf(page.width, page.height)) }
        val background = Background(pattern, page.background?.paper ?: Paper.WHITE)
        setPagesTemplate(copyId, listOf(page.id), TemplateChoice(background, size, page.width > page.height))
    }
    val doc = state.value.document(copyId)!!
    val first = doc.pages.first()
    val others = doc.pages.drop(1).map { it.id }
    val layout = NotesLayout(
        first = readPage(copyId, first.id).withFonts(keys),
        samples = others.map { readPage(copyId, it).withFonts(keys) },
        width = first.width,
        height = first.height,
        background = first.background,
        measure = PaintMeasure { typeface(copyId, it) },
        newId = { UUID.randomUUID().toString() },
    )
    val contents = layout.build(spec)
    repeat(contents.size - 1) { duplicatePages(copyId, listOf(first.id)) }
    val pages = state.value.document(copyId)!!.pages.filter { it.id !in others }
    writePages(copyId, pages.zip(contents).toMap().mapKeys { it.key.id })
    if (others.isNotEmpty()) deletePages(copyId, others)
    return state.value.document(copyId)!!
}

private fun LibraryStore.font(name: String) =
    fonts.value.find { it.name.equals(name, ignoreCase = true) } ?: throw IllegalArgumentException("No added font named $name")

private fun PageContent.withFonts(keys: Map<String, String>) = if (keys.isEmpty()) this else copy(
    objects = objects.map {
        when (it) {
            is TextBox -> keys[it.font]?.let { f -> it.copy(font = f) } ?: it
            is Table -> keys[it.font]?.let { f -> it.copy(font = f) } ?: it
            else -> it
        }
    },
)
