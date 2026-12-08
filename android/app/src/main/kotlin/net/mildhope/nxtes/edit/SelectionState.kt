package net.mildhope.nxtes.edit

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import net.mildhope.nxtes.data.Affine
import net.mildhope.nxtes.data.PageContent
import net.mildhope.nxtes.data.PageObject
import net.mildhope.nxtes.data.Picture
import net.mildhope.nxtes.data.StickyNote
import net.mildhope.nxtes.data.Table
import net.mildhope.nxtes.data.TextBox
import net.mildhope.nxtes.ink.PageSession
import net.mildhope.nxtes.page.PagePainter
import net.mildhope.nxtes.page.PageResources
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** Where a touch landed on a selection. */
enum class Handle { NONE, BODY, SCALE_TOP_LEFT, SCALE_TOP_RIGHT, SCALE_BOTTOM_RIGHT, SCALE_BOTTOM_LEFT, ROTATE, TEXT_START, TEXT_END, SIDE_LEFT, SIDE_RIGHT }

/** Characters [start] to [end] picked on a PDF page. */
class TextPick(val pageId: String, val text: PageText, val start: Int, val end: Int) {
    val rects: FloatArray by lazy { text.rects(start, end) }
    val string: String get() = text.textOf(start, end)
}

/** One cell of a table. */
data class TableCell(val tableId: String, val row: Int, val column: Int)

/** A text box being typed into: the page it's on and how it looks now. With [cell] it's that cell's text. */
class TextEdit(val pageId: String, val box: TextBox, val isNew: Boolean, val cell: TableCell? = null)

/** A sticky note open for reading and writing; [group] keeps the whole edit one undo step. */
class NoteEdit(val pageId: String, val note: StickyNote, val isNew: Boolean, val group: Any = Any())

/** Items copied with the lasso, with the document whose blobs they use. */
class ContentClip(val documentId: String, val content: PageContent, val bounds: Box)

/**
 * The lasso selection in the open document: what's picked on which page, and the move, resize or
 * turn being dragged right now, which is applied when the drag ends.
 */
@Stable
class SelectionState {
    var pageId by mutableStateOf<String?>(null)
        private set
    var picked by mutableStateOf(Picked())
        private set
    var bounds by mutableStateOf<Box?>(null)
        private set

    /** The transform being dragged, in page points. */
    var preview by mutableStateOf(Affine())
        private set

    /** The text box rewrapped to the width its side is being dragged to, or the table being stretched. */
    var resized by mutableStateOf<PageObject?>(null)
        private set

    /** The page's centre lines the moved selection is snapped to: up the middle, across the middle. */
    var centred by mutableStateOf(false to false)
        private set

    /** The lasso being drawn, in screen pixels. */
    var lasso by mutableStateOf<List<Offset>>(emptyList())

    /** A page and point, in page points, where a touch-and-hold opened the page menu. */
    var menuAt by mutableStateOf<Pair<String, Offset>?>(null)

    var text by mutableStateOf<TextEdit?>(null)
        private set

    var crop by mutableStateOf<CropEdit?>(null)
        private set

    var note by mutableStateOf<NoteEdit?>(null)
        private set

    var textPick by mutableStateOf<TextPick?>(null)

    /** The table cell a touch and hold landed on, for the table menu. */
    var tableCell by mutableStateOf<TableCell?>(null)

    /** A search match marked on a page: page id and rectangles (x, y, width, height each). */
    var searchMark by mutableStateOf<Pair<String, FloatArray>?>(null)

    /** A highlight or other text mark touched and held, as page id and mark id. */
    var markAt by mutableStateOf<Pair<String, String>?>(null)

    /** Masks shown see-through, by id; this isn't saved. */
    var revealed by mutableStateOf<Set<String>>(emptySet())
        private set

    /** The mask just revealed, as page id and mask id, waiting to hear if the answer was right. */
    var asking by mutableStateOf<Pair<String, String>?>(null)

    /** Reveals a covered mask and asks about it, or covers a revealed one. */
    fun toggleMask(pageId: String, maskId: String) {
        if (maskId in revealed) {
            revealed = revealed - maskId
            asking = null
        } else {
            revealed = revealed + maskId
            asking = pageId to maskId
        }
    }

    fun revealAll(ids: Collection<String>) {
        revealed = revealed + ids
        asking = null
    }

    fun coverAll() {
        revealed = emptySet()
        asking = null
    }

    val active get() = pageId != null && !picked.isEmpty

    private var dragHandle = Handle.NONE
    private var dragStart = Offset.Zero
    private var resizing: TextBox? = null

    /** What a move lines up with the page's middle: the text itself rather than its box. */
    private var seen: Box? = null
    private var stretching: Table? = null

    /** The text box, when that's all that's picked. */
    fun singleText(content: PageContent): TextBox? {
        val p = picked
        if (p.strokes.isNotEmpty() || p.notes.isNotEmpty() || p.masks.isNotEmpty()) return null
        val id = p.objects.singleOrNull() ?: return null
        return content.objects.firstOrNull { it.id == id } as? TextBox
    }

    /** The table, when that's all that's picked. */
    fun singleTable(content: PageContent): Table? {
        val p = picked
        if (p.strokes.isNotEmpty() || p.notes.isNotEmpty() || p.masks.isNotEmpty()) return null
        val id = p.objects.singleOrNull() ?: return null
        return content.objects.firstOrNull { it.id == id } as? Table
    }

    /** Starts typing into one cell of [table]. */
    fun startCell(pageId: String, table: Table, row: Int, column: Int) {
        clear()
        menuAt = null
        text = TextEdit(pageId, table.cellBox(row, column), isNew = false, cell = TableCell(table.id, row, column))
    }

    fun select(pageId: String, picked: Picked, content: PageContent) {
        val box = Geometry.bounds(picked.of(content))
        if (picked.isEmpty || box == null) return clear()
        this.pageId = pageId
        this.picked = picked
        bounds = box
        preview = Affine()
        menuAt = null
    }

    fun startText(pageId: String, box: TextBox, isNew: Boolean) {
        clear()
        menuAt = null
        text = TextEdit(pageId, box, isNew)
    }

    /** Opens [note]; a new one goes on the page straight away so its icon shows while it's written. */
    fun startNote(session: PageSession, pageId: String, note: StickyNote, isNew: Boolean) {
        clear()
        menuAt = null
        val edit = NoteEdit(pageId, note, isNew)
        if (isNew) session.update(pageId, edit.group) { it.copy(notes = it.notes + note) }
        this.note = edit
    }

    fun updateNote(note: StickyNote) {
        this.note = this.note?.let { NoteEdit(it.pageId, note, it.isNew, it.group) }
    }

    /** Saves the open note; a new one left empty is taken off the page again. */
    fun commitNote(session: PageSession) {
        val edit = note ?: return
        note = null
        val saved = edit.note
        session.update(edit.pageId, edit.group) { c ->
            if (edit.isNew && saved.text.isBlank()) c.copy(notes = c.notes.filter { it.id != saved.id })
            else c.copy(notes = c.notes.map { if (it.id == saved.id) saved else it })
        }
    }

    fun deleteNote(session: PageSession) {
        val edit = note ?: return
        note = null
        session.update(edit.pageId, edit.group) { c -> c.copy(notes = c.notes.filter { it.id != edit.note.id }) }
    }

    fun startCrop(pageId: String, picture: Picture, freeform: Boolean) {
        clear()
        crop = CropEdit(pageId, picture, freeform)
    }

    /** Puts the cropped picture on the page, or leaves it as it was when [result] is null, and selects it. */
    fun endCrop(session: PageSession, result: Picture?) {
        val edit = crop ?: return
        crop = null
        if (result != null) session.update(edit.pageId) { c -> c.copy(objects = c.objects.map { if (it.id == result.id) result else it }) }
        select(edit.pageId, Picked(objects = setOf(edit.picture.id)), session.content(edit.pageId))
    }

    fun updateText(box: TextBox) {
        text = text?.let { TextEdit(it.pageId, box, it.isNew, it.cell) }
    }

    /** Saves the text box being typed into, sized to its text, or drops it if it's empty. */
    fun commitText(session: PageSession, resources: PageResources): TextBox? {
        val edit = text ?: return null
        text = null
        val box = edit.box
        edit.cell?.let { cell ->
            session.update(edit.pageId) { c ->
                c.copy(objects = c.objects.map { o ->
                    if (o !is Table || o.id != cell.tableId || cell.row >= o.rows || cell.column >= o.columns) return@map o
                    o.withCell(cell.row, cell.column, box.text.trimEnd()).copy(size = box.size, font = box.font, textColor = box.color).fitted(resources)
                })
            }
            return null
        }
        if (box.text.isBlank()) {
            if (!edit.isNew) session.update(edit.pageId) { c -> c.copy(objects = c.objects.filter { it.id != box.id }) }
            return null
        }
        val saved = box.copy(height = PagePainter.textLayout(box, resources).height.toFloat().coerceAtLeast(box.size))
        session.update(edit.pageId) { c ->
            if (c.objects.any { it.id == box.id }) c.copy(objects = c.objects.map { if (it.id == box.id) saved else it }) else c.copy(objects = c.objects + saved)
        }
        return saved
    }

    fun clear() {
        textPick = null
        markAt = null
        pageId = null
        picked = Picked()
        bounds = null
        preview = Affine()
        resized = null
        resizing = null
        stretching = null
        tableCell = null
        dragHandle = Handle.NONE
    }

    /** Starts dragging [handle] from [at], in page points, on the selection in [content]. */
    fun startDrag(handle: Handle, at: Offset, content: PageContent, resources: PageResources? = null) {
        seen = picked.of(content).objects.map { if (it is TextBox && resources != null) inked(it, resources) else Geometry.bounds(it) }
            .reduceOrNull(Box::union) ?: bounds
        dragHandle = handle
        dragStart = at
        preview = Affine()
        centred = false to false
        resized = null
        resizing = if (handle == Handle.SIDE_LEFT || handle == Handle.SIDE_RIGHT) singleText(content) else null
        stretching = if (handle.name.startsWith("SCALE_")) singleTable(content) else null
    }

    /** Drags to [to]; a move snaps the selection's middle onto the middle of a page [width] by [height] wide. */
    fun drag(to: Offset, resources: PageResources, width: Float = 0f, height: Float = 0f) {
        val box = bounds ?: return
        resizing?.let { from ->
            val r = Math.toRadians(from.rotation.toDouble())
            val along = ((to.x - dragStart.x) * cos(r) + (to.y - dragStart.y) * sin(r)).toFloat()
            val left = dragHandle == Handle.SIDE_LEFT
            val width = (from.width + if (left) -along else along).roundToInt().toFloat()
                .coerceAtLeast(min(from.width, max(from.size * 2, MIN_TEXT_WIDTH)))
            val height = PagePainter.textLayout(from.copy(width = width), resources).height.toFloat().coerceAtLeast(from.size)
            val next = from.resized(width, height, keepRight = left)
            resized = next
            bounds = Geometry.bounds(next)
            return
        }
        stretching?.let { from ->
            val (ax, ay) = anchor(box, dragHandle)
            fun ratio(start: Float, now: Float, size: Float, least: Float) =
                if (kotlin.math.abs(start) < 1f) 1f else (now / start).coerceIn(least / size, MAX_SCALE)
            val sx = ratio(dragStart.x - ax, to.x - ax, from.width, from.columns * MIN_CELL)
            val sy = ratio(dragStart.y - ay, to.y - ay, from.height, from.rows * MIN_CELL)
            val next = from.transformed(Affine(a = sx, d = sy, e = ax - sx * ax, f = ay - sy * ay)).copy(size = from.size)
            resized = next
            bounds = Geometry.bounds(next)
            return
        }
        preview = when (dragHandle) {
            Handle.NONE, Handle.SIDE_LEFT, Handle.SIDE_RIGHT -> Affine()
            Handle.BODY -> {
                var dx = to.x - dragStart.x
                var dy = to.y - dragStart.y
                val middle = seen ?: box
                val upright = width > 0f && abs(middle.centerX + dx - width / 2) < SNAP
                val level = height > 0f && abs(middle.centerY + dy - height / 2) < SNAP
                if (upright) dx = width / 2 - middle.centerX
                if (level) dy = height / 2 - middle.centerY
                centred = upright to level
                Affine.translate(dx, dy)
            }
            Handle.ROTATE -> {
                val before = atan2(dragStart.y - box.centerY, dragStart.x - box.centerX)
                val after = atan2(to.y - box.centerY, to.x - box.centerX)
                Affine.around(box.centerX, box.centerY, 1f, Math.toDegrees((after - before).toDouble()).toFloat())
            }
            else -> {
                val (ax, ay) = anchor(box, dragHandle)
                val start = hypot(dragStart.x - ax, dragStart.y - ay)
                val now = hypot(to.x - ax, to.y - ay)
                val scale = if (start < 1f) 1f else (now / start).coerceIn(MIN_SCALE, MAX_SCALE)
                Affine.around(ax, ay, scale, 0f)
            }
        }
    }

    /**
     * Applies the dragged transform to the page. A move whose middle ends over another page goes
     * onto it: [landing] gives that page's id and the transform into its points, or null to stay.
     */
    fun endDrag(session: PageSession, landing: (pageId: String, middle: Offset) -> Pair<String, Affine>? = { _, _ -> null }) {
        val page = pageId ?: return
        val t = preview
        val moving = dragHandle == Handle.BODY
        val box = resized?.takeIf { it != resizing && it != stretching }
        dragHandle = Handle.NONE
        centred = false to false
        resized = null
        resizing = null
        stretching = null
        if (box != null) {
            session.update(page) { c -> c.copy(objects = c.objects.map { if (it.id == box.id) box else it }) }
            return select(page, picked, session.content(page))
        }
        if (t == Affine()) return
        val target = bounds?.takeIf { moving }?.let { b -> t.map(b.centerX, b.centerY).let { (x, y) -> landing(page, Offset(x, y)) } }
        if (target == null) {
            session.update(page) { picked.transform(it, t) }
            return select(page, picked, session.content(page))
        }
        val (to, into) = target
        val moved = picked.transform(session.content(page), t)
        val group = Any()
        session.update(page, group) { picked.without(moved) }
        session.update(to, group) { it + picked.of(moved).transformed(into) }
        select(to, picked, session.content(to))
    }

    private fun anchor(box: Box, handle: Handle) = when (handle) {
        Handle.SCALE_TOP_LEFT -> box.right to box.bottom
        Handle.SCALE_TOP_RIGHT -> box.left to box.bottom
        Handle.SCALE_BOTTOM_RIGHT -> box.left to box.top
        else -> box.right to box.top
    }

    private companion object {
        const val MIN_SCALE = 0.1f
        const val MAX_SCALE = 10f

        /** Page points from a centre line at which a move snaps onto it. */
        const val SNAP = 6f

        /** Page points a table cell can be squeezed to. */
        const val MIN_CELL = 12f

        /** Page points a text box can be narrowed to, unless its text is bigger. */
        const val MIN_TEXT_WIDTH = 24f
    }
}

/** The table with every row at least as tall as its text needs. */
fun Table.fitted(resources: PageResources): Table = (0 until rows).fold(this) { t, row ->
    val need = (0 until t.columns).maxOf { col ->
        val b = t.cellBox(row, col)
        if (b.text.isEmpty()) 0f else PagePainter.textLayout(b, resources).height.toFloat()
    } + 2 * Table.PAD
    t.withRowHeight(row, maxOf(t.heights[row], need))
}

/** The part of an upright text box its lines cover; a turned one keeps its whole box. */
private fun inked(box: TextBox, resources: PageResources): Box {
    if (box.rotation != 0f || box.text.isBlank()) return Geometry.bounds(box)
    val layout = PagePainter.textLayout(box, resources)
    val left = (0 until layout.lineCount).minOf { layout.getLineLeft(it) }
    val right = (0 until layout.lineCount).maxOf { layout.getLineRight(it) }
    return Box(box.x + left, box.y, box.x + right, box.y + box.height)
}
