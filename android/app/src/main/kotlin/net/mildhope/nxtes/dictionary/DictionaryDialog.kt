package net.mildhope.nxtes.dictionary

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.mildhope.nxtes.R

private val loading = Mutex()
private var loaded: Dictionary? = null

/** The Portuguese dictionary, read from the app's assets the first time it's needed. */
suspend fun portugueseDictionary(context: Context): Dictionary = loading.withLock {
    loaded ?: withContext(Dispatchers.IO) {
        Dictionary(context.assets.open("dictionary/pt.dct").use { it.readBytes() })
    }.also { loaded = it }
}

/** What the dictionary says about [word]. */
@Composable
fun DictionaryDialog(word: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val entries by produceState<List<Entry>?>(null, word) {
        val dictionary = portugueseDictionary(context)
        value = withContext(Dispatchers.Default) { dictionary.lookUp(word) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
        title = { Text(word.trim()) },
        text = {
            val found = entries
            when {
                found == null -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                found.isEmpty() -> Text(stringResource(R.string.dictionary_not_found))
                else -> Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    found.forEach { entry ->
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (found.size > 1) Text(entry.word, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            entry.senses.forEach { sense ->
                                Text(sense.kind, style = MaterialTheme.typography.labelLarge, fontStyle = FontStyle.Italic, color = MaterialTheme.colorScheme.primary)
                                sense.definitions.forEachIndexed { i, definition ->
                                    Text("${i + 1}. $definition", style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    }
                    Text(stringResource(R.string.dictionary_source), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
    )
}
