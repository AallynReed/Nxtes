package net.mildhope.nxtes.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import net.mildhope.nxtes.R
import net.mildhope.nxtes.nxtes

/** Lets the assistant talk to an AI provider directly with the user's own key, without the Nxtes server. */
@Composable
fun OwnKeySetting() {
    val assistant = LocalContext.current.nxtes.assistant
    val uri = LocalUriHandler.current
    var provider by remember { mutableStateOf(assistant.provider) }
    var model by remember(provider) { mutableStateOf(assistant.model(provider)) }
    var hasKey by remember(provider) { mutableStateOf(assistant.keys.has(provider)) }
    var draft by remember(provider) { mutableStateOf("") }
    var models by remember(provider) { mutableStateOf<List<String>>(emptyList()) }
    var status by remember(provider) { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf(false) }
    val failed = stringResource(R.string.ai_models_failed)

    fun apply(own: Boolean = assistant.ownKey) = assistant.updateConnection(own, provider, model)

    LaunchedEffect(provider, hasKey) {
        if (!hasKey) return@LaunchedEffect
        val key = assistant.keys.get(provider) ?: return@LaunchedEffect
        models = runCatching { modelsFor(provider, key) }.getOrElse {
            status = failed + " " + (it.message ?: "")
            emptyList()
        }
        if (models.isNotEmpty()) status = null
    }

    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 16.dp)) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.ai_own_key), style = MaterialTheme.typography.labelLarge)
            Text(
                stringResource(R.string.ai_own_key_text),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = assistant.ownKey, onCheckedChange = { apply(it) })
    }
    if (!assistant.ownKey) {
        if (!assistant.allowed) return
        Text(stringResource(R.string.ai_model), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 12.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ServerModel.entries.forEach { m ->
                FilterChip(selected = m == assistant.serverModel, onClick = { assistant.updateServerModel(m) }, label = { Text(m.label) })
            }
        }
        return
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AiProvider.entries.forEach { p ->
                FilterChip(selected = p == provider, onClick = {
                    provider = p
                    assistant.updateConnection(true, p, assistant.model(p))
                }, label = { Text(p.label) })
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                label = { Text(stringResource(R.string.ai_key, provider.label)) },
                placeholder = { if (hasKey) Text(stringResource(R.string.ai_key_saved)) },
                modifier = Modifier.weight(1f),
            )
            TextButton(enabled = draft.isNotBlank(), onClick = {
                assistant.keys.set(provider, draft)
                draft = ""
                hasKey = true
                apply()
            }) { Text(stringResource(R.string.ai_key_save)) }
            if (hasKey) TextButton(onClick = {
                assistant.keys.set(provider, null)
                hasKey = false
                models = emptyList()
                apply()
            }) { Text(stringResource(R.string.ai_key_remove)) }
        }
        TextButton(onClick = { runCatching { uri.openUri(provider.keysUrl) } }) { Text(stringResource(R.string.ai_key_get, provider.label)) }
        Box {
            OutlinedTextField(
                value = model,
                onValueChange = {
                    model = it
                    apply()
                },
                singleLine = true,
                label = { Text(stringResource(R.string.ai_model)) },
                trailingIcon = {
                    if (models.isNotEmpty()) IconButton(onClick = { menu = true }) { Icon(Icons.Default.ArrowDropDown, stringResource(R.string.ai_model)) }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                models.forEach { m ->
                    DropdownMenuItem(text = { Text(m) }, onClick = {
                        model = m
                        menu = false
                        apply()
                    })
                }
            }
        }
        status?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        Text(
            stringResource(R.string.ai_own_key_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
