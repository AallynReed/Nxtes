package net.mildhope.nxtes

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

@Serializable
private class Release(val tag_name: String, val html_url: String, val draft: Boolean = false, val prerelease: Boolean = false)

private class Update(val version: String, val url: String)

private const val LATEST = "https://api.github.com/repos/AallynReed/Nxtes/releases/latest"
private var checked = false

/** On launch, offers the newest GitHub release when it's newer than this build. */
@Composable
fun UpdatePrompt() {
    val context = LocalContext.current
    var update by remember { mutableStateOf<Update?>(null) }
    LaunchedEffect(Unit) {
        if (checked) return@LaunchedEffect
        checked = true
        update = withContext(Dispatchers.IO) { newerRelease(context) }
    }
    val found = update ?: return
    val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
    AlertDialog(
        onDismissRequest = { update = null },
        title = { Text(stringResource(R.string.update_title, found.version)) },
        text = { Text(stringResource(R.string.update_text)) },
        confirmButton = {
            TextButton(onClick = {
                update = null
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, found.url.toUri())) }
            }) { Text(stringResource(R.string.update_open)) }
        },
        dismissButton = {
            TextButton(onClick = {
                update = null
                prefs.edit().putString(SKIPPED, found.version).apply()
            }) { Text(stringResource(R.string.update_skip)) }
            TextButton(onClick = { update = null }) { Text(stringResource(R.string.update_later)) }
        },
    )
}

private const val SKIPPED = "skipped"

private fun newerRelease(context: Context): Update? = runCatching {
    val current = context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: return null
    val client = OkHttpClient.Builder().callTimeout(15, TimeUnit.SECONDS).build()
    val request = Request.Builder().url(LATEST).header("Accept", "application/vnd.github+json").build()
    val release = client.newCall(request).execute().use { response ->
        if (!response.isSuccessful) return null
        Json { ignoreUnknownKeys = true }.decodeFromString<Release>(response.body.string())
    }
    val latest = release.tag_name.removePrefix("v")
    val skipped = context.getSharedPreferences("updates", Context.MODE_PRIVATE).getString(SKIPPED, null)
    if (release.draft || release.prerelease || latest == skipped || !isNewer(latest, current)) null else Update(latest, release.html_url)
}.onFailure { Log.w("UpdateCheck", "Checking for updates failed", it) }.getOrNull()

internal fun isNewer(latest: String, current: String): Boolean {
    fun parts(v: String) = v.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
    val a = parts(latest)
    val b = parts(current)
    for (i in 0 until maxOf(a.size, b.size)) {
        val x = a.getOrElse(i) { 0 }
        val y = b.getOrElse(i) { 0 }
        if (x != y) return x > y
    }
    return false
}
