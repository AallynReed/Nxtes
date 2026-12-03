package net.mildhope.nxtes.edit

import net.mildhope.nxtes.data.PageContent
import net.mildhope.nxtes.data.PageObject
import net.mildhope.nxtes.data.Shape
import net.mildhope.nxtes.data.ShapeKind
import net.mildhope.nxtes.data.Table
import net.mildhope.nxtes.data.TextBox
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Turns tables made of loose shapes and text boxes, as older versions drew them, into [Table]s. */
object TableJoiner {
    private const val SLOP = 0.6f

    fun join(content: PageContent): PageContent {
        if (content.objects.none { it is Shape && it.kind == ShapeKind.LINE }) return content
        var objects = content.objects
        val borders = objects.filterIsInstance<Shape>().filter { it.kind == ShapeKind.RECTANGLE && it.fill == 0 && box(it) != null }
        for (border in borders) {
            if (objects.none { it === border }) continue
            val table = joinAt(border, objects) ?: continue
            val (made, used) = table
            val at = objects.indexOfFirst { it in used }
            objects = objects.filterNot { it in used }.toMutableList().apply { add(at.coerceAtMost(size), made) }
        }
        return if (objects === content.objects) content else content.copy(objects = objects)
    }

    private fun near(a: Float, b: Float) = abs(a - b) <= SLOP

    /** Left, top, right, bottom of an upright rectangle. */
    private fun box(s: Shape): FloatArray? {
        if (s.xs.size != 4) return null
        val l = s.xs.min(); val r = s.xs.max(); val t = s.ys.min(); val b = s.ys.max()
        val upright = s.xs.all { near(it, l) || near(it, r) } && s.ys.all { near(it, t) || near(it, b) }
        return if (upright && r - l > 1f && b - t > 1f) floatArrayOf(l, t, r, b) else null
    }

    private fun joinAt(border: Shape, objects: List<PageObject>): Pair<Table, Set<PageObject>>? {
        val (l, t, r, b) = box(border)!!.let { listOf(it[0], it[1], it[2], it[3]) }
        fun same(s: Shape) = s !== border && s.color == border.color && near(s.width, border.width)
        val lines = objects.filterIsInstance<Shape>().filter { it.kind == ShapeKind.LINE && it.xs.size == 2 && same(it) }
        val across = lines.filter {
            near(it.ys[0], it.ys[1]) && near(min(it.xs[0], it.xs[1]), l) && near(max(it.xs[0], it.xs[1]), r) && it.ys[0] > t + SLOP && it.ys[0] < b - SLOP
        }
        val down = lines.filter {
            near(it.xs[0], it.xs[1]) && near(min(it.ys[0], it.ys[1]), t) && near(max(it.ys[0], it.ys[1]), b) && it.xs[0] > l + SLOP && it.xs[0] < r - SLOP
        }
        if (across.isEmpty() && down.isEmpty()) return null
        val ys = (listOf(t) + across.map { it.ys[0] }.sorted() + b).distinctBy { Math.round(it * 4) }
        val xs = (listOf(l) + down.map { it.xs[0] }.sorted() + r).distinctBy { Math.round(it * 4) }
        val header = objects.filterIsInstance<Shape>().firstOrNull { s ->
            s.kind == ShapeKind.RECTANGLE && s.fill != 0 && same(s) && box(s)?.let { near(it[0], l) && near(it[1], t) && near(it[2], r) && near(it[3], ys[1]) } == true
        }
        val texts = objects.filterIsInstance<TextBox>().filter { it.rotation == 0f && it.centerX in l..r && it.centerY in t..b }
        val columns = xs.size - 1
        val grid = Array(ys.size - 1) { Array(columns) { mutableListOf<TextBox>() } }
        texts.forEach { box ->
            val row = (0 until ys.size - 1).first { box.centerY <= ys[it + 1] || it == ys.size - 2 }
            val col = (0 until columns).first { box.centerX <= xs[it + 1] || it == columns - 1 }
            grid[row][col] += box
        }
        val first = texts.firstOrNull { !it.bold } ?: texts.firstOrNull()
        val table = Table(
            id = border.id,
            x = l,
            y = t,
            widths = xs.zipWithNext { a, c -> c - a },
            heights = ys.zipWithNext { a, c -> c - a },
            cells = grid.flatMap { row -> row.map { boxes -> boxes.sortedBy { it.y }.joinToString("\n") { it.text } } },
            color = border.color,
            fill = header?.fill ?: 0,
            size = first?.size ?: Table.DEFAULT_SIZE,
            font = first?.font ?: "sans-serif",
            textColor = first?.color ?: Table.TEXT_COLOR,
            line = border.width,
        )
        return table to (setOf<PageObject>(border) + across + down + listOfNotNull(header) + texts)
    }
}
