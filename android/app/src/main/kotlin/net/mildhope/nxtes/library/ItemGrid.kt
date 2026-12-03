package net.mildhope.nxtes.library

import android.text.format.Formatter
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.mildhope.nxtes.R
import net.mildhope.nxtes.data.Document
import net.mildhope.nxtes.data.Folder
import net.mildhope.nxtes.data.Library
import net.mildhope.nxtes.data.LibraryItem
import net.mildhope.nxtes.notes.CoverArt
import net.mildhope.nxtes.notes.CoverPhoto
import net.mildhope.nxtes.notes.Covers
import net.mildhope.nxtes.notes.decodeCover
import net.mildhope.nxtes.nxtes
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MenuAction(val label: String, val run: () -> Unit)

val DEFAULT_FOLDER_COLOR = 0xFF7FB2F0.toInt()
val FOLDER_COLORS = listOf(
    0xFF7FB2F0, 0xFFF48FB1, 0xFFFFB74D, 0xFFFFD54F, 0xFF81C784, 0xFF4DB6AC, 0xFFB39DDB, 0xFF90A4AE,
).map { it.toInt() }
private val FAVORITE_STAR = Color(0xFFFFC107)
private const val THUMBNAIL_WIDTH_PX = 360

/** Library items as a grid of cells or a list of rows, folders first. */
@Composable
fun ItemGrid(
    items: List<LibraryItem>,
    library: Library,
    listView: Boolean,
    selection: List<String>?,
    onClick: (LibraryItem) -> Unit,
    onFavorite: ((LibraryItem) -> Unit)?,
    actions: (LibraryItem) -> List<MenuAction>,
    modifier: Modifier = Modifier,
    recents: List<Document> = emptyList(),
    banner: (@Composable () -> Unit)? = null,
    sectioned: Boolean = false,
    onSelect: ((LibraryItem) -> Unit)? = null,
) {
    if (listView) {
        LazyColumn(modifier, contentPadding = PaddingValues(horizontal = 24.dp, vertical = 8.dp)) {
            if (banner != null && selection == null) item(key = "banner") { banner() }
            items(items, key = { it.id }) { item ->
                ItemRow(item, info(item, library), selection?.let { it.indexOf(item.id) }, { onClick(item) }, onFavorite?.let { { it(item) } }, actions(item), onSelect?.let { select -> { select(item) } })
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    } else {
        val folders = items.filterIsInstance<Folder>()
        val documents = items.filterIsInstance<Document>()
        LazyVerticalGrid(
            columns = GridCells.Adaptive(150.dp),
            modifier = modifier,
            contentPadding = PaddingValues(start = 28.dp, end = 28.dp, top = 8.dp, bottom = 96.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            val cell: @Composable (LibraryItem) -> Unit = { item -> ItemCell(item, info(item, library), selection?.let { it.indexOf(item.id) }, { onClick(item) }, onFavorite?.let { { it(item) } }, actions(item), onSelect?.let { select -> { select(item) } }) }
            if (banner != null && selection == null) item(key = "banner", span = { GridItemSpan(maxLineSpan) }) { banner() }
            if (recents.isNotEmpty() && selection == null) {
                item(key = "recents-heading", span = { GridItemSpan(maxLineSpan) }) { ShelfHeading(stringResource(R.string.recents)) }
                item(key = "recents", span = { GridItemSpan(maxLineSpan) }) { RecentShelf(recents, onClick, actions) }
            }
            if (sectioned && folders.isNotEmpty()) {
                item(key = "folders-heading", span = { GridItemSpan(maxLineSpan) }) { ShelfHeading(stringResource(R.string.library_folders)) }
            }
            items(folders, key = { it.id }) { cell(it) }
            if (sectioned && documents.isNotEmpty()) {
                item(key = "documents-heading", span = { GridItemSpan(maxLineSpan) }) { ShelfHeading(stringResource(R.string.library_notebooks)) }
            }
            items(documents, key = { it.id }) { cell(it) }
        }
    }
}

/** [selected] is null outside selection mode, -1 when not selected, else the selection order. */
@Composable
private fun ItemCell(item: LibraryItem, info: String, selected: Int?, onClick: () -> Unit, onFavorite: (() -> Unit)?, actions: List<MenuAction>, onSelect: (() -> Unit)? = null) {
    if (item is Folder) return FolderCard(item, info, selected, onClick, onFavorite, actions, onSelect)
    var menuOpen by remember { mutableStateOf(false) }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.combinedClickable(onClick = onClick, onLongClick = if (selected == null) (onSelect ?: { menuOpen = true }) else null),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(0.8f).padding(8.dp), contentAlignment = Alignment.BottomCenter) {
            ItemPreview(item)
            if (selected != null) {
                SelectionMark(selected, Modifier.align(Alignment.Center))
            } else if (onFavorite != null) {
                FavoriteStar(item.favorite, onFavorite, Modifier.align(Alignment.TopEnd))
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
            Text(
                text = item.displayName,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (selected == null) ItemMenu(menuOpen, { menuOpen = it }, actions)
        }
        Text(info, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A folder as a soft card tinted with its color: the icon, the name and how much is inside. */
@Composable
private fun FolderCard(folder: Folder, info: String, selected: Int?, onClick: () -> Unit, onFavorite: (() -> Unit)?, actions: List<MenuAction>, onSelect: (() -> Unit)? = null) {
    var menuOpen by remember { mutableStateOf(false) }
    val tint = Color(folder.color ?: DEFAULT_FOLDER_COLOR)
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val card = muted(tint, dark)
    val ink = if (card.luminance() > 0.3f) Color(0xFF2B211B) else Color(0xFFFFF8F0)
    val shape = RoundedCornerShape(20.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(1.15f)
            .clip(shape)
            .background(card)
            .combinedClickable(onClick = onClick, onLongClick = if (selected == null) (onSelect ?: { menuOpen = true }) else null)
            .padding(14.dp),
    ) {
        Icon(painterResource(R.drawable.ic_folder), null, tint = ink.copy(alpha = 0.85f), modifier = Modifier.size(44.dp).align(Alignment.TopStart))
        when {
            selected != null -> SelectionMark(selected, Modifier.align(Alignment.TopEnd))
            onFavorite != null -> FavoriteStar(folder.favorite, onFavorite, Modifier.align(Alignment.TopEnd))
        }
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    folder.displayName,
                    color = ink,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (selected == null) ItemMenu(menuOpen, { menuOpen = it }, actions)
            }
            Text(info, style = MaterialTheme.typography.labelSmall, color = ink.copy(alpha = 0.75f), maxLines = 1)
        }
    }
}

/** The folder's color as a deeper, dusty card: pastels gain body, bright colors calm down. */
private fun muted(color: Color, dark: Boolean): Color {
    val hsv = FloatArray(3).also { android.graphics.Color.colorToHSV(color.toArgb(), it) }
    val saturation = (hsv[1] * 0.8f + 0.12f).coerceIn(0f, 0.55f)
    val value = if (dark) hsv[2].coerceIn(0.35f, 0.62f) else hsv[2].coerceIn(0.42f, 0.70f)
    return Color(android.graphics.Color.HSVToColor(floatArrayOf(hsv[0], saturation, value)))
}

@Composable
private fun ShelfHeading(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(top = 12.dp, bottom = 0.dp),
    )
}

/** The last opened documents as covers on a shelf that scrolls sideways. */
@Composable
private fun RecentShelf(documents: List<Document>, onClick: (LibraryItem) -> Unit, actions: (LibraryItem) -> List<MenuAction>) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(18.dp), contentPadding = PaddingValues(vertical = 6.dp)) {
        items(documents, key = { it.id }) { doc ->
            var menuOpen by remember { mutableStateOf(false) }
            Column(Modifier.width(112.dp).combinedClickable(onClick = { onClick(doc) }, onLongClick = { menuOpen = true }), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.height(150.dp).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                    ItemPreview(doc)
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        actions(doc).forEach { action ->
                            DropdownMenuItem(text = { Text(action.label) }, onClick = { menuOpen = false; action.run() })
                        }
                    }
                }
                Text(doc.displayName, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
            }
        }
    }
}

@Composable
private fun ItemRow(item: LibraryItem, info: String, selected: Int?, onClick: () -> Unit, onFavorite: (() -> Unit)?, actions: List<MenuAction>, onSelect: (() -> Unit)? = null) {
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .height(72.dp)
            .combinedClickable(onClick = onClick, onLongClick = if (selected == null) (onSelect ?: { menuOpen = true }) else null),
    ) {
        if (selected != null) SelectionMark(selected)
        Box(Modifier.width(40.dp).height(52.dp), contentAlignment = Alignment.Center) { ItemPreview(item) }
        Column(Modifier.weight(1f)) {
            Text(item.displayName, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(info, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (selected == null) {
            if (onFavorite != null) FavoriteStar(item.favorite, onFavorite)
            ItemMenu(menuOpen, { menuOpen = it }, actions)
        }
    }
}

@Composable
private fun ItemMenu(open: Boolean, setOpen: (Boolean) -> Unit, actions: List<MenuAction>) {
    Box {
        Icon(
            Icons.Default.KeyboardArrowDown,
            contentDescription = stringResource(R.string.more_options),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(28.dp).clickable { setOpen(true) }.padding(2.dp),
        )
        DropdownMenu(expanded = open, onDismissRequest = { setOpen(false) }) {
            actions.forEach { action ->
                DropdownMenuItem(text = { Text(action.label) }, onClick = { setOpen(false); action.run() })
            }
        }
    }
}

/** An empty circle, or the item's place in the selection, which is also the merge order. */
@Composable
private fun SelectionMark(order: Int, modifier: Modifier = Modifier) {
    val selected = order >= 0
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(30.dp)
            .clip(CircleShape)
            .background(if (selected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.85f))
            .border(1.5.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, CircleShape),
    ) {
        if (selected) Text("${order + 1}", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun FavoriteStar(favorite: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    Icon(
        Icons.Default.Star,
        contentDescription = stringResource(if (favorite) R.string.remove_from_favorites else R.string.add_to_favorites),
        tint = if (favorite) FAVORITE_STAR else MaterialTheme.colorScheme.outline.copy(alpha = 0.6f),
        modifier = modifier.size(32.dp).clickable(onClick = onToggle).padding(4.dp),
    )
}

/** A folder icon in the folder's color, or the document's first-page thumbnail. */
@Composable
fun ItemPreview(item: LibraryItem, modifier: Modifier = Modifier) {
    when (item) {
        is Folder -> Icon(
            painterResource(R.drawable.ic_folder),
            contentDescription = null,
            tint = Color(item.color ?: DEFAULT_FOLDER_COLOR),
            modifier = modifier.fillMaxSize(),
        )
        is Document -> DocumentThumbnail(item, modifier)
    }
}

@Composable
private fun DocumentThumbnail(doc: Document, modifier: Modifier) {
    val context = LocalContext.current
    val coverBox = modifier.aspectRatio(Covers.RATIO, matchHeightConstraintsFirst = true).shadow(4.dp, RoundedCornerShape(6.dp)).clip(RoundedCornerShape(6.dp))
    doc.coverImage?.let { image ->
        CoverPhoto(doc.id to image, { decodeCover(context.nxtes.library.blobFile(doc.id, image), THUMBNAIL_WIDTH_PX) }, coverBox)
        return
    }
    Covers.get(doc.cover)?.let { cover ->
        CoverArt(cover, coverBox)
        return
    }
    val first = doc.pages.firstOrNull() ?: return
    val ratio = first.width / first.height
    val bitmap by produceState<ImageBitmap?>(null, doc.id, doc.modified) {
        value = runCatching { context.nxtes.thumbnails.get(doc, THUMBNAIL_WIDTH_PX) }.getOrNull()?.asImageBitmap()
    }
    val page = modifier
        .aspectRatio(ratio, matchHeightConstraintsFirst = ratio < 0.8f)
        .shadow(4.dp, RoundedCornerShape(6.dp)).clip(RoundedCornerShape(6.dp))
        .background(Color.White)
    val image = bitmap
    if (image == null) Box(page) else Image(image, null, contentScale = ContentScale.FillBounds, modifier = page)
}

@Composable
private fun info(item: LibraryItem, library: Library): String {
    val context = LocalContext.current
    val date = remember(item.modified) { DATE_FORMAT.format(Date(item.modified)) }
    return when (item) {
        is Folder -> pluralStringResource(R.plurals.item_count, library.itemCount(item.id), library.itemCount(item.id)) + "  " + date
        is Document -> {
            val size by produceState(0L, item.id, item.modified) {
                value = withContext(Dispatchers.IO) { context.nxtes.library.documentSize(item.id) }
            }
            Formatter.formatShortFileSize(context, size) + "  " + date
        }
    }
}

private val DATE_FORMAT = SimpleDateFormat("yyyy.MM.dd", Locale.ROOT)

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = modifier)
}
