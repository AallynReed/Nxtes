package net.mildhope.nxtes.viewer

import android.graphics.Canvas
import android.graphics.Paint
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import net.mildhope.nxtes.R
import net.mildhope.nxtes.data.Page
import net.mildhope.nxtes.data.PageCodec
import net.mildhope.nxtes.data.PageContent
import net.mildhope.nxtes.edit.SelectionState
import net.mildhope.nxtes.ink.PageSession
import net.mildhope.nxtes.ink.ToolState
import net.mildhope.nxtes.page.PageResources
import net.mildhope.nxtes.nxtes
import java.io.File
import kotlin.math.roundToInt

/** A squared whiteboard floating over the document for working things out, kept per document. */
@Composable
fun ScratchPad(documentId: String, tools: ToolState, resources: PageResources, onClose: () -> Unit) {
    val context = LocalContext.current
    val app = context.nxtes
    val file = remember(documentId) { File(context.filesDir, "scratch/$documentId.pb") }
    val ink = remember(documentId) {
        PageSession(
            load = { runCatching { if (file.exists()) PageCodec.decode(file.readBytes()) else PageContent() }.getOrElse { PageContent() } },
            save = { pages ->
                pages[PAGE_ID]?.let { content ->
                    file.parentFile?.mkdirs()
                    if (content.isEmpty) file.delete() else file.writeBytes(PageCodec.encode(content))
                }
            },
            scope = app.scope,
        )
    }
    DisposableEffect(ink) { onDispose { app.scope.launch { ink.flush() } } }
    val viewport = remember(documentId) { ViewportState() }
    val selection = remember(documentId) { SelectionState() }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val areaW = with(density) { maxWidth.toPx() }
        val areaH = with(density) { maxHeight.toPx() }
        var w by rememberSaveable { mutableStateOf(-1f) }
        var h by rememberSaveable { mutableStateOf(-1f) }
        var x by rememberSaveable { mutableStateOf(-1f) }
        var y by rememberSaveable { mutableStateOf(-1f) }
        val minSize = with(density) { MIN_SIZE.toPx() }
        if (w < 0) {
            w = (areaW * 0.48f).coerceAtLeast(minSize)
            h = (areaH * 0.45f).coerceAtLeast(minSize)
            x = areaW - w - with(density) { 16.dp.toPx() }
            y = areaH - h - with(density) { 16.dp.toPx() }
        }
        w = w.coerceIn(minSize, areaW)
        h = h.coerceIn(minSize, areaH)
        x = x.coerceIn(0f, (areaW - w).coerceAtLeast(0f))
        y = y.coerceIn(0f, (areaH - h).coerceAtLeast(0f))
        var full by rememberSaveable { mutableStateOf(false) }
        val shownW = if (full) areaW else w
        val shownH = if (full) areaH else h
        val pageWidth = (with(density) { shownW.toDp().value } * POINTS_PER_DP / WIDTH_STEP).roundToInt().coerceAtLeast(1) * WIDTH_STEP
        val pages = remember(pageWidth) { listOf(Page(PAGE_ID, pageWidth, PAGE_HEIGHT)) }
        val renderer = remember(pageWidth) { PageRenderer { _, bitmap, left, top, width, height -> drawSquares(bitmap, left, top, width, height, pageWidth) } }
        val shape = RoundedCornerShape(if (full) 0.dp else 16.dp)
        Column(
            Modifier
                .offset { if (full) IntOffset.Zero else IntOffset(x.roundToInt(), y.roundToInt()) }
                .size(with(density) { shownW.toDp() }, with(density) { shownH.toDp() })
                .shadow(12.dp, shape)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surface)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .pointerInput(full) {
                        if (full) return@pointerInput
                        detectDragGestures { change, drag ->
                            change.consume()
                            x += drag.x
                            y += drag.y
                        }
                    }
                    .padding(start = 16.dp),
            ) {
                Text(stringResource(R.string.scratch_pad), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                IconButton(onClick = { ink.undo() }, enabled = ink.canUndo) { Icon(painterResource(R.drawable.ic_undo), stringResource(R.string.undo)) }
                IconButton(onClick = { ink.update(PAGE_ID) { PageContent() } }) { Icon(Icons.Default.Delete, stringResource(R.string.scratch_clear)) }
                IconButton(onClick = { full = !full }) {
                    Icon(painterResource(R.drawable.ic_fullscreen), stringResource(R.string.scratch_maximize), tint = if (full) MaterialTheme.colorScheme.primary else LocalContentColor.current)
                }
                IconButton(onClick = onClose) { Icon(Icons.Default.Close, stringResource(R.string.close)) }
            }
            Box(Modifier.fillMaxWidth().weight(1f)) {
                PageCanvas(
                    pages = pages,
                    renderer = renderer,
                    ink = ink,
                    resources = resources,
                    tools = tools,
                    state = viewport,
                    selection = selection,
                    flow = PageFlow(),
                    onPageCounter = {},
                    modifier = Modifier.fillMaxSize(),
                )
                if (!full) Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .size(44.dp)
                        .pointerInput(Unit) {
                            detectDragGestures { change, drag ->
                                change.consume()
                                w += drag.x
                                h += drag.y
                            }
                        },
                ) {
                    Icon(painterResource(R.drawable.ic_resize), null, tint = MaterialTheme.colorScheme.outline, modifier = Modifier.align(Alignment.Center).size(26.dp))
                }
            }
        }
    }
}

private val squares = Paint().apply { color = 0xFFE3EAF2.toInt(); strokeWidth = 1f }

private fun drawSquares(bitmap: android.graphics.Bitmap, left: Int, top: Int, width: Int, height: Int, pageWidth: Float) {
    try {
        val canvas = Canvas(bitmap)
        canvas.drawColor(android.graphics.Color.WHITE)
        val step = width / pageWidth * SQUARE
        var gx = left + step
        while (gx < left + width) {
            canvas.drawLine(gx, 0f, gx, bitmap.height.toFloat(), squares)
            gx += step
        }
        var gy = top + step
        while (gy < top + height) {
            canvas.drawLine(0f, gy, bitmap.width.toFloat(), gy, squares)
            gy += step
        }
    } catch (e: Exception) {
        Log.w("ScratchPad", "Squares failed", e)
    }
}

private const val PAGE_ID = "scratch"
private const val PAGE_HEIGHT = 3000f
private const val POINTS_PER_DP = 0.75f
private const val WIDTH_STEP = 40f
private const val SQUARE = 20f
private val MIN_SIZE = 220.dp
