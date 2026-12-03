package net.mildhope.nxtes.edit

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import net.mildhope.nxtes.R
import net.mildhope.nxtes.ink.ToolState
import net.mildhope.nxtes.ui.ColorChooser

/** Picks the rows, columns, color and header of a new table. */
@Composable
fun TableDialog(onInsert: (rows: Int, columns: Int, color: Int, header: Boolean) -> Unit, onDismiss: () -> Unit) {
    var rows by rememberSaveable { mutableIntStateOf(4) }
    var columns by rememberSaveable { mutableIntStateOf(3) }
    var color by rememberSaveable { mutableIntStateOf(0xFF3B2E25.toInt()) }
    var header by rememberSaveable { mutableStateOf(true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.table)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Stepper(stringResource(R.string.table_rows), rows, 1..20) { rows = it }
                Stepper(stringResource(R.string.table_columns), columns, 1..8) { columns = it }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.table_header), modifier = Modifier.weight(1f))
                    Switch(checked = header, onCheckedChange = { header = it })
                }
                ColorChooser(color, ToolState.PALETTE, { color = it })
                TablePreview(rows, columns, Color(color), header, Modifier.fillMaxWidth().height(120.dp))
            }
        },
        confirmButton = { TextButton(onClick = { onInsert(rows, columns, color, header) }) { Text(stringResource(R.string.table_insert)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}

@Composable
private fun Stepper(label: String, value: Int, range: IntRange, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(label, modifier = Modifier.weight(1f))
        OutlinedButton(onClick = { onChange((value - 1).coerceIn(range)) }, enabled = value > range.first) { Text("−") }
        Text(value.toString(), style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(44.dp).padding(horizontal = 8.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        OutlinedButton(onClick = { onChange((value + 1).coerceIn(range)) }, enabled = value < range.last) { Text("+") }
    }
}

@Composable
private fun TablePreview(rows: Int, columns: Int, color: Color, header: Boolean, modifier: Modifier) {
    Canvas(modifier) {
        val cellH = minOf(size.height / rows, 24.dp.toPx())
        val w = minOf(size.width, columns * 70.dp.toPx())
        val h = cellH * rows
        val left = (size.width - w) / 2
        val top = (size.height - h) / 2
        val stroke = 1.5.dp.toPx()
        if (header) drawRect(color.copy(alpha = 0.2f), Offset(left, top), Size(w, cellH))
        for (r in 1 until rows) drawLine(color, Offset(left, top + r * cellH), Offset(left + w, top + r * cellH), stroke)
        for (c in 1 until columns) drawLine(color, Offset(left + c * w / columns, top), Offset(left + c * w / columns, top + h), stroke)
        drawRect(color, Offset(left, top), Size(w, h), style = Stroke(stroke))
    }
}
