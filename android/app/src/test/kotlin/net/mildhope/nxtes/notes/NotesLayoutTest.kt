package net.mildhope.nxtes.notes

import net.mildhope.nxtes.data.Background
import net.mildhope.nxtes.data.InkStroke
import net.mildhope.nxtes.data.InputTool
import net.mildhope.nxtes.data.PageContent
import net.mildhope.nxtes.data.Pattern
import net.mildhope.nxtes.data.Pen
import net.mildhope.nxtes.data.Table
import net.mildhope.nxtes.data.TextBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.ceil

class NotesLayoutTest {
    private val measure = object : TextMeasure {
        fun chars(style: TextBox) = style.size * 0.5f
        override fun width(style: TextBox, text: String) = text.length * chars(style)
        override fun height(style: TextBox, text: String, width: Float) =
            ceil(width(style, text) / width).coerceAtLeast(1f) * lineHeight(style) * style.lineSpacing
        override fun ascent(style: TextBox) = style.size * 0.8f
        override fun lineHeight(style: TextBox) = style.size * 1.2f
    }

    private var ids = 0
    private fun id() = "id${ids++}"

    private fun highlight(color: Int, x0: Float, x1: Float, y: Float) =
        InkStroke(id(), Pen.HIGHLIGHTER, color, 10f, InputTool.STYLUS, 0, 0L, floatArrayOf(x0, x1), floatArrayOf(y, y), intArrayOf(0, 16))

    private val green = 0x80B0E070.toInt()
    private val pink = 0x80E080A0.toInt()
    private val yellow = 0x80F0E080.toInt()
    private val tablePink = 0xFFD06090.toInt()

    /** A title over one text box of lines, each line's start highlighted, and a pink table. */
    private val page = PageContent(
        strokes = listOf(
            highlight(green, 12f, 60f, 110f), highlight(green, 12f, 70f, 132f),
            highlight(pink, 12f, 80f, 176f), highlight(yellow, 12f, 50f, 198f), highlight(yellow, 12f, 66f, 220f),
        ),
        objects = listOf(
            Table(id(), 30f, 240f, listOf(150f, 150f), listOf(22f, 44f), listOf("a", "b", "c", "d"), tablePink, 0x40F0A0C0),
            TextBox(id(), "fonética e fonologia", 120f, 30f, 360f, 50f, font = "script", size = 40f),
            TextBox(id(), "fonética e fonologia", 122f, 32f, 360f, 50f, font = "script", size = 40f, color = 0xFFE07090.toInt()),
            TextBox(id(), "fonética – som físico\nfonologia – som mental\n\nondas sonoras:\nvogais = periódicas\nconsoantes = aperiódicas", 14f, 100f, 560f, 130f, font = "hand", size = 12f),
        ),
    )

    private val spec = NotesSpec(
        title = "Fonética",
        parts = listOf(
            NotesPart("PARTE 1 – Ideias", listOf(
                NotesBlock("heading", "1.1 Base"),
                NotesBlock("term", "o estudo das línguas.", term = "Linguística"),
                NotesBlock("table", rows = listOf(listOf("x", "y"), listOf("1", "2"))),
            )),
            NotesPart("PARTE 2 – Sons", listOf(NotesBlock("paragraph", "Texto."))),
        ),
    )

    private fun build(first: PageContent, samples: List<PageContent> = emptyList()) =
        NotesLayout(first, samples, 595f, 842f, Background(Pattern.LINED), measure, ::id).build(spec)

    @Test
    fun aOnePageSourceLendsItsBodyHighlightsAndTable() {
        val pages = build(page)
        assertEquals(2, pages.size)
        val first = pages[0]
        val texts = first.objects.filterIsInstance<TextBox>()
        assertEquals(2, texts.count { it.text == "Fonética" && it.font == "script" })
        val body = texts.filter { it.font != "script" }
        assertTrue(body.all { it.font == "hand" })
        assertTrue(body.all { it.x >= 14f })
        assertTrue(texts.any { it.text == "PARTE 1 – Ideias" && it.bold })
        val table = first.objects.filterIsInstance<Table>().single()
        assertEquals(tablePink, table.color)
        assertEquals(0x40F0A0C0, table.fill)
        // Every highlight sits behind a line of the notes, none left where the source had them.
        for (s in first.strokes) {
            assertTrue(body.any { b -> s.y.all { it in b.y..(b.y + b.height) } && s.x.min() >= b.x - 3f })
        }
        val label = body.first { it.text == "PARTE 1 – Ideias" }
        assertEquals(pink, first.strokes.first { it.y.first() in label.y..(label.y + label.height) }.color)
        val term = body.first { it.text.startsWith("Linguística") }
        assertEquals(green, first.strokes.first { it.y.first() in term.y..(term.y + term.height) }.color)
    }

    @Test
    fun aCentredTitleStaysCentred() {
        val title = build(page)[0].objects.filterIsInstance<TextBox>().first { it.font == "script" }
        val textMiddle = title.x + measure.width(title, "Fonética") / 2
        val sourceMiddle = 120f + measure.width(title, "fonética e fonologia") / 2
        assertEquals(sourceMiddle, textMiddle, 0.5f)
    }

    @Test
    fun aSourceWithLaterPagesKeepsItsSlots() {
        val sample = PageContent(objects = listOf(TextBox(id(), "x", 40f, 100f, 400f, 20f, font = "body", size = 11f)))
        val first = PageContent(objects = listOf(
            TextBox(id(), "TÍTULO", 40f, 30f, 300f, 40f, font = "title", size = 30f),
            TextBox(id(), "SEMANA", 40f, 75f, 200f, 16f, font = "label", size = 10f),
            TextBox(id(), "Heading", 40f, 100f, 200f, 18f, font = "head", size = 13f),
        ))
        val pages = build(first, listOf(sample))
        val texts = pages[0].objects.filterIsInstance<TextBox>()
        assertTrue(texts.any { it.text == "PARTE 1 – Ideias" && it.font == "label" })
        assertTrue(texts.any { it.text == "1.1 Base" && it.font == "head" })
        assertTrue(texts.any { it.font == "body" })
    }
}
