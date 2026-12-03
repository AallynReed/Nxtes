package net.mildhope.nxtes.ai

import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import net.mildhope.nxtes.NxtesApplication
import net.mildhope.nxtes.R
import net.mildhope.nxtes.data.Document
import net.mildhope.nxtes.data.MarkKind
import net.mildhope.nxtes.data.PageContent
import net.mildhope.nxtes.data.Picture
import net.mildhope.nxtes.data.Table
import net.mildhope.nxtes.data.TemplateChoice
import net.mildhope.nxtes.data.TextBox
import net.mildhope.nxtes.data.TextMark
import net.mildhope.nxtes.edit.HIGHLIGHT_COLORS
import net.mildhope.nxtes.edit.TableBuilder
import net.mildhope.nxtes.edit.bounds
import net.mildhope.nxtes.edit.fitted
import net.mildhope.nxtes.edit.isWriting
import net.mildhope.nxtes.page.PagePainter
import java.util.UUID

/** What a tool call gave back, and the line shown in the chat for a change it made. */
class ToolOutcome(val text: String, val error: Boolean = false, val action: String? = null)

/** The app actions Claude can call, and running them. */
class AssistantTools(private val app: NxtesApplication, private val assistant: Assistant) {

    suspend fun run(name: String, input: JsonObject): ToolOutcome = try {
        when (name) {
            "list_documents" -> listDocuments()
            "search" -> search(input.text("query"))
            "read_pages" -> readPages(input.optText("document_id"), input.number("from") ?: 1, input.number("to"))
            "read_handwriting" -> readHandwriting(input.number("page"))
            "open_document" -> openDocument(input.text("document_id"), input.number("page") ?: 1)
            "go_to_page" -> goToPage(input.number("page") ?: 1)
            "add_text_box" -> addTextBox(input)
            "add_table" -> addTable(input)
            "highlight_text" -> highlight(input)
            "get_todos" -> ToolOutcome(todosText())
            "add_todo" -> app.todos.add(input.text("text")).let { ToolOutcome("Added to-do ${it.id}.", action = app.getString(R.string.ai_did_todo, it.text)) }
            "set_todo_done" -> setTodo(input.text("id"), input["done"]?.jsonPrimitive?.booleanOrNull ?: true)
            "create_note" -> createNote(input.text("title"), input.optText("folder_id"))
            "rename_document" -> rename(input.text("document_id"), input.text("title"))
            "move_document" -> move(input.text("document_id"), input.optText("folder_id"))
            else -> ToolOutcome("Unknown tool $name.", error = true)
        }
    } catch (e: ToolProblem) {
        ToolOutcome(e.message ?: "Failed.", error = true)
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        android.util.Log.w("Assistant", "Tool $name failed", e)
        ToolOutcome("Failed: ${e.message}", error = true)
    }

    private fun host(): ViewerHost = assistant.host ?: throw ToolProblem("No document is open.")

    private fun document(id: String?): Document {
        val library = app.library.state.value
        val doc = if (id == null) host().document else library.document(id)
        if (doc == null || doc.trashedAt != null) throw ToolProblem("No document with id $id.")
        return doc
    }

    private fun pageIndex(doc: Document, page: Int?): Int {
        val p = page ?: (host().currentPage + 1)
        if (p !in 1..doc.pages.size) throw ToolProblem("Page $p doesn't exist; the document has ${doc.pages.size} pages.")
        return p - 1
    }

    private fun listDocuments(): ToolOutcome {
        val library = app.library.state.value
        val out = StringBuilder()
        library.folders.filter { it.trashedAt == null && !library.isInTrash(it.parentId) }.forEach {
            out.appendLine("folder ${it.id}: \"${it.name}\"${it.parentId?.let { p -> " in $p" } ?: ""}")
        }
        library.documents.filter { it.trashedAt == null && !library.isInTrash(it.folderId) }.sortedByDescending { it.modified }.forEach {
            out.appendLine("document ${it.id}: \"${it.title}\", ${it.pages.size} pages, ${if (it.note) "note" else "PDF"}${it.folderId?.let { f -> ", in folder $f" } ?: ""}")
        }
        return ToolOutcome(out.toString().ifEmpty { "The library is empty." })
    }

    private fun search(query: String): ToolOutcome {
        val library = app.library.state.value
        val hits = app.searchIndex.search(query, MAX_HITS)
        if (hits.isEmpty()) return ToolOutcome("Nothing found for \"$query\".")
        return ToolOutcome(hits.joinToString("\n") { hit ->
            val title = library.document(hit.documentId)?.title ?: "?"
            "\"$title\" (${hit.documentId}) page ${hit.pageIndex + 1}: ${hit.snippet.replace("\u0001", "").replace("\u0002", "")}"
        })
    }

    private suspend fun readPages(id: String?, from: Int, to: Int?): ToolOutcome {
        val doc = document(id)
        val first = from.coerceIn(1, doc.pages.size)
        val last = (to ?: first).coerceIn(first, minOf(doc.pages.size, first + MAX_PAGES - 1))
        val host = assistant.host?.takeIf { it.document.id == doc.id }
        val out = StringBuilder("\"${doc.title}\", ${doc.pages.size} pages\n")
        for (i in first - 1 until last) {
            val page = doc.pages[i]
            val content = if (host != null) {
                host.ink.ensureLoaded(listOf(page.id))
                host.ink.content(page.id)
            } else {
                runCatching { app.library.readPage(doc.id, page.id) }.getOrDefault(PageContent.EMPTY)
            }
            val pdf = page.pdf?.let { src ->
                if (host != null) host.pdfText(i)?.text
                else runCatching { app.pdf.text(app.library.blobFile(doc.id, src.blob), src.index).text }.getOrNull()
            }
            out.appendLine("--- Page ${i + 1} (${page.width.toInt()}×${page.height.toInt()} pt) ---")
            pdf?.trim()?.takeIf { it.isNotEmpty() }?.let { out.appendLine(it.take(MAX_PAGE_CHARS)) }
            out.append(describe(content))
        }
        if (last < (to ?: last)) out.appendLine("(Stopped at page $last; ask for the rest separately.)")
        return ToolOutcome(out.toString())
    }

    private fun describe(content: PageContent): String {
        val out = StringBuilder()
        content.objects.sortedBy { top(it) }.forEach { o ->
            when (o) {
                is TextBox -> if (o.text.isNotBlank()) out.appendLine("[text box at ${o.x.toInt()},${o.y.toInt()}] ${o.text}")
                is Table -> {
                    out.appendLine("[table at ${o.x.toInt()},${o.y.toInt()}, ${o.rows}×${o.columns}]")
                    for (r in 0 until o.rows) out.appendLine((0 until o.columns).joinToString(" | ") { o.cell(r, it) })
                }
                is Picture -> out.appendLine(if (o.sticker) "[sticker]" else "[picture]")
                else -> {}
            }
        }
        content.notes.forEach { out.appendLine("[sticky note] ${it.text}") }
        content.marks.filter { it.kind == MarkKind.HIGHLIGHT && it.text.isNotBlank() }.forEach { out.appendLine("[highlighted] ${it.text}") }
        val writing = content.strokes.count { it.isWriting }
        if (writing > 0) out.appendLine("[$writing handwritten strokes; read_handwriting turns them into text]")
        return out.toString()
    }

    private fun top(o: net.mildhope.nxtes.data.PageObject) = when (o) {
        is TextBox -> o.y
        is Table -> o.y
        is Picture -> o.cy - o.height / 2
        else -> 0f
    }

    private suspend fun readHandwriting(page: Int?): ToolOutcome {
        val host = host()
        val index = pageIndex(host.document, page)
        val id = host.document.pages[index].id
        host.ink.ensureLoaded(listOf(id))
        val strokes = host.ink.content(id).strokes.filter { it.isWriting }
        if (strokes.isEmpty()) return ToolOutcome("There's no handwriting on page ${index + 1}.")
        val text = runCatching { app.handwriting.read(strokes) }.getOrElse { throw ToolProblem("Reading the handwriting failed: ${it.message}") }
        return ToolOutcome("Handwriting on page ${index + 1} (machine-read, may have mistakes):\n$text")
    }

    private suspend fun openDocument(id: String, page: Int): ToolOutcome {
        val doc = document(id)
        val index = (page - 1).coerceIn(0, doc.pages.size - 1)
        if (assistant.host?.document?.id == doc.id) {
            host().viewport.goToPage(index)
        } else {
            host().open(doc.id, index)
            withTimeoutOrNull(OPEN_WAIT_MS) { snapshotFlow { assistant.host?.document?.id }.first { it == doc.id } }
                ?: throw ToolProblem("The document didn't open.")
        }
        return ToolOutcome("Opened \"${doc.title}\" at page ${index + 1}.", action = app.getString(R.string.ai_did_open, doc.title, index + 1))
    }

    private fun goToPage(page: Int): ToolOutcome {
        val host = host()
        val index = pageIndex(host.document, page)
        host.viewport.goToPage(index)
        return ToolOutcome("Showing page ${index + 1}.", action = app.getString(R.string.ai_did_page, index + 1))
    }

    /** Below what's already on the page, or near the top of an empty one. */
    private fun freeTop(content: PageContent): Float {
        val bottoms = content.objects.map {
            when (it) {
                is TextBox -> it.y + it.height
                is Table -> it.y + it.heights.sum()
                is Picture -> it.cy + it.height / 2
                else -> 0f
            }
        } + content.strokes.map { it.bounds.bottom }
        return (bottoms.maxOrNull() ?: 0f) + GAP
    }

    private suspend fun addTextBox(input: JsonObject): ToolOutcome {
        val host = host()
        val index = pageIndex(host.document, input.number("page"))
        val page = host.document.pages[index]
        host.ink.ensureLoaded(listOf(page.id))
        val style = host.tools.textStyle
        val x = (input.decimal("x") ?: MARGIN).coerceIn(0f, page.width - MIN_WIDTH)
        val y = (input.decimal("y") ?: freeTop(host.ink.content(page.id)).coerceAtMost(page.height - 2 * MARGIN)).coerceIn(0f, page.height - 10f)
        val width = (input.decimal("width") ?: (page.width - x - MARGIN)).coerceIn(MIN_WIDTH, page.width - x)
        val size = (input.decimal("font_size") ?: style.size).coerceIn(6f, 72f)
        val draft = TextBox(
            UUID.randomUUID().toString(), input.text("text"), x, y, width, size * 1.4f,
            font = style.font, size = size, color = style.color,
        )
        val box = draft.copy(height = PagePainter.textLayout(draft, host.resources).height.toFloat().coerceAtLeast(size * 1.4f))
        host.ink.update(page.id) { it.copy(objects = it.objects + box) }
        host.viewport.goToPage(index)
        return ToolOutcome(
            "Added a text box on page ${index + 1} at ${x.toInt()},${y.toInt()}, ${box.width.toInt()}×${box.height.toInt()} pt.",
            action = app.getString(R.string.ai_did_text, index + 1),
        )
    }

    private suspend fun addTable(input: JsonObject): ToolOutcome {
        val host = host()
        val index = pageIndex(host.document, input.number("page"))
        val page = host.document.pages[index]
        host.ink.ensureLoaded(listOf(page.id))
        val rows = input["rows"]?.jsonArray?.map { row -> row.jsonArray.map { it.jsonPrimitive.contentOrNull.orEmpty() } }
            ?.takeIf { it.isNotEmpty() } ?: throw ToolProblem("rows is required.")
        val columns = rows.maxOf { it.size }.coerceAtLeast(1)
        if (rows.size > MAX_TABLE || columns > MAX_COLUMNS) throw ToolProblem("Tables are limited to $MAX_TABLE rows and $MAX_COLUMNS columns.")
        val header = input["header"]?.jsonPrimitive?.booleanOrNull ?: true
        val built = TableBuilder.build(rows.size, columns, page.width / 2, page.height / 2, page.width, page.height, TABLE_COLOR, header, UUID.randomUUID().toString())
        val top = input.decimal("y") ?: freeTop(host.ink.content(page.id)).coerceAtMost(page.height - built.heights.sum())
        val left = input.decimal("x") ?: MARGIN
        val filled = built.copy(
            x = left.coerceIn(0f, (page.width - built.widths.sum()).coerceAtLeast(0f)),
            y = top.coerceAtLeast(0f),
            cells = List(rows.size * columns) { rows[it / columns].getOrElse(it % columns) { "" } },
            font = host.tools.textStyle.font,
        ).fitted(host.resources)
        host.ink.update(page.id) { it.copy(objects = it.objects + filled) }
        host.viewport.goToPage(index)
        return ToolOutcome("Added a ${rows.size}×$columns table on page ${index + 1}.", action = app.getString(R.string.ai_did_table, index + 1))
    }

    private suspend fun highlight(input: JsonObject): ToolOutcome {
        val host = host()
        val index = pageIndex(host.document, input.number("page"))
        val page = host.document.pages[index]
        val text = host.pdfText(index) ?: throw ToolProblem("Page ${index + 1} has no PDF text to highlight.")
        val phrase = input.text("text")
        val found = findPhrase(text.text, phrase) ?: throw ToolProblem("\"$phrase\" isn't on page ${index + 1} as written; copy the exact words from read_pages.")
        val color = HIGHLIGHT_COLORS[COLOR_NAMES.indexOf(input.optText("color") ?: "yellow").coerceAtLeast(0)]
        val mark = TextMark(UUID.randomUUID().toString(), MarkKind.HIGHLIGHT, color, text.rects(found.first, found.last), text.textOf(found.first, found.last))
        host.ink.update(page.id) { it.copy(marks = it.marks + mark) }
        host.viewport.goToPage(index)
        return ToolOutcome("Highlighted on page ${index + 1}.", action = app.getString(R.string.ai_did_highlight, mark.text.take(40), index + 1))
    }

    private fun todosText() = app.todos.items.joinToString("\n") { "${it.id}: [${if (it.done) "x" else " "}] ${it.text}" }.ifEmpty { "The to-do list is empty." }

    private fun setTodo(id: String, done: Boolean): ToolOutcome {
        val todo = app.todos.items.find { it.id == id } ?: throw ToolProblem("No to-do with id $id.")
        app.todos.setDone(id, done)
        return ToolOutcome("Done.", action = app.getString(if (done) R.string.ai_did_done else R.string.ai_did_undone, todo.text))
    }

    private fun createNote(title: String, folderId: String?): ToolOutcome {
        if (folderId != null && app.library.state.value.folder(folderId) == null) throw ToolProblem("No folder with id $folderId.")
        val doc = app.library.createNote(title.ifBlank { "Nota" }, folderId, TemplateChoice(), null)
        return ToolOutcome("Created note ${doc.id} \"${doc.title}\" with ${doc.pages.size} page. Use open_document to work in it.", action = app.getString(R.string.ai_did_note, doc.title))
    }

    private suspend fun rename(id: String, title: String): ToolOutcome {
        val doc = document(id)
        if (title.isBlank()) throw ToolProblem("The title can't be empty.")
        if (!assistant.ask(app.getString(R.string.ai_ask_rename, doc.title, title))) return ToolOutcome("The user said no.")
        app.library.rename(doc.id, title)
        return ToolOutcome("Renamed.", action = app.getString(R.string.ai_did_rename, title))
    }

    private suspend fun move(id: String, folderId: String?): ToolOutcome {
        val doc = document(id)
        val folder = folderId?.let { app.library.state.value.folder(it) ?: throw ToolProblem("No folder with id $it.") }
        val where = folder?.name ?: app.getString(R.string.ai_library)
        if (!assistant.ask(app.getString(R.string.ai_ask_move, doc.title, where))) return ToolOutcome("The user said no.")
        app.library.move(doc.id, folder?.id)
        return ToolOutcome("Moved.", action = app.getString(R.string.ai_did_move, doc.title, where))
    }

    companion object {
        private const val MAX_HITS = 30
        private const val MAX_PAGES = 20
        private const val MAX_PAGE_CHARS = 12_000
        private const val OPEN_WAIT_MS = 5_000L
        private const val MARGIN = 36f
        private const val GAP = 16f
        private const val MIN_WIDTH = 60f
        private const val MAX_TABLE = 40
        private const val MAX_COLUMNS = 8
        private const val TABLE_COLOR = 0xFF455A64.toInt()
        private val COLOR_NAMES = listOf("yellow", "green", "blue", "pink", "orange")

        val definitions: JsonArray = buildJsonArray {
            tool("list_documents", "Lists the library: folders and documents with their ids, page counts and folders.")
            tool("search", "Searches the text of every document. Returns document ids, page numbers and snippets.") {
                string("query", "Words to find.", required = true)
            }
            tool(
                "read_pages",
                "Reads pages of a document: its PDF text, typed text boxes, tables, sticky notes and highlights, with each page's size in points. " +
                    "Up to 20 pages at a time. Leave out document_id for the open document.",
            ) {
                string("document_id", "Leave out for the open document.")
                integer("from", "First page, from 1.", required = true)
                integer("to", "Last page; leave out for one page.")
            }
            tool("read_handwriting", "Turns the handwriting on a page of the open document into text. Slower than read_pages; use it when a page has handwritten strokes.") {
                integer("page", "Page number from 1; leave out for the page on screen.")
            }
            tool("open_document", "Opens a document in the viewer at a page. Writing tools work on the open document.") {
                string("document_id", "The document's id.", required = true)
                integer("page", "Page number from 1.")
            }
            tool("go_to_page", "Shows a page of the open document.") {
                integer("page", "Page number from 1.", required = true)
            }
            tool(
                "add_text_box",
                "Adds typed text to a page of the open document, in the user's current font. Without x and y it goes below what's already on the page. " +
                    "Lines starting with \"• \" show as bullet points.",
            ) {
                integer("page", "Page number from 1; leave out for the page on screen.")
                string("text", "The text; may have several lines.", required = true)
                number("x", "Left edge in points from the page's left.")
                number("y", "Top edge in points from the page's top.")
                number("width", "Width in points.")
                number("font_size", "Size in points; leave out for the user's current size.")
            }
            tool("add_table", "Adds a table to a page of the open document. Without x and y it goes below what's already on the page.") {
                integer("page", "Page number from 1; leave out for the page on screen.")
                putJsonObject("rows") {
                    put("type", "array")
                    put("description", "Rows of cell texts, the first row being the header when header is true.")
                    putJsonObject("items") {
                        put("type", "array")
                        putJsonObject("items") { put("type", "string") }
                    }
                }
                boolean("header", "Whether the first row is a shaded header. Defaults to true.")
                number("x", "Left edge in points.")
                number("y", "Top edge in points.")
                required += "rows"
            }
            tool("highlight_text", "Highlights words in the PDF text of a page of the open document. Copy the words exactly as read_pages gave them.") {
                integer("page", "Page number from 1; leave out for the page on screen.")
                string("text", "The exact words to highlight.", required = true)
                enum("color", COLOR_NAMES, "Highlighter color; yellow if left out.")
            }
            tool("get_todos", "Lists the user's to-do list with ids and whether each is done.")
            tool("add_todo", "Adds a task to the user's to-do list.") {
                string("text", "The task.", required = true)
            }
            tool("set_todo_done", "Ticks a to-do as done, or unticks it.") {
                string("id", "The to-do's id from get_todos.", required = true)
                boolean("done", "true to tick, false to untick.")
            }
            tool("create_note", "Creates a new blank note document and returns its id. It isn't opened; call open_document to write in it.") {
                string("title", "The note's title.", required = true)
                string("folder_id", "The folder to put it in; leave out for the top of the library.")
            }
            tool("rename_document", "Renames a document. The user is asked to confirm first.") {
                string("document_id", "The document's id.", required = true)
                string("title", "The new title.", required = true)
            }
            tool("move_document", "Moves a document into a folder. The user is asked to confirm first.") {
                string("document_id", "The document's id.", required = true)
                string("folder_id", "The folder's id; leave out for the top of the library.")
            }
        }
    }
}

private class ToolProblem(message: String) : Exception(message)

/** Where [phrase] is in [text], ignoring case and differences in spacing and line breaks, as the first and last character. */
fun findPhrase(text: String, phrase: String): IntRange? {
    val words = phrase.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (words.isEmpty()) return null
    val pattern = words.joinToString("[\\s\\-­]*") { Regex.escape(it) }
    return Regex(pattern, setOf(RegexOption.IGNORE_CASE)).find(text)?.range
}

private class ToolBuilder {
    val properties = mutableMapOf<String, JsonObject>()
    val required = mutableListOf<String>()

    fun string(name: String, description: String, required: Boolean = false) = prop(name, "string", description, required)
    fun integer(name: String, description: String, required: Boolean = false) = prop(name, "integer", description, required)
    fun number(name: String, description: String, required: Boolean = false) = prop(name, "number", description, required)
    fun boolean(name: String, description: String) = prop(name, "boolean", description, false)

    fun enum(name: String, values: List<String>, description: String) {
        properties[name] = buildJsonObject {
            put("type", "string")
            put("description", description)
            putJsonArray("enum") { values.forEach { add(JsonPrimitive(it)) } }
        }
    }

    fun putJsonObject(name: String, block: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit) {
        properties[name] = buildJsonObject(block)
    }

    private fun prop(name: String, type: String, description: String, required: Boolean) {
        properties[name] = buildJsonObject {
            put("type", type)
            put("description", description)
        }
        if (required) this.required += name
    }
}

private fun kotlinx.serialization.json.JsonArrayBuilder.tool(name: String, description: String, params: ToolBuilder.() -> Unit = {}) {
    val b = ToolBuilder().apply(params)
    addJsonObject {
        put("name", name)
        put("description", description)
        putJsonObject("input_schema") {
            put("type", "object")
            put("properties", JsonObject(b.properties))
            if (b.required.isNotEmpty()) putJsonArray("required") { b.required.forEach { add(JsonPrimitive(it)) } }
            put("additionalProperties", false)
        }
    }
}

private fun JsonObject.optText(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

private fun JsonObject.text(key: String) = optText(key) ?: throw ToolProblem("$key is required.")

private fun JsonObject.number(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()?.toInt()

private fun JsonObject.decimal(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull?.toFloatOrNull()
