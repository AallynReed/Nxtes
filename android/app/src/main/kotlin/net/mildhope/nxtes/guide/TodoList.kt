package net.mildhope.nxtes.guide

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import net.mildhope.nxtes.R
import net.mildhope.nxtes.nxtes
import java.util.UUID

@Serializable
data class Todo(val id: String, val text: String, val done: Boolean = false)

/** The to-do list, shared by the card and the assistant. Call from the main thread. */
class TodoStore(context: Context) {
    private val prefs = context.getSharedPreferences("todo", Context.MODE_PRIVATE)

    var items by mutableStateOf(runCatching { Json.decodeFromString<List<Todo>>(prefs.getString(KEY, null) ?: "[]") }.getOrDefault(emptyList()))
        private set

    fun set(next: List<Todo>) {
        items = next
        prefs.edit().putString(KEY, Json.encodeToString(next)).apply()
    }

    fun add(text: String): Todo = Todo(UUID.randomUUID().toString(), text).also { set(items + it) }

    fun setDone(id: String, done: Boolean) = set(items.map { if (it.id == id) it.copy(done = done) else it })

    private companion object {
        const val KEY = "items"
    }
}

/** What there is to do, under the study guide: tick to finish, × to remove. */
@Composable
fun TodoCard() {
    val store = LocalContext.current.nxtes.todos
    val items = store.items
    var draft by remember { mutableStateOf("") }
    fun set(next: List<Todo>) = store.set(next)
    fun add() {
        val text = draft.trim()
        if (text.isEmpty()) return
        store.add(text)
        draft = ""
    }
    val accent = MaterialTheme.colorScheme.primary
    val surface = MaterialTheme.colorScheme.surface
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 12.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(lerp(surface, accent, 0.06f))
            .padding(horizontal = 24.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.todo_title), fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic, fontSize = 24.sp, color = lerp(accent, Color.Black, 0.35f), modifier = Modifier.weight(1f))
            if (items.any { it.done }) TextButton(onClick = { set(items.filter { !it.done }) }) { Text(stringResource(R.string.todo_clear_done)) }
        }
        items.forEach { todo ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { set(items.map { if (it.id == todo.id) it.copy(done = !it.done) else it }) }) {
                Checkbox(checked = todo.done, onCheckedChange = { done -> set(items.map { if (it.id == todo.id) it.copy(done = done) else it }) })
                Text(
                    todo.text,
                    style = MaterialTheme.typography.bodyLarge,
                    textDecoration = if (todo.done) TextDecoration.LineThrough else null,
                    color = if (todo.done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { set(items.filter { it.id != todo.id }) }) {
                    Icon(Icons.Default.Close, stringResource(R.string.delete), tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                placeholder = { Text(stringResource(R.string.todo_add)) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { add() }),
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = ::add, enabled = draft.isNotBlank()) { Icon(Icons.Default.Add, stringResource(R.string.todo_add), tint = accent) }
        }
    }
}
