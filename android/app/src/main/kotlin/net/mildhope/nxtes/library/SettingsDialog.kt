package net.mildhope.nxtes.library

import android.net.Uri
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import net.mildhope.nxtes.ui.ThemeMode
import net.mildhope.nxtes.ui.AppTheme
import net.mildhope.nxtes.nxtes
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.draw.clip
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import net.mildhope.nxtes.ui.AppLanguage
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.Alignment
import androidx.compose.material3.RadioButton
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import net.mildhope.nxtes.R
import net.mildhope.nxtes.sync.DEFAULT_SERVER
import net.mildhope.nxtes.sync.SyncSettings
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The app's language: the system's, or one of the languages it's translated into. */
@Composable
private fun LanguageSetting() {
    val context = LocalContext.current
    val current = remember { AppLanguage.current(context) }
    Text(stringResource(R.string.language), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
    val options = listOf(null to stringResource(R.string.language_system)) +
        AppLanguage.tags.zip(listOf(stringResource(R.string.language_english), stringResource(R.string.language_portuguese)))
    options.forEach { (tag, label) ->
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().selectable(selected = tag == current, role = Role.RadioButton) {
                if (tag != current) AppLanguage.set(context, tag)
            },
        ) {
            RadioButton(selected = tag == current, onClick = null, modifier = Modifier.padding(8.dp))
            Text(label, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** Light, dark or the system's, and the accent color. */
@Composable
private fun ThemeSetting() {
    val theme = LocalContext.current.nxtes.theme
    Text(stringResource(R.string.appearance), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 4.dp)) {
        ThemeMode.entries.forEach { mode ->
            FilterChip(selected = theme.mode == mode, onClick = { theme.updateMode(mode) }, label = { Text(stringResource(mode.label)) })
        }
    }
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(vertical = 6.dp)) {
        AppTheme.entries.forEach { option ->
            val tones = if (dark) option.dark else option.light
            val selected = theme.theme == option
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .selectable(selected = selected, role = Role.RadioButton) { theme.updateTheme(option) }
                    .padding(4.dp),
            ) {
                Box(
                    contentAlignment = Alignment.BottomEnd,
                    modifier = Modifier
                        .size(64.dp, 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(tones.page))
                        .border(if (selected) 3.dp else 1.dp, if (selected) Color(tones.accent) else MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp)),
                ) {
                    Box(Modifier.padding(start = 8.dp, top = 8.dp).fillMaxSize().clip(RoundedCornerShape(topStart = 6.dp)).background(Color(tones.surface)))
                    Box(Modifier.padding(6.dp).size(14.dp).clip(CircleShape).background(Color(tones.accent)))
                }
                Text(stringResource(option.label), style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

@Composable
private fun AssistantSetting() {
    val assistant = LocalContext.current.nxtes.assistant
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.ai_show_always), style = MaterialTheme.typography.labelLarge)
            Text(
                stringResource(R.string.ai_show_always_text),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        androidx.compose.material3.Switch(checked = assistant.showAlways, onCheckedChange = assistant::updateShowAlways)
    }
}

/** App settings: sync, language, backing up and restoring the library, and the version. */
@Composable
fun SettingsDialog(onDismiss: () -> Unit, extra: @Composable () -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var restored by remember { mutableStateOf<Int?>(null) }
    val backedUp = stringResource(R.string.backup_saved)
    val backupName = stringResource(R.string.backup_file_name)
    val version = remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty() }

    val backup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            val done = runLibraryAction(context) { requireNotNull(context.contentResolver.openOutputStream(uri)).use(::backup) }
            busy = false
            if (done != null) Toast.makeText(context, backedUp, Toast.LENGTH_SHORT).show()
        }
    }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            restored = runLibraryAction(context) { requireNotNull(context.contentResolver.openInputStream(uri)).use(::restore) }
            busy = false
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.settings)) },
        text = {
            Column(Modifier.width(400.dp).verticalScroll(rememberScrollState())) {
                SyncSettings()
                HorizontalDivider(Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
                ThemeSetting()
                HorizontalDivider(Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
                LanguageSetting()
                HorizontalDivider(Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
                AssistantSetting()
                net.mildhope.nxtes.ai.OwnKeySetting()
                HorizontalDivider(Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
                extra()
                Text(stringResource(R.string.library_backup), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                Text(
                    stringResource(R.string.library_backup_text),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 4.dp),
                )
                TextButton(enabled = !busy, onClick = {
                    val day = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())
                    backup.launch(backupName.format(day))
                }) { Text(stringResource(R.string.backup_library)) }
                TextButton(enabled = !busy, onClick = { restore.launch(arrayOf("application/zip", "application/octet-stream")) }) {
                    Text(stringResource(R.string.restore_backup))
                }
                restored?.let { Text(pluralStringResource(R.plurals.backup_restored, it, it), style = MaterialTheme.typography.bodyMedium) }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
                HorizontalDivider(Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.app_version, version), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    val uri = LocalUriHandler.current
                    val privacy = if (LocalConfiguration.current.locales[0].language == "pt") "$DEFAULT_SERVER/privacy/pt" else "$DEFAULT_SERVER/privacy"
                    TextButton(onClick = { uri.openUri(privacy) }) { Text(stringResource(R.string.privacy_policy)) }
                }
            }
        },
        confirmButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text(stringResource(R.string.close)) } },
    )
}
