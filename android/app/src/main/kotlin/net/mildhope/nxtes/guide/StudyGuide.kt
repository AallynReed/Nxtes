package net.mildhope.nxtes.guide

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import net.mildhope.nxtes.R
import net.mildhope.nxtes.notes.NotesBlock
import net.mildhope.nxtes.notes.NotesPart
import java.time.LocalDate

/** The study guide shipped with the app: parts of blocks, and short lines for the library's banner. */
@Serializable
class Guide(val title: String, val parts: List<NotesPart>, val quotes: List<String> = emptyList())

private val json = Json { ignoreUnknownKeys = true }

private fun loadGuide(context: Context): Guide =
    json.decodeFromString(context.assets.open("guide/guia.json").use { it.readBytes().decodeToString() })

@Composable
private fun rememberGuide(): Guide? {
    val context = LocalContext.current
    val guide by produceState<Guide?>(null) { value = withContext(Dispatchers.IO) { loadGuide(context) } }
    return guide
}

private val Serif = FontFamily.Serif

/** A card above the recent documents that opens the guide, with a line for today. */
@Composable
fun GuideBanner(onOpen: () -> Unit) {
    val guide = rememberGuide()
    val accent = MaterialTheme.colorScheme.primary
    val surface = MaterialTheme.colorScheme.surface
    val quote = guide?.quotes?.takeIf { it.isNotEmpty() }?.let { it[LocalDate.now().dayOfYear % it.size] }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(Brush.linearGradient(listOf(lerp(surface, accent, 0.22f), lerp(surface, Color(0xFFE8B4B8), 0.45f), lerp(surface, Color(0xFFF3E1C7), 0.6f))))
            .clickable(onClick = onOpen)
            .padding(horizontal = 24.dp, vertical = 20.dp),
    ) {
        Box(Modifier.size(56.dp).clip(CircleShape).background(surface.copy(alpha = 0.7f)), contentAlignment = Alignment.Center) {
            Text("✿", fontSize = 28.sp, color = accent)
        }
        Column(Modifier.weight(1f).padding(horizontal = 18.dp)) {
            Text(stringResource(R.string.study_guide), fontFamily = Serif, fontStyle = FontStyle.Italic, fontSize = 26.sp, color = lerp(accent, Color.Black, 0.35f))
            if (quote != null) Text(quote, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
        }
        Text(stringResource(R.string.open_guide), style = MaterialTheme.typography.labelLarge, color = accent)
    }
}

/** The guide on its own screen: a tab for each part, each block drawn as a card or a line. */
@Composable
fun GuideScreen(onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val guide = rememberGuide()
        var tab by remember { mutableIntStateOf(0) }
        val scroll = rememberScrollState()
        LaunchedEffect(tab) { scroll.scrollTo(0) }
        val accent = MaterialTheme.colorScheme.primary
        val surface = MaterialTheme.colorScheme.surface
        Column(Modifier.fillMaxSize().background(surface).windowInsetsPadding(WindowInsets.systemBars)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(8.dp)) {
                IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.close)) }
                Text(guide?.title ?: "", fontFamily = Serif, fontStyle = FontStyle.Italic, fontSize = 28.sp, color = lerp(accent, Color.Black, 0.35f))
            }
            val parts = guide?.parts.orEmpty()
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                parts.forEachIndexed { i, part ->
                    val chosen = i == tab
                    Text(
                        part.label.substringAfter("– ").ifBlank { part.label },
                        style = MaterialTheme.typography.labelLarge,
                        color = if (chosen) Color.White else lerp(accent, Color.Black, 0.3f),
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (chosen) accent else lerp(surface, accent, 0.12f))
                            .clickable { tab = i }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                }
            }
            parts.getOrNull(tab)?.let { part ->
                Column(
                    Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 24.dp, vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Column(Modifier.widthIn(max = 760.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(part.label.substringBefore(" –").uppercase(), style = MaterialTheme.typography.labelMedium, color = accent, letterSpacing = 2.sp)
                        part.blocks.forEach { GuideBlock(it) }
                        Spacer(Modifier.size(48.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun GuideBlock(block: NotesBlock) {
    val accent = MaterialTheme.colorScheme.primary
    val surface = MaterialTheme.colorScheme.surface
    val ink = MaterialTheme.colorScheme.onSurface
    val soft = MaterialTheme.colorScheme.onSurfaceVariant
    when (block.type) {
        "heading" -> Text(block.text, fontFamily = Serif, fontSize = 24.sp, color = lerp(accent, Color.Black, 0.3f), modifier = Modifier.padding(top = 16.dp))
        "subheading" -> Text(block.text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = accent, modifier = Modifier.padding(top = 8.dp))
        "paragraph" -> Text(block.text, style = MaterialTheme.typography.bodyLarge, color = ink)
        "bullet" -> Row {
            Text("✦", color = accent, modifier = Modifier.padding(end = 10.dp, top = 2.dp))
            Text(block.text, style = MaterialTheme.typography.bodyLarge, color = ink)
        }
        "term" -> Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(lerp(surface, accent, 0.08f)).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(block.term.orEmpty(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = lerp(accent, Color.Black, 0.25f))
            Text(block.text.replaceFirstChar { it.uppercaseChar() }, style = MaterialTheme.typography.bodyLarge, color = ink)
            block.example?.let { Text(it, style = MaterialTheme.typography.bodyMedium, fontStyle = FontStyle.Italic, color = soft) }
        }
        "warning" -> Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color(0xFFFFF4D6)).border(1.dp, Color(0xFFF0D48A), RoundedCornerShape(18.dp)).padding(16.dp),
        ) {
            Text("♡", color = Color(0xFFB7791F), fontSize = 20.sp, modifier = Modifier.padding(end = 12.dp))
            Text(block.text, style = MaterialTheme.typography.bodyLarge, color = Color(0xFF5C4413))
        }
        "formula" -> Text(block.text, style = MaterialTheme.typography.titleMedium, color = accent, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        "table" -> Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).border(1.dp, lerp(surface, accent, 0.25f), RoundedCornerShape(18.dp))) {
            block.rows.forEachIndexed { i, row ->
                Row(Modifier.fillMaxWidth().background(if (i == 0) lerp(surface, accent, 0.16f) else if (i % 2 == 0) lerp(surface, accent, 0.04f) else surface)) {
                    row.forEach { cell ->
                        Text(
                            cell,
                            style = if (i == 0) MaterialTheme.typography.labelLarge else MaterialTheme.typography.bodyMedium,
                            fontWeight = if (i == 0) FontWeight.SemiBold else null,
                            color = ink,
                            modifier = Modifier.weight(1f).padding(12.dp),
                        )
                    }
                }
            }
        }
    }
}
