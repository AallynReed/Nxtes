package net.mildhope.nxtes.ai

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import net.mildhope.nxtes.R

/** The assistant's chat, as a panel down the right of the document. */
@Composable
fun ChatPanel(assistant: Assistant, modifier: Modifier = Modifier) {
    var draft by rememberSaveable { mutableStateOf("") }
    val list = rememberLazyListState()
    val last = assistant.items.lastOrNull()
    LaunchedEffect(assistant.items.size, last?.text?.length, assistant.confirm) {
        val count = assistant.items.size + (if (assistant.confirm != null) 1 else 0)
        if (count > 0) list.scrollToItem(count - 1, Int.MAX_VALUE / 2)
    }
    fun send() {
        if (draft.isBlank() || assistant.busy) return
        assistant.send(draft)
        draft = ""
    }
    Surface(
        modifier = modifier.width(380.dp).fillMaxHeight(),
        tonalElevation = 2.dp,
        shadowElevation = 8.dp,
    ) {
        Column(Modifier.imePadding()) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)) {
                Icon(painterResource(R.drawable.ic_assistant), null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                Text(stringResource(R.string.ai_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 8.dp).weight(1f))
                IconButton(onClick = assistant::clear, enabled = assistant.items.isNotEmpty()) { Icon(Icons.Default.Add, stringResource(R.string.ai_new_chat)) }
                IconButton(onClick = { assistant.open = false }) { Icon(Icons.Default.Close, stringResource(R.string.close)) }
            }
            HorizontalDivider()
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (assistant.items.isEmpty()) {
                    Text(
                        stringResource(if (assistant.signedIn) R.string.ai_empty else R.string.ai_signed_out),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.Center).padding(32.dp),
                    )
                }
                LazyColumn(state = list, contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(assistant.items) { item -> Bubble(item) }
                    assistant.confirm?.let { c ->
                        item {
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(12.dp))
                                    .padding(12.dp),
                            ) {
                                Text(c.question, style = MaterialTheme.typography.bodyMedium)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                                    Button(onClick = { c.answer.complete(true) }) { Text(stringResource(R.string.ai_yes)) }
                                    OutlinedButton(onClick = { c.answer.complete(false) }) { Text(stringResource(R.string.ai_no)) }
                                }
                            }
                        }
                    }
                    if (assistant.busy && assistant.confirm == null && (last?.kind != ChatKind.REPLY || last.text.isEmpty())) {
                        item { CircularProgressIndicator(Modifier.padding(4.dp).size(20.dp), strokeWidth = 2.dp) }
                    }
                }
            }
            HorizontalDivider()
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(8.dp)) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    placeholder = { Text(stringResource(R.string.ai_hint)) },
                    maxLines = 5,
                    shape = RoundedCornerShape(16.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { send() }),
                    modifier = Modifier.weight(1f),
                )
                if (assistant.busy) {
                    IconButton(onClick = assistant::stop) {
                        Box(Modifier.size(14.dp).background(MaterialTheme.colorScheme.onSurface, RoundedCornerShape(2.dp)))
                    }
                } else {
                    IconButton(onClick = ::send, enabled = draft.isNotBlank()) {
                        Icon(Icons.AutoMirrored.Filled.Send, stringResource(R.string.ai_send), tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
}

@Composable
private fun Bubble(item: ChatItem) {
    val colors = MaterialTheme.colorScheme
    when (item.kind) {
        ChatKind.USER -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
            Text(
                item.text,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onPrimaryContainer,
                modifier = Modifier
                    .widthIn(max = 300.dp)
                    .background(colors.primaryContainer, RoundedCornerShape(16.dp, 16.dp, 4.dp, 16.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
        ChatKind.REPLY -> SelectionContainer { Text(chatMarkdown(item.text), style = MaterialTheme.typography.bodyMedium) }
        ChatKind.ACTION -> Row(verticalAlignment = Alignment.CenterVertically) {
            Text("✓", color = colors.primary, style = MaterialTheme.typography.labelLarge)
            Text(item.text, style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant, modifier = Modifier.padding(start = 6.dp))
        }
        ChatKind.PROBLEM -> Text(item.text, style = MaterialTheme.typography.bodyMedium, color = colors.error)
    }
}
