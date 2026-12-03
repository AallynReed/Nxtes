package net.mildhope.nxtes.viewer

import android.util.Log
import net.mildhope.nxtes.export.ExportDialog
import android.Manifest
import androidx.compose.foundation.layout.padding
import net.mildhope.nxtes.audio.PlaybackBar
import net.mildhope.nxtes.audio.Replay
import net.mildhope.nxtes.audio.Dictation
import net.mildhope.nxtes.dictionary.DictionaryDialog
import net.mildhope.nxtes.audio.DictationPill
import net.mildhope.nxtes.audio.RecordButton
import net.mildhope.nxtes.audio.RecordingPill
import net.mildhope.nxtes.data.Recording
import net.mildhope.nxtes.library.ConfirmDialog
import net.mildhope.nxtes.library.NameDialog
import android.app.Activity
import android.content.ContextWrapper
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import net.mildhope.nxtes.data.TextMark
import net.mildhope.nxtes.data.InkStroke
import net.mildhope.nxtes.edit.AutoText
import net.mildhope.nxtes.edit.ConvertTextDialog
import net.mildhope.nxtes.edit.bounds
import net.mildhope.nxtes.edit.continueText
import net.mildhope.nxtes.edit.languageName
import net.mildhope.nxtes.edit.textBoxFor
import net.mildhope.nxtes.edit.MarkMenu
import net.mildhope.nxtes.edit.PageText
import net.mildhope.nxtes.edit.TextPick
import net.mildhope.nxtes.edit.TextPickActions
import net.mildhope.nxtes.edit.TextPickMenu
import net.mildhope.nxtes.edit.MaskMenu
import net.mildhope.nxtes.edit.answer
import net.mildhope.nxtes.edit.mask
import androidx.compose.foundation.layout.imePadding
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import net.mildhope.nxtes.edit.NoteEditor
import net.mildhope.nxtes.edit.STICKER_PIXELS
import net.mildhope.nxtes.page.BasicStickers
import net.mildhope.nxtes.page.keepBitmap
import java.util.UUID
import net.mildhope.nxtes.page.importImage
import net.mildhope.nxtes.page.cameraTarget
import net.mildhope.nxtes.edit.TableBuilder
import net.mildhope.nxtes.edit.TableCell
import net.mildhope.nxtes.data.Table
import net.mildhope.nxtes.edit.TableDialog
import net.mildhope.nxtes.edit.Picked
import net.mildhope.nxtes.edit.CropEditor
import net.mildhope.nxtes.data.Picture
import androidx.compose.ui.res.painterResource
import androidx.compose.material3.Text
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.activity.result.PickVisualMediaRequest
import android.net.Uri
import net.mildhope.nxtes.library.displayName
import net.mildhope.nxtes.ink.style
import net.mildhope.nxtes.ink.Tool
import net.mildhope.nxtes.ink.ToolState
import net.mildhope.nxtes.edit.newTextBox
import net.mildhope.nxtes.edit.TextEditor
import net.mildhope.nxtes.edit.MenuIcon
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.Icons
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import android.graphics.Typeface
import net.mildhope.nxtes.edit.SelectionState
import net.mildhope.nxtes.edit.SelectionMenu
import net.mildhope.nxtes.edit.SelectionActions
import net.mildhope.nxtes.edit.PageMenu
import net.mildhope.nxtes.data.Affine
import net.mildhope.nxtes.R
import kotlinx.coroutines.CoroutineScope
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Offset
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.LaunchedEffect
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import net.mildhope.nxtes.data.Document
import net.mildhope.nxtes.data.LibraryStore
import net.mildhope.nxtes.data.Page
import net.mildhope.nxtes.ink.PageSession
import net.mildhope.nxtes.library.runLibraryAction
import net.mildhope.nxtes.nxtes
import net.mildhope.nxtes.ui.LocalNxtesColors

@Composable
fun DocumentViewer(
    doc: Document,
    viewport: ViewportState,
    tabs: List<Document>,
    onSelectTab: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onCloseOtherTabs: (String) -> Unit,
    onCloseAllTabs: () -> Unit,
    onMoveTab: (id: String, otherId: String) -> Unit,
    onOpenDocument: (id: String, pageIndex: Int) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val strings = LocalResources.current
    val app = LocalContext.current.nxtes
    val renderer = remember(doc.id, doc.pages) {
        PageRenderer { index, bitmap, left, top, width, height ->
            try {
                app.backgrounds.render(doc.id, doc.pages[index], bitmap, left, top, width, height)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("Viewer", "Page $index of ${doc.id} failed to render", e)
            }
        }
    }
    val ink = remember(doc.id) {
        PageSession(
            load = { pageId -> net.mildhope.nxtes.edit.TableJoiner.join(app.library.readPage(doc.id, pageId)) },
            save = { pages -> app.library.writePages(doc.id, pages) },
            scope = app.scope,
        )
    }
    val resources = remember(doc.id) { app.assets.resources(doc.id, app.scope) }
    val pageTexts = remember(doc.id) { HashMap<Page, PageText>() }
    val search = remember(doc.id) { DocumentSearch(app.scope) }

    /** The PDF text on page [index] as it's shown, read again only when the page is turned or resized. */
    suspend fun pageText(index: Int): PageText? {
        val page = doc.pages.getOrNull(index) ?: return null
        val source = page.pdf ?: return null
        pageTexts[page]?.let { return it }
        val text = runCatching { app.pdf.text(app.library.blobFile(doc.id, source.blob), source.index) }
            .onFailure { Log.w("Viewer", "Text of page $index failed", it) }
            .getOrNull()
            ?.shownOn(page)
            ?: return null
        pageTexts[page] = text
        return text
    }
    val selection = remember(doc.id) { SelectionState() }
    val actions = remember(doc.id, ink) { SelectionActions(app, doc.id, ink, selection) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(ink.generation) { selection.clear() }
    val tools = app.tools
    val currentDoc by rememberUpdatedState(doc)
    val autoText = remember(doc.id, ink) {
        AutoText(
            scope = scope,
            session = ink,
            read = { strokes, before ->
                val reader = app.handwriting
                if (!reader.isDownloaded(reader.language)) {
                    Toast.makeText(context, strings.getString(R.string.handwriting_downloading, languageName(reader.language)), Toast.LENGTH_LONG).show()
                }
                reader.read(strokes, before)
            },
            place = { pageId, writing, text, previous ->
                val width = currentDoc.pages.firstOrNull { it.id == pageId }?.width ?: writing.maxOf { it.bounds.right }
                previous?.let { continueText(it, writing, text, width, resources) } ?: textBoxFor(writing, text, tools.textStyle.font, width, resources)
            },
            onFailed = { Toast.makeText(context, R.string.handwriting_failed_short, Toast.LENGTH_SHORT).show() },
        )
    }
    LaunchedEffect(tools.autoText, tools.tool) { if (!tools.autoText || tools.tool != Tool.PEN) autoText.cancel() }
    var panelOpen by rememberSaveable { mutableStateOf(false) }
    var panelTab by rememberSaveable { mutableStateOf(SideTab.PAGES) }
    var navigatorOpen by rememberSaveable { mutableStateOf(false) }
    var goToPage by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var scratchOpen by rememberSaveable { mutableStateOf(false) }
    var toText by remember { mutableStateOf<List<InkStroke>?>(null) }

    /** Runs a page change, saving this document's ink first and reloading it after if it changed. */
    fun editPages(documentId: String, action: LibraryStore.() -> Unit) {
        app.scope.launch {
            ink.flush()
            runLibraryAction(context, action)
            if (documentId == doc.id) ink.reset()
        }
    }

    DisposableEffect(ink) {
        app.sync.sessions.register(doc.id, ink)
        onDispose {
            app.sync.sessions.unregister(doc.id, ink)
            app.scope.launch { ink.flush() }
        }
    }
    val currentOpen by rememberUpdatedState(onOpenDocument)
    DisposableEffect(doc, ink) {
        val host = net.mildhope.nxtes.ai.ViewerHost(doc, ink, viewport, resources, tools, ::pageText) { id, page -> currentOpen(id, page) }
        app.assistant.host = host
        onDispose { if (app.assistant.host === host) app.assistant.host = null }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { app.scope.launch { ink.flush() } }
    BackHandler(onBack = onBack)
    BackHandler(enabled = selection.text != null) { selection.commitText(ink, resources)?.let { tools.updateTextStyle(it.style) } }
    BackHandler(enabled = selection.note != null) { selection.commitNote(ink) }
    BackHandler(enabled = panelOpen) { panelOpen = false }

    LaunchedEffect(app.view.readOnly) {
        if (!app.view.readOnly) return@LaunchedEffect
        selection.commitText(ink, resources)
        selection.commitNote(ink)
        selection.clear()
        selection.menuAt = null
        selection.asking = null
    }
    val hostView = LocalView.current
    DisposableEffect(hostView, app.view.keepScreenOn) {
        hostView.keepScreenOn = app.view.keepScreenOn
        onDispose { hostView.keepScreenOn = false }
    }
    DisposableEffect(hostView, app.view.fullScreen) {
        val bars = hostView.context.findActivity()?.window?.let { WindowCompat.getInsetsController(it, hostView) }
        if (app.view.fullScreen) {
            bars?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            bars?.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            bars?.show(WindowInsetsCompat.Type.systemBars())
        }
        onDispose { bars?.show(WindowInsetsCompat.Type.systemBars()) }
    }

    /** Stamps the sticker tool's sticker centred on [point]. */
    fun stamp(pageIndex: Int, point: Offset) {
        val ref = tools.sticker
        val page = doc.pages.getOrNull(pageIndex) ?: return
        scope.launch {
            val blob = runLibraryAction(context) {
                val basic = ref.basic
                if (basic != null) {
                    val bitmap = BasicStickers.render(basic, STICKER_PIXELS / 2)
                    try {
                        keepBitmap(context, bitmap) { addBlob(doc.id, it) }
                    } finally {
                        bitmap.recycle()
                    }
                } else {
                    useSticker(doc.id, requireNotNull(ref.blob))
                    ref.blob
                }
            } ?: return@launch
            val aspect = ref.width.toFloat() / ref.height.coerceAtLeast(1)
            val w = if (aspect >= 1f) STICKER_POINTS else STICKER_POINTS * aspect
            val h = if (aspect >= 1f) STICKER_POINTS / aspect else STICKER_POINTS
            val picture = Picture(UUID.randomUUID().toString(), blob, point.x, point.y, w, h, sticker = true)
            ink.update(page.id) { it.copy(objects = it.objects + picture) }
        }
    }

    var imageTarget by remember { mutableStateOf<Pair<Int, Offset>?>(null) }
    var addingTable by remember { mutableStateOf(false) }
    if (addingTable) {
        TableDialog(onInsert = { rows, columns, color, header ->
            addingTable = false
            val (index, point) = viewport.visibleCenter(doc.pages)
            val page = doc.pages.getOrNull(index)
            if (page != null) {
                val table = TableBuilder.build(rows, columns, point.x, point.y, page.width, page.height, color, header, UUID.randomUUID().toString())
                ink.update(page.id) { it.copy(objects = it.objects + table) }
                selection.select(page.id, Picked(objects = setOf(table.id)), ink.content(page.id))
            }
        }, onDismiss = { addingTable = false })
    }
    var cameraUri by remember { mutableStateOf<Uri?>(null) }

    /** Adds the image at [uri] to the page, centred on [imageTarget] or the middle of the screen, and selects it. */
    fun insertImage(uri: Uri) {
        val target = imageTarget ?: viewport.visibleCenter(doc.pages)
        imageTarget = null
        scope.launch {
            val stored = runLibraryAction(context) { importImage(context, uri, doc.id, this) } ?: return@launch
            val (index, point) = target
            val page = doc.pages.getOrNull(index) ?: return@launch
            val scale = minOf(page.width * IMAGE_FILL / stored.width, page.height * IMAGE_FILL / stored.height, MAX_POINTS_PER_PIXEL)
            val w = stored.width * scale
            val h = stored.height * scale
            val picture = Picture(
                UUID.randomUUID().toString(), stored.blob,
                cx = point.x.coerceIn(w / 2, (page.width - w / 2).coerceAtLeast(w / 2)),
                cy = point.y.coerceIn(h / 2, (page.height - h / 2).coerceAtLeast(h / 2)),
                width = w, height = h,
            )
            ink.update(page.id) { it.copy(objects = it.objects + picture) }
            selection.select(page.id, Picked(objects = setOf(picture.id)), ink.content(page.id))
        }
    }

    val galleryPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let(::insertImage) }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(::insertImage) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken -> cameraUri?.takeIf { taken }?.let(::insertImage) }

    fun addImage(source: ImageSource) {
        when (source) {
            ImageSource.GALLERY -> galleryPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            ImageSource.FILES -> filePicker.launch(arrayOf("image/*"))
            ImageSource.CAMERA -> {
                val (_, uri) = cameraTarget(context)
                cameraUri = uri
                camera.launch(uri)
            }
        }
    }

    val recorder = app.recorder
    val player = app.player
    var renamingRecording by remember { mutableStateOf<Recording?>(null) }
    var deletingRecording by remember { mutableStateOf<Recording?>(null) }
    val microphoneNeeded = stringResource(R.string.microphone_needed)
    val recordingSaved = stringResource(R.string.recording_saved)
    val microphone = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        if (granted[Manifest.permission.RECORD_AUDIO] != true) {
            Toast.makeText(context, microphoneNeeded, Toast.LENGTH_LONG).show()
            return@rememberLauncherForActivityResult
        }
        player.close()
        runCatching { recorder.start(doc.id) }.onFailure {
            Log.w("Viewer", "Recording failed to start", it)
            Toast.makeText(context, R.string.action_failed, Toast.LENGTH_SHORT).show()
        }
    }
    var defining by remember { mutableStateOf<String?>(null) }
    val dictation = remember { Dictation(context) }
    DisposableEffect(dictation) { onDispose { dictation.stop() } }

    /** Adds a dictated phrase to the text box being typed into, or opens one across the page in view. */
    fun dictated(phrase: String) {
        val edit = selection.text
        if (edit != null) {
            selection.updateText(edit.box.copy(text = Dictation.append(edit.box.text, phrase)))
            return
        }
        val (index, centre) = viewport.visibleCenter(doc.pages)
        val page = doc.pages[index]
        val margin = page.width * DICTATION_MARGIN
        val box = newTextBox(page.width, margin, centre.y, tools.textStyle)
        selection.startText(page.id, box.copy(width = page.width - 2 * margin, text = Dictation.append("", phrase)), isNew = true)
    }

    val dictationFailed = stringResource(R.string.dictation_unavailable)
    fun startDictation() {
        if (!dictation.available) {
            Toast.makeText(context, dictationFailed, Toast.LENGTH_LONG).show()
            return
        }
        player.close()
        dictation.start(::dictated) { Toast.makeText(context, dictationFailed, Toast.LENGTH_LONG).show() }
    }
    val dictationMicrophone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startDictation() else Toast.makeText(context, microphoneNeeded, Toast.LENGTH_LONG).show()
    }

    LaunchedEffect(recorder.finished) {
        val (documentId, _) = recorder.finished ?: return@LaunchedEffect
        if (documentId == doc.id) Toast.makeText(context, recordingSaved, Toast.LENGTH_SHORT).show()
        recorder.finished = null
    }

    /** Loads [recording] into the player and starts it, optionally from [at] ms in. */
    fun play(recording: Recording, at: Long = 0) {
        if (player.loaded?.second?.id != recording.id) {
            runCatching { player.load(doc.id, recording, app.library.blobFile(doc.id, recording.blob)) }.onFailure {
                Log.w("Viewer", "Playback failed", it)
                Toast.makeText(context, R.string.action_failed, Toast.LENGTH_SHORT).show()
                return
            }
        }
        player.seek(at)
        player.play()
    }

    val fontInvalid = stringResource(R.string.font_invalid)
    val fontPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val key = runLibraryAction(context) {
                val name = displayName(context, uri)?.substringBeforeLast('.')?.ifBlank { null } ?: fontInvalid
                val font = requireNotNull(context.contentResolver.openInputStream(uri)).use { addFont(it, name) }
                if (Typeface.Builder(fontFile(font.blob)).build() == null) {
                    deleteFont(font.blob)
                    null
                } else {
                    useFont(doc.id, font.blob)
                }
            }
            val edit = selection.text
            if (key == null) Toast.makeText(context, fontInvalid, Toast.LENGTH_LONG).show() else if (edit != null) selection.updateText(edit.box.copy(font = key))
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .windowInsetsPadding(WindowInsets.systemBars),
    ) {
        Column(Modifier.fillMaxSize()) {
            WritingToolbar(
                tools = tools,
                view = app.view,
                handwriting = app.handwriting,
                canUndo = ink.canUndo,
                canRedo = ink.canRedo,
                onBack = onBack,
                onPages = { navigatorOpen = true },
                onUndo = {
                    selection.clear()
                    ink.undo()
                },
                onRedo = {
                    selection.clear()
                    ink.redo()
                },
                onSidePanel = { panelOpen = !panelOpen },
                onAddImage = ::addImage,
                onAddTable = { addingTable = true },
                onExport = { exporting = true },
                onScratch = { scratchOpen = !scratchOpen },
                onAssistant = { app.assistant.open = !app.assistant.open },
                recordButton = {
                    RecordButton(
                        doc = doc,
                        recorder = recorder,
                        dictating = dictation.active,
                        onDictate = { if (dictation.active) dictation.stop() else dictationMicrophone.launch(Manifest.permission.RECORD_AUDIO) },
                        onRecord = {
                            val wanted = listOf(Manifest.permission.RECORD_AUDIO) +
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) listOf(Manifest.permission.POST_NOTIFICATIONS) else emptyList()
                            microphone.launch(wanted.toTypedArray())
                        },
                        onPlay = { play(it) },
                        onRename = { renamingRecording = it },
                        onDelete = { deletingRecording = it },
                    )
                },
            )
            if (!app.view.hideTabs) DocumentTabBar(tabs, doc.id, onSelectTab, onCloseTab, onCloseOtherTabs, onCloseAllTabs, onMoveTab)
            Box(Modifier.fillMaxWidth().weight(1f)) {
                PageCanvas(
                    pages = doc.pages,
                    renderer = renderer,
                    ink = ink,
                    resources = resources,
                    tools = tools,
                    state = viewport,
                    selection = selection,
                    flow = app.view.flow,
                    onPageCounter = { goToPage = true },
                    readOnly = app.view.readOnly,
                    darkPages = app.view.darkPages,
                    replay = {
                        player.loaded?.takeIf { it.first == doc.id }?.second?.let { Replay(it.started, it.ended, it.timeAt(player.position)) }
                    },
                    onInkTap = if (player.loaded?.first == doc.id) { time ->
                        val recording = doc.recordings.firstOrNull { it.offsetOf(time) != null }
                        recording?.offsetOf(time)?.let { play(recording, it) } != null
                    } else {
                        null
                    },
                    assetsLoaded = { app.assets.loaded },
                    onStamp = ::stamp,
                    pageText = ::pageText,
                    onWritten = { pageId, stroke -> if (tools.autoText) autoText.written(pageId, stroke) },
                    onPenDown = autoText::pressed,
                    pdfLinks = { source ->
                        try {
                            app.pdf.links(app.library.blobFile(doc.id, source.blob), source.index)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.w("Viewer", "Links of ${source.blob} page ${source.index} failed", e)
                            emptyList()
                        }
                    },
                    overlay = { mapper ->
                        val edit = selection.text
                        val crop = selection.crop
                        val note = selection.note
                        if (note != null) {
                            NoteEditor(
                                edit = note,
                                mapper = mapper,
                                onChange = selection::updateNote,
                                onDelete = { selection.deleteNote(ink) },
                                onDone = { selection.commitNote(ink) },
                            )
                        } else if (crop != null) {
                            CropEditor(crop, mapper, resources) { selection.endCrop(ink, it) }
                        } else if (edit == null) {
                            EditMenus(doc, mapper, selection, actions, scope, tools, ink, onToText = { toText = actions.writing }) { pageIndex, point ->
                                imageTarget = pageIndex to point
                                addImage(ImageSource.GALLERY)
                            }
                            selection.textPick?.let { pick -> TextPickMenu(pick, mapper, textActions(doc, pick, selection, ink, scope) { defining = it }) }
                            selection.markAt?.let { (pageId, markId) ->
                                ink.content(pageId).marks.firstOrNull { it.id == markId }?.let { mark ->
                                    MarkMenu(
                                        pageId, mark, mapper,
                                        onCopy = {
                                            copyText(context, mark.text)
                                            selection.markAt = null
                                        },
                                        onRecolor = { color ->
                                            ink.update(pageId) { c -> c.copy(marks = c.marks.map { if (it.id == markId) TextMark(it.id, it.kind, color, it.rects, it.text) else it }) }
                                        },
                                        onDelete = {
                                            ink.update(pageId) { c -> c.copy(marks = c.marks.filter { it.id != markId }) }
                                            selection.markAt = null
                                        },
                                    )
                                }
                            }
                            selection.asking?.let { (pageId, maskId) ->
                                ink.content(pageId).mask(maskId)?.let { mask ->
                                    MaskMenu(pageId, mask, mapper) { right ->
                                        ink.answer(pageId, maskId, right)
                                        selection.asking = null
                                    }
                                }
                            }
                        } else {
                            val box = edit.box
                            val index = mapper.indexOf(edit.pageId)
                            if (index >= 0) {
                                KeepAboveKeyboard(
                                    Rect(mapper.toScreen(index, Offset(box.x, box.y)), mapper.toScreen(index, Offset(box.x + box.width, box.y + box.height))),
                                    viewport,
                                )
                            }
                            TextEditor(
                                edit = edit,
                                mapper = mapper,
                                resources = resources,
                                onChange = selection::updateText,
                                onDone = { selection.commitText(ink, resources)?.let { tools.updateTextStyle(it.style) } },
                                onAddFont = { fontPicker.launch(arrayOf("font/*", "application/x-font-ttf", "application/x-font-otf", "application/vnd.ms-opentype", "application/octet-stream")) },
                                onPickFont = { blob ->
                                    scope.launch {
                                        val key = runLibraryAction(context) { useFont(doc.id, blob) }
                                        val current = selection.text
                                        if (key != null && current != null) selection.updateText(current.box.copy(font = key))
                                    }
                                },
                            )
                        }
                    },
                    modifier = Modifier.fillMaxSize().background(LocalNxtesColors.current.pageBackground),
                )
                RecordingPill(recorder, Modifier.align(Alignment.TopStart).padding(12.dp))
                DictationPill(dictation, Modifier.align(Alignment.TopStart).padding(12.dp))
                if (scratchOpen) ScratchPad(doc.id, tools, resources) { scratchOpen = false }
                if (app.assistant.open && app.assistant.visible) net.mildhope.nxtes.ai.ChatPanel(app.assistant, Modifier.align(Alignment.TopEnd))
                if (player.loaded?.first == doc.id) {
                    PlaybackBar(player, Modifier.align(Alignment.BottomCenter).padding(start = 16.dp, end = 16.dp, bottom = 56.dp))
                }
                if (panelOpen) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.12f))
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { panelOpen = false },
                    )
                    SidePanel(
                        doc = doc,
                        viewport = viewport,
                        ink = ink,
                        selection = selection,
                        search = search,
                        pageText = ::pageText,
                        tab = panelTab,
                        onTab = { panelTab = it },
                        onClose = { panelOpen = false },
                        modifier = Modifier.align(Alignment.CenterEnd),
                    )
                }
            }
        }
        if (navigatorOpen) {
            PageNavigator(
                current = doc,
                currentPage = viewport.currentPage,
                onOpenPage = { id, index ->
                    navigatorOpen = false
                    if (id == doc.id) viewport.goToPage(index) else onOpenDocument(id, index)
                },
                onEdit = ::editPages,
                onClose = { navigatorOpen = false },
            )
        }
    }
    renamingRecording?.let { recording ->
        NameDialog(stringResource(R.string.rename), recording.title, onConfirm = { title ->
            renamingRecording = null
            scope.launch { runLibraryAction(context) { renameRecording(doc.id, recording.id, title) } }
        }, onDismiss = { renamingRecording = null })
    }
    deletingRecording?.let { recording ->
        ConfirmDialog(stringResource(R.string.delete_template_title, recording.title), stringResource(R.string.delete), onConfirm = {
            deletingRecording = null
            if (player.loaded?.second?.id == recording.id) player.close()
            scope.launch { runLibraryAction(context) { deleteRecording(doc.id, recording.id) } }
        }, onDismiss = { deletingRecording = null })
    }
    defining?.let { DictionaryDialog(it) { defining = null } }
    if (exporting) ExportDialog(doc, viewport.currentPage) { exporting = false }
    toText?.let { strokes ->
        ConvertTextDialog(
            reader = app.handwriting,
            strokes = strokes,
            onCopy = {
                copyText(context, it)
                toText = null
            },
            onConvert = { text ->
                doc.pages.firstOrNull { it.id == selection.pageId }?.let { page -> actions.replaceWriting(text, tools.textStyle.font, page.width, resources) }
                toText = null
            },
            onDismiss = { toText = null },
        )
    }
    if (goToPage) {
        GoToPageDialog(
            pageCount = doc.pages.size,
            onGo = {
                goToPage = false
                viewport.goToPage(it)
            },
            onDismiss = { goToPage = false },
        )
    }
}

/** The lasso selection's menu and the touch-and-hold menu, placed over the page. */
@Composable
private fun EditMenus(
    doc: Document,
    mapper: PageMapper,
    selection: SelectionState,
    actions: SelectionActions,
    scope: CoroutineScope,
    tools: ToolState,
    ink: PageSession,
    onToText: () -> Unit,
    onImage: (pageIndex: Int, point: Offset) -> Unit,
) {
    val context = LocalContext.current
    val app = context.nxtes
    val box = selection.bounds
    val index = mapper.indexOf(selection.pageId)
    if (selection.active && box != null && index >= 0 && selection.lasso.isEmpty() && selection.preview == Affine() && selection.resized == null) {
        val topLeft = mapper.toScreen(index, Offset(box.left, box.top))
        val bottomRight = mapper.toScreen(index, Offset(box.right, box.bottom))
        val single = selection.pageId?.let { page -> doc.pages.firstOrNull { it.id == page } }
        SelectionMenu(Rect(topLeft, bottomRight), actions) {
            if (actions.writing.isNotEmpty()) MenuIcon(painterResource(R.drawable.ic_to_text), stringResource(R.string.convert_to_text), onClick = onToText)
            val box = actions.singleText()
            if (box != null && single != null) {
                MenuIcon(rememberVectorPainter(Icons.Default.Edit), stringResource(R.string.edit_text)) { selection.startText(single.id, box, isNew = false) }
            }
            val table = single?.let { selection.singleTable(ink.content(it.id)) }
            if (table != null && single != null) TableMenu(single.id, table, selection, ink)
            val note = actions.singleNote()
            if (note != null && single != null) {
                MenuIcon(painterResource(R.drawable.ic_sticky_note), stringResource(R.string.edit_note)) { selection.startNote(ink, single.id, note, isNew = false) }
            }
            val myStickers = stringResource(R.string.my_stickers)
            val addedToStickers = stringResource(R.string.added_to_stickers, myStickers)
            val failed = stringResource(R.string.action_failed)
            MenuIcon(painterResource(R.drawable.ic_sticker), stringResource(R.string.add_to_stickers)) {
                scope.launch {
                    val sticker = runCatching { actions.addToStickers(context, myStickers) }.onFailure { Log.w("Viewer", "Sticker failed", it) }.getOrNull()
                    Toast.makeText(context, if (sticker != null) addedToStickers else failed, Toast.LENGTH_SHORT).show()
                }
            }
            val picture = actions.singlePicture()
            if (picture != null && single != null) {
                var cropMenu by remember { mutableStateOf(false) }
                Box {
                    MenuIcon(painterResource(R.drawable.ic_crop), stringResource(R.string.crop)) { cropMenu = true }
                    DropdownMenu(expanded = cropMenu, onDismissRequest = { cropMenu = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.crop_rectangle)) }, onClick = {
                            cropMenu = false
                            selection.startCrop(single.id, picture, freeform = false)
                        })
                        DropdownMenuItem(text = { Text(stringResource(R.string.crop_freeform)) }, onClick = {
                            cropMenu = false
                            selection.startCrop(single.id, picture, freeform = true)
                        })
                    }
                }
            }
        }
    }
    val (pageId, point) = selection.menuAt ?: return
    val pageIndex = mapper.indexOf(pageId).takeIf { it >= 0 } ?: return
    val at = mapper.toScreen(pageIndex, point)
    val pageTitle = stringResource(R.string.page_title, pageIndex + 1)
    val bookmarkAdded = stringResource(R.string.bookmark_added)
    val outlineAdded = stringResource(R.string.outline_added)
    fun addToDocument(message: String, action: LibraryStore.() -> Unit) {
        selection.menuAt = null
        scope.launch {
            if (runLibraryAction(context, action) != null) Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }
    val items = mutableListOf<Pair<String, () -> Unit>>()
    if (app.copiedContent != null) {
        items += stringResource(R.string.paste) to {
            selection.menuAt = null
            scope.launch {
                runCatching { actions.paste(pageId, point) }.onFailure {
                    Log.w("Viewer", "Paste failed", it)
                    Toast.makeText(context, R.string.action_failed, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
    val page = doc.pages[pageIndex]
    items += stringResource(R.string.image) to {
        selection.menuAt = null
        onImage(pageIndex, point)
    }
    items += stringResource(R.string.text_box) to { selection.startText(pageId, newTextBox(page.width, point.x, point.y, tools.textStyle), isNew = true) }
    items += stringResource(R.string.add_bookmark) to { addToDocument(bookmarkAdded) { addBookmark(doc.id, pageId, pageTitle) } }
    items += stringResource(R.string.add_outline) to { addToDocument(outlineAdded) { addOutline(doc.id, pageId, pageTitle) } }
    PageMenu(Rect(at, at), items)
}

/** Typing into the touched cell, and adding or taking away rows and columns next to it. */
@Composable
private fun TableMenu(pageId: String, table: Table, selection: SelectionState, ink: PageSession) {
    val touched = selection.tableCell?.takeIf { it.tableId == table.id }
    val row = (touched?.row ?: 0).coerceIn(0, table.rows - 1)
    val column = (touched?.column ?: 0).coerceIn(0, table.columns - 1)
    MenuIcon(rememberVectorPainter(Icons.Default.Edit), stringResource(R.string.table_write)) { selection.startCell(pageId, table, row, column) }
    var open by remember { mutableStateOf(false) }
    fun change(next: Table) {
        open = false
        ink.update(pageId) { c -> c.copy(objects = c.objects.map { if (it.id == table.id) next else it }) }
        selection.select(pageId, selection.picked, ink.content(pageId))
        selection.tableCell = TableCell(table.id, row.coerceAtMost(next.rows - 1), column.coerceAtMost(next.columns - 1))
    }
    net.mildhope.nxtes.edit.ColorDot(Color(table.color), stringResource(R.string.table_line_color), allowNone = false) { change(table.copy(color = it)) }
    net.mildhope.nxtes.edit.ColorDot(if (table.fill == 0) null else Color(table.fill), stringResource(R.string.table_header_color), allowNone = true) { change(table.copy(fill = it)) }
    Box {
        MenuIcon(painterResource(R.drawable.ic_table), stringResource(R.string.table)) { open = true }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text(stringResource(R.string.table_row_above)) }, onClick = { change(table.insertRow(row - 1)) })
            DropdownMenuItem(text = { Text(stringResource(R.string.table_row_below)) }, onClick = { change(table.insertRow(row)) })
            DropdownMenuItem(text = { Text(stringResource(R.string.table_column_left)) }, onClick = { change(table.insertColumn(column - 1)) })
            DropdownMenuItem(text = { Text(stringResource(R.string.table_column_right)) }, onClick = { change(table.insertColumn(column)) })
            DropdownMenuItem(text = { Text(stringResource(R.string.table_remove_row)) }, enabled = table.rows > 1, onClick = { change(table.removeRow(row)) })
            DropdownMenuItem(text = { Text(stringResource(R.string.table_remove_column)) }, enabled = table.columns > 1, onClick = { change(table.removeColumn(column)) })
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** Puts [text] on the clipboard; older Androids don't confirm it themselves. */
private fun copyText(context: Context, text: String) {
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(text.take(40), text))
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) Toast.makeText(context, R.string.copied, Toast.LENGTH_SHORT).show()
}

/** Opens [intent] in a chooser, or says nothing can handle it. */
private fun launch(context: Context, intent: Intent) {
    runCatching { context.startActivity(Intent.createChooser(intent, null)) }
        .onFailure { Toast.makeText(context, R.string.action_failed, Toast.LENGTH_SHORT).show() }
}

@Composable
private fun textActions(doc: Document, pick: TextPick, selection: SelectionState, ink: PageSession, scope: CoroutineScope, onDefine: (String) -> Unit): TextPickActions {
    val context = LocalContext.current
    val bookmarkAdded = stringResource(R.string.bookmark_added)
    val outlineAdded = stringResource(R.string.outline_added)
    val title = pick.string.lines().joinToString(" ").trim().take(TITLE_LENGTH)
    fun addToDocument(message: String, action: LibraryStore.() -> Unit) {
        selection.textPick = null
        scope.launch { if (runLibraryAction(context, action) != null) Toast.makeText(context, message, Toast.LENGTH_SHORT).show() }
    }
    return TextPickActions(
        mark = { kind, color ->
            ink.update(pick.pageId) { it.copy(marks = it.marks + TextMark(UUID.randomUUID().toString(), kind, color, pick.rects, pick.string)) }
            selection.textPick = null
        },
        copy = {
            copyText(context, pick.string)
            selection.textPick = null
        },
        define = {
            onDefine(pick.string)
            selection.textPick = null
        },
        lookUp = {
            launch(context, Intent(Intent.ACTION_PROCESS_TEXT).setType("text/plain").putExtra(Intent.EXTRA_PROCESS_TEXT, pick.string).putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true))
        },
        share = { launch(context, Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, pick.string)) },
        bookmark = { addToDocument(bookmarkAdded) { addBookmark(doc.id, pick.pageId, title) } },
        outline = { addToDocument(outlineAdded) { addOutline(doc.id, pick.pageId, title) } },
    )
}

/** Bookmarks and outline entries made from picked text keep this many characters. */
private const val TITLE_LENGTH = 80

/** Scrolls the pages up when the keyboard would cover [target] (screen pixels), keeping its top in view. */
@Composable
private fun KeepAboveKeyboard(target: Rect, viewport: ViewportState) {
    var visible by remember { mutableIntStateOf(0) }
    val margin = with(LocalDensity.current) { 24.dp.toPx() }
    Box(Modifier.fillMaxSize().imePadding().onSizeChanged { visible = it.height })
    LaunchedEffect(visible) {
        if (visible <= 0) return@LaunchedEffect
        val hidden = target.bottom + margin - visible
        if (hidden > 0f) viewport.transformBy(Offset.Zero, Offset(0f, -minOf(hidden, (target.top - margin).coerceAtLeast(0f))), 1f)
    }
}

/** Stickers are stamped this many page points on their long side. */
private const val STICKER_POINTS = 64f

/** Images start at most this share of the page across. */
private const val IMAGE_FILL = 0.6f

/** And no bigger than this many points per pixel, so small images aren't blown up. */
private const val MAX_POINTS_PER_PIXEL = 0.75f

private const val DICTATION_MARGIN = 0.08f
