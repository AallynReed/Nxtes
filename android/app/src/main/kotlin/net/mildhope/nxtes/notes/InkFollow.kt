package net.mildhope.nxtes.notes

import net.mildhope.nxtes.data.InkStroke
import kotlin.math.abs

/**
 * Where each character of a text box sits, relative to the box: its left and right edges and its
 * line, and each line's top and baseline. [blank] marks whitespace.
 */
class Glyphs(
    val left: FloatArray,
    val right: FloatArray,
    val line: IntArray,
    val blank: BooleanArray,
    val tops: FloatArray,
    val baselines: FloatArray,
)

/**
 * The point [x],[y] (relative to the box) moved from where it sits over [old]'s text to the same
 * place over [new]'s, with the line it lands on; null when the line it's on has no visible text.
 */
fun followPoint(x: Float, y: Float, old: Glyphs, new: Glyphs): Triple<Float, Float, Int>? {
    val line = lineAt(y, old)
    val seen = visible(old, line)
    if (seen.isEmpty()) return null
    val inside = seen.firstOrNull { x >= old.left[it] && x <= old.right[it] }
    val before = seen.lastOrNull { old.right[it] < x }
    val after = seen.firstOrNull { old.left[it] > x }
    val (nx, to) = when {
        inside != null -> {
            val f = (x - old.left[inside]) / (old.right[inside] - old.left[inside])
            new.left[inside] + f * (new.right[inside] - new.left[inside]) to new.line[inside]
        }
        before != null && after != null && new.line[before] == new.line[after] -> {
            val f = (x - old.right[before]) / (old.left[after] - old.right[before])
            new.right[before] + f * (new.left[after] - new.right[before]) to new.line[before]
        }
        before != null && (after == null || x - old.right[before] <= old.left[after] - x) -> new.right[before] + (x - old.right[before]) to new.line[before]
        else -> new.left[after!!] - (old.left[after] - x) to new.line[after]
    }
    return Triple(nx, new.baselines[to] + (y - old.baselines[line]), to)
}

/** Whether the point lies over the written part of one of the lines. */
fun overText(x: Float, y: Float, glyphs: Glyphs): Boolean {
    val line = glyphs.tops.indices.lastOrNull { glyphs.tops[it] <= y } ?: return false
    val last = line == glyphs.tops.lastIndex
    if (last && y > glyphs.baselines[line] + (glyphs.baselines[line] - glyphs.tops[line]) / 2) return false
    val seen = visible(glyphs, line)
    return seen.isNotEmpty() && x >= glyphs.left[seen.first()] && x <= glyphs.right[seen.last()]
}

private fun lineAt(y: Float, glyphs: Glyphs) = glyphs.tops.indices.lastOrNull { glyphs.tops[it] <= y } ?: 0

private fun visible(glyphs: Glyphs, line: Int) =
    glyphs.left.indices.filter { glyphs.line[it] == line && !glyphs.blank[it] && glyphs.right[it] > glyphs.left[it] }

/**
 * The stroke (in page points, over a box whose corner moved from [oldX],[oldY] to [newX],[newY])
 * moved so it stays on the same characters, split where those characters now sit on different lines.
 */
fun followStroke(stroke: InkStroke, old: Glyphs, new: Glyphs, oldX: Float, oldY: Float, newX: Float, newY: Float, newId: () -> String): List<InkStroke> {
    val moved = (0 until stroke.pointCount).map { followPoint(stroke.x[it] - oldX, stroke.y[it] - oldY, old, new) }
    if (moved.all { it == null }) return listOf(stroke)
    val lines = IntArray(stroke.pointCount)
    var last = moved.first { it != null }!!.third
    for (i in lines.indices) { moved[i]?.let { last = it.third }; lines[i] = last }
    val runs = mutableListOf<IntRange>()
    var start = 0
    for (i in 1..lines.size) if (i == lines.size || lines[i] != lines[start]) { runs += start until i; start = i }
    return runs.mapIndexed { n, run ->
        val idx = run.toList()
        fun pick(a: FloatArray?) = a?.let { arr -> FloatArray(idx.size) { arr[idx[it]] } }
        val t0 = stroke.t[idx.first()]
        InkStroke(
            id = if (n == 0) stroke.id else newId(), pen = stroke.pen, color = stroke.color, size = stroke.size, tool = stroke.tool,
            noiseSeed = stroke.noiseSeed, created = stroke.created,
            x = FloatArray(idx.size) { k -> idx[k].let { i -> (moved[i]?.first ?: (stroke.x[i] - oldX)) + newX } },
            y = FloatArray(idx.size) { k -> idx[k].let { i -> (moved[i]?.second ?: (stroke.y[i] - oldY)) + newY } },
            t = IntArray(idx.size) { stroke.t[idx[it]] - t0 },
            pressure = pick(stroke.pressure), tilt = pick(stroke.tilt), orientation = pick(stroke.orientation),
        )
    }
}

/** How many of the stroke's points lie over the text of a box whose corner is at [x],[y]. */
fun pointsOver(stroke: InkStroke, glyphs: Glyphs, x: Float, y: Float) = (0 until stroke.pointCount).count { overText(stroke.x[it] - x, stroke.y[it] - y, glyphs) }

/** Height of the stroke's points from top to bottom. */
fun strokeHeight(stroke: InkStroke) = if (stroke.pointCount == 0) 0f else abs(stroke.y.max() - stroke.y.min())
