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
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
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
import androidx.compose.foundation.clickable
import androidx.compose.ui.platform.LocalContext
import android.text.format.Formatter
import net.mildhope.nxtes.R
import net.mildhope.nxtes.sync.AiChatInfo
import java.text.DateFormat
import java.util.Date

/** The assistant's chat, as a panel down the right of the document. */
@Composable
fun ChatPanel(assistant: Assistant, modifier: Modifier = Modifier) {
    var draft by rememberSaveable { mutableStateOf("") }
    var showChats by rememberSaveable { mutableStateOf(false) }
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
                IconButton(onClick = {
                    showChats = !showChats
                    if (showChats) assistant.loadChats()
                }) {
                    Icon(Icons.AutoMirrored.Filled.List, stringResource(R.string.ai_chats), tint = if (showChats) MaterialTheme.colorScheme.primary else LocalContentColor.current)
                }
                IconButton(onClick = {
                    assistant.clear()
                    showChats = false
                }, enabled = assistant.items.isNotEmpty() || showChats) { Icon(Icons.Default.Add, stringResource(R.string.ai_new_chat)) }
                IconButton(onClick = { assistant.open = false }) { Icon(Icons.Default.Close, stringResource(R.string.close)) }
            }
            HorizontalDivider()
            if (showChats) {
                ChatList(assistant, Modifier.weight(1f).fillMaxWidth()) {
                    assistant.openChat(it)
                    showChats = false
                }
            } else Box(Modifier.weight(1f).fillMaxWidth()) {
                if (assistant.items.isEmpty()) {
                    Text(
                        stringResource(
                            when {
                                assistant.ownKey && !assistant.keys.has(assistant.provider) -> R.string.ai_needs_key
                                assistant.ownKey || assistant.signedIn -> R.string.ai_empty
                                else -> R.string.ai_signed_out
                            },
                        ),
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
private fun ChatList(assistant: Assistant, modifier: Modifier, onOpen: (String) -> Unit) {
    if (assistant.chats.isEmpty()) {
        Box(modifier) {
            Text(
                stringResource(R.string.ai_no_chats),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.Center).padding(32.dp),
            )
        }
        return
    }
    LazyColumn(modifier, contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 4.dp)) {
        item {
            Text(
                stringResource(if (assistant.signedIn) R.string.ai_chats_kept else R.string.ai_chats_kept_device),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        items(assistant.chats, key = AiChatInfo::id) { chat -> ChatRow(chat, chat.id == assistant.chatId, { onOpen(chat.id) }) { assistant.deleteChat(chat.id) } }
    }
}

@Composable
private fun ChatRow(chat: AiChatInfo, current: Boolean, onOpen: () -> Unit, onDelete: () -> Unit) {
    val context = LocalContext.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .background(if (current) MaterialTheme.colorScheme.secondaryContainer else androidx.compose.ui.graphics.Color.Transparent)
            .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(chat.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            Text(
                DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(chat.updatedAt)) + " · " + Formatter.formatShortFileSize(context, chat.size),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = onDelete) { Icon(Icons.Default.Close, stringResource(R.string.ai_delete_chat)) }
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
