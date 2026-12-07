package aktarjabed.com.jaascanner.ui.viewer

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import aktarjabed.com.jaascanner.container
import aktarjabed.com.jaascanner.core.Formatters
import aktarjabed.com.jaascanner.core.findActivity
import aktarjabed.com.jaascanner.data.ShareHelper
import aktarjabed.com.jaascanner.pdf.Bookmark
import aktarjabed.com.jaascanner.pdf.MarkBox
import aktarjabed.com.jaascanner.pdf.NoteInfo
import aktarjabed.com.jaascanner.pdf.PdfFilePrintAdapter
import aktarjabed.com.jaascanner.pdf.toUserMessage
import aktarjabed.com.jaascanner.ui.AppViewModel
import aktarjabed.com.jaascanner.ui.components.ConfirmDialog
import aktarjabed.com.jaascanner.ui.components.PageView
import aktarjabed.com.jaascanner.ui.components.PasswordPrompt
import aktarjabed.com.jaascanner.ui.components.TextInputDialog
import aktarjabed.com.jaascanner.ui.components.doubleTapToZoom
import aktarjabed.com.jaascanner.ui.components.pinchToZoom
import aktarjabed.com.jaascanner.ui.containerViewModel
import aktarjabed.com.jaascanner.ui.nav.Screen
import aktarjabed.com.jaascanner.ui.nav.ToolKind
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ViewerScreen(app: AppViewModel, documentId: Long) {
    val context = LocalContext.current
    val container = context.container
    val scope = rememberCoroutineScope()
    val vm = containerViewModel { ViewerViewModel(it, documentId) }
    val state by vm.state.collectAsStateWithLifecycle()
    val document = state.document
    val source = state.source
    // The unlocked copy is a new row; every tool opened from here must target what is shown.
    val activeId = document?.id ?: documentId

    var zoom by rememberSaveable { mutableFloatStateOf(1f) }
    val horizontal = rememberScrollState()
    // Applied after the page has been re-measured at the new zoom, so a pinch keeps the point
    // between the fingers under them instead of growing only to the right.
    var pendingScroll by remember { mutableStateOf<Int?>(null) }
    var night by rememberSaveable { mutableStateOf(false) }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var gotoDialog by remember { mutableStateOf(false) }
    var gotoError by remember { mutableStateOf<String?>(null) }
    var renameDialog by remember { mutableStateOf(false) }
    var deleteDialog by remember { mutableStateOf(false) }
    var marksDialog by remember { mutableStateOf(false) }
    var commentDialog by remember { mutableStateOf(false) }
    var inputNonce by rememberSaveable { mutableIntStateOf(0) }
    val listState = rememberLazyListState()
    LaunchedEffect(pendingScroll) {
        val target = pendingScroll ?: return@LaunchedEffect
        // Let the new zoom compose and the page be measured at its new width before applying the
        // scroll offset, so ScrollState.maxValue already belongs to the new width.
        withFrameNanos { }
        withFrameNanos { }
        horizontal.scrollTo(target.coerceIn(0, horizontal.maxValue))
        pendingScroll = null
    }

    val shareNow: () -> Unit = {
        val file = vm.file()
        if (file != null && document != null) {
            scope.launch {
                try {
                    ShareHelper.sharePdf(context, file, document.name)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    container.messenger.post(error.toUserMessage())
                }
            }
        }
    }

    // Coming back from the page organiser with a page to show.
    LaunchedEffect(app.pendingJump, source) {
        val jump = app.pendingJump
        if (jump != null && jump.first == activeId && source != null) {
            listState.scrollToItem(jump.second.coerceIn(0, source.pageCount - 1))
            app.clearJump()
        }
    }

    BackHandler(enabled = state.selectMode || searchOpen) {
        when {
            state.selectedText.isNotEmpty() -> vm.clearTextSelection()
            state.selectMode -> vm.setSelectMode(false)
            searchOpen -> {
                searchOpen = false
                vm.clearSearch()
            }
        }
    }

    LaunchedEffect(state.searchMatches, state.searchIndex) {
        val page = state.searchMatches.getOrNull(state.searchIndex)
        if (page != null) listState.scrollToItem(page)
    }

    val saveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri != null) {
            scope.launch {
                val saved = vm.saveCopyTo(context, uri)
                container.messenger.post(if (saved) "Copy saved." else "Could not save the copy.")
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = { app.pop() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                title = { Text(document?.name ?: "Document", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                actions = {
                    if (source != null) {
                        TextButton(onClick = vm::toggleSelectMode) {
                            Text(if (state.selectMode) "Done" else "Select")
                        }
                        IconButton(onClick = {
                            searchOpen = !searchOpen
                            if (!searchOpen) vm.clearSearch()
                        }) { Icon(Icons.Filled.Search, contentDescription = "Search in document") }
                    }
                    if (document != null) {
                        IconButton(onClick = shareNow) { Icon(Icons.Filled.Share, contentDescription = "Share") }
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "More") }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                MenuItem("Save a copy") {
                                    menu = false
                                    saveLauncher.launch(Formatters.safeFileName(document.name) + ".pdf")
                                }
                                if (source != null) {
                                    MenuItem("Contents") {
                                        menu = false
                                        app.push(Screen.Outline(activeId))
                                    }
                                    MenuItem("Print") {
                                        menu = false
                                        val activity = context.findActivity()
                                        val file = vm.file()
                                        if (activity != null && file != null) {
                                            PdfFilePrintAdapter.print(activity, file, document.name, document.pageCount)
                                        }
                                    }
                                    MenuItem("Go to page") {
                                        menu = false
                                        inputNonce++
                                        gotoError = null
                                        gotoDialog = true
                                    }
                                    MenuItem(if (night) "Night mode: on" else "Night mode: off") {
                                        menu = false
                                        night = !night
                                    }
                                    MenuItem("Export pages as images") {
                                        menu = false
                                        app.push(Screen.Tool(ToolKind.ExportImages, listOf(activeId)))
                                    }
                                    MenuItem("Fill in form") {
                                        menu = false
                                        app.push(Screen.Form(activeId))
                                    }
                                    MenuItem("Add password") {
                                        menu = false
                                        app.push(Screen.Tool(ToolKind.Protect, listOf(activeId)))
                                    }
                                }
                                MenuItem(if (document.favorite) "Remove from favorites" else "Add to favorites") {
                                    menu = false
                                    vm.toggleFavorite()
                                }
                                MenuItem("Rename") {
                                    menu = false
                                    inputNonce++
                                    renameDialog = true
                                }
                                MenuItem("Delete") {
                                    menu = false
                                    deleteDialog = true
                                }
                            }
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (source != null && document != null) {
                if (state.selectedText.isNotEmpty()) {
                    BottomAppBar(contentPadding = PaddingValues(horizontal = 8.dp)) {
                        TextButton(
                            onClick = {
                                copySelection(context, state.selectedText)
                                container.messenger.post("Copied text.")
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text("Copy") }
                        TextButton(
                            onClick = vm::highlightSelection,
                            enabled = !state.panelBusy,
                            modifier = Modifier.weight(1f),
                        ) { Text("Highlight") }
                        TextButton(
                            onClick = {
                                inputNonce++
                                commentDialog = true
                            },
                            enabled = !state.panelBusy,
                            modifier = Modifier.weight(1f),
                        ) { Text("Comment") }
                        TextButton(
                            onClick = vm::clearTextSelection,
                            modifier = Modifier.weight(1f),
                        ) { Text("Clear") }
                    }
                } else {
                    NavigationBar {
                        NavigationBarItem(
                            selected = false,
                            onClick = { app.push(Screen.Pages(activeId)) },
                            icon = { Icon(Icons.AutoMirrored.Filled.List, contentDescription = null) },
                            label = { Text("Pages") },
                        )
                        NavigationBarItem(
                            selected = false,
                            onClick = {
                                vm.loadPanel()
                                marksDialog = true
                            },
                            icon = { Icon(Icons.Filled.Star, contentDescription = null) },
                            label = { Text("Marks") },
                        )
                        NavigationBarItem(
                            selected = false,
                            onClick = { app.push(Screen.Editor(activeId)) },
                            icon = { Icon(Icons.Filled.Edit, contentDescription = null) },
                            label = { Text("Edit") },
                        )
                        NavigationBarItem(
                            selected = false,
                            onClick = { app.push(Screen.Ocr(activeId)) },
                            icon = { Icon(Icons.Filled.Menu, contentDescription = null) },
                            label = { Text("Text") },
                        )
                        NavigationBarItem(
                            selected = false,
                            onClick = { app.push(Screen.Reader(activeId)) },
                            icon = { Icon(Icons.Filled.PlayArrow, contentDescription = null) },
                            label = { Text("Read") },
                        )
                    }
                }
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (state.selectMode && source != null) {
                Surface(tonalElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        if (state.selectedText.isEmpty()) {
                            "Tap or drag on text to select. Two fingers zoom; drag empty space to scroll."
                        } else {
                            "Selected: \"${state.selectedText.replace('\n', ' ').take(90)}\""
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                }
            }
            if (searchOpen && source != null) {
                SearchBar(
                    query = state.searchQuery,
                    searching = state.searching,
                    matchCount = state.searchMatches.size,
                    matchIndex = state.searchIndex,
                    noTextLayer = state.hasTextLayer == false,
                    onQuery = vm::search,
                    onPrevious = { vm.stepMatch(-1) },
                    onNext = { vm.stepMatch(1) },
                    onOpenOcr = { app.push(Screen.Ocr(activeId)) },
                )
            }
            Box(Modifier.weight(1f).fillMaxWidth().background(if (night) Color.Black else MaterialTheme.colorScheme.surfaceVariant)) {
                when {
                    state.loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                    source == null || document == null -> UnreadableMessage(
                        canUnlock = document != null,
                        onUnlock = { app.replaceTop(Screen.Tool(ToolKind.Unlock, listOf(activeId))) },
                        modifier = Modifier.align(Alignment.Center),
                    )
                    else -> {
                        BoxWithConstraints(
                            Modifier
                                .fillMaxSize()
                                .pinchToZoom { factor, centroid ->
                                    val old = zoom
                                    val next = (old * factor).coerceIn(1f, 4f)
                                    if (next != old) {
                                        pendingScroll =
                                            ((horizontal.value + centroid.x) * (next / old) - centroid.x).roundToInt()
                                        zoom = next
                                    }
                                }
                                .let { base ->
                                    if (state.selectMode) base
                                    else base.doubleTapToZoom { point ->
                                        val old = zoom
                                        val next = if (old > 1.01f) 1f else 2f
                                        pendingScroll = ((horizontal.value + point.x) * (next / old) - point.x).roundToInt()
                                        zoom = next
                                    }
                                },
                        ) {
                            val pageWidth = maxWidth * zoom
                            Box(Modifier.fillMaxHeight().horizontalScroll(horizontal)) {
                                LazyColumn(
                                    state = listState,
                                    modifier = Modifier.fillMaxHeight().width(pageWidth),
                                    contentPadding = PaddingValues(vertical = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    items(count = source.pageCount, key = { it }) { index ->
                                        LaunchedEffect(state.selectMode, activeId, index) {
                                            if (state.selectMode) vm.preloadWords(index)
                                        }
                                        PageView(
                                            source = source,
                                            index = index,
                                            width = pageWidth,
                                            night = night,
                                            overlay = {
                                                val boxes = if (state.selectedPage == index) state.selectedBoxes else emptyList()
                                                if (boxes.isNotEmpty()) {
                                                    SelectionOverlay(boxes, Modifier.fillMaxSize())
                                                }
                                                if (state.selectMode) {
                                                    Box(
                                                        Modifier
                                                            .fillMaxSize()
                                                            .textSelectGesture(
                                                                pageIndex = index,
                                                                selectKey = Pair(activeId, index),
                                                                hasCachedWord = { u, v -> vm.cachedWordIndexAt(index, u, v) != null },
                                                                onDragStart = { u, v -> vm.startWordDrag(index, u, v) },
                                                                onDragMove = { u, v -> vm.updateWordDrag(index, u, v) },
                                                                onTap = { u, v -> vm.tapSelectWord(index, u, v) },
                                                            ),
                                                    )
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(24.dp),
                            tonalElevation = 4.dp,
                            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TextButton(
                                    onClick = { zoom = (zoom - 0.5f).coerceAtLeast(1f) },
                                    modifier = Modifier.semantics { contentDescription = "Zoom out" },
                                ) { Text("\u2212") }
                                Text(
                                    "Page ${listState.firstVisibleItemIndex + 1} / ${source.pageCount}",
                                    style = MaterialTheme.typography.labelMedium,
                                )
                                TextButton(
                                    onClick = { zoom = (zoom + 0.5f).coerceAtMost(4f) },
                                    modifier = Modifier.semantics { contentDescription = "Zoom in" },
                                ) { Text("+") }
                            }
                        }
                    }
                }
            }
        }
    }

    if (marksDialog && source != null) {
        MarksDialog(
            bookmarks = state.bookmarks,
            notes = state.notes,
            loading = state.panelLoading,
            busy = state.panelBusy,
            currentPage = listState.firstVisibleItemIndex,
            onJump = { page ->
                marksDialog = false
                scope.launch { listState.scrollToItem(page.coerceIn(0, source.pageCount - 1)) }
            },
            onAddBookmark = { title -> vm.addBookmark(title, listState.firstVisibleItemIndex) },
            onRemoveBookmark = vm::removeBookmark,
            onRemoveNote = vm::removeNote,
            onDismiss = { marksDialog = false },
        )
    }
    if (gotoDialog && source != null) {
        TextInputDialog(
            title = "Go to page",
            label = "Page number (1-${source.pageCount})",
            initial = "",
            confirmLabel = "Go",
            dialogKey = Pair(activeId, inputNonce),
            error = gotoError,
            onTextChanged = { gotoError = null },
            onConfirm = { text ->
                val page = text.toIntOrNull()
                if (page != null && page in 1..source.pageCount) {
                    scope.launch { listState.scrollToItem(page - 1) }
                    gotoDialog = false
                } else {
                    gotoError = "Enter a page from 1 to ${source.pageCount}."
                }
            },
            onDismiss = { gotoDialog = false },
        )
    }
    if (renameDialog && document != null) {
        TextInputDialog(
            title = "Rename",
            label = "Name",
            initial = document.name,
            confirmLabel = "Rename",
            dialogKey = Pair(activeId, inputNonce),
            onConfirm = {
                vm.rename(it)
                renameDialog = false
            },
            onDismiss = { renameDialog = false },
        )
    }
    if (deleteDialog) {
        ConfirmDialog(
            title = "Delete this document?",
            message = "This cannot be undone.",
            confirmLabel = "Delete",
            onConfirm = {
                deleteDialog = false
                vm.delete { app.pop() }
            },
            onDismiss = { deleteDialog = false },
        )
    }
    if (commentDialog && state.selectedText.isNotEmpty()) {
        SelectionCommentDialog(
            quote = state.selectedText,
            dialogKey = Triple(activeId, state.selectedPage, inputNonce),
            onConfirm = { text ->
                commentDialog = false
                vm.commentOnSelection(text)
            },
            onDismiss = { commentDialog = false },
        )
    }
    if (state.passwordRequired) {
        PasswordPrompt(
            busy = state.passwordBusy,
            error = state.passwordError,
            dialogKey = activeId,
            onConfirm = vm::openWithPassword,
            onDismiss = vm::dismissPasswordPrompt,
        )
    }
}

@Composable
private fun MenuItem(label: String, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(label) }, onClick = onClick)
}

@Composable
private fun MarksDialog(
    bookmarks: List<Bookmark>,
    notes: List<NoteInfo>,
    loading: Boolean,
    busy: Boolean,
    currentPage: Int,
    onJump: (Int) -> Unit,
    onAddBookmark: (String) -> Unit,
    onRemoveBookmark: (Bookmark) -> Unit,
    onRemoveNote: (NoteInfo) -> Unit,
    onDismiss: () -> Unit,
) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    // Do not restore half-typed bookmark text from a previous opening of this dialog.
    var title by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Bookmarks and comments") },
        text = {
            Column {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = tab == 0, onClick = { tab = 0 }, label = { Text("Bookmarks (${bookmarks.size})") })
                    FilterChip(selected = tab == 1, onClick = { tab = 1 }, label = { Text("Comments (${notes.size})") })
                }
                if (tab == 0) {
                    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = title,
                            onValueChange = { title = it.take(80) },
                            singleLine = true,
                            placeholder = { Text("Page ${currentPage + 1}") },
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = {
                                onAddBookmark(title)
                                title = ""
                            },
                            enabled = !busy,
                        ) { Text("Add") }
                    }
                }
                when {
                    loading -> CircularProgressIndicator(Modifier.padding(16.dp))
                    tab == 0 && bookmarks.isEmpty() -> Text(
                        "No bookmarks yet. The Add button bookmarks page ${currentPage + 1}; it is stored inside the PDF.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                    tab == 1 && notes.isEmpty() -> Text(
                        "No comments in this document. Add sticky notes with Edit, then Note.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                    tab == 0 -> LazyColumn(Modifier.heightIn(max = 300.dp)) {
                        itemsIndexed(bookmarks) { _, bookmark ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { onJump(bookmark.page) }
                                    .padding(start = (bookmark.level * 16).dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(bookmark.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        "Page ${bookmark.page + 1}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                IconButton(onClick = { onRemoveBookmark(bookmark) }, enabled = !busy) {
                                    Icon(Icons.Filled.Delete, contentDescription = "Remove bookmark ${bookmark.title}")
                                }
                            }
                        }
                    }
                    else -> LazyColumn(Modifier.heightIn(max = 300.dp)) {
                        itemsIndexed(notes) { _, note ->
                            Row(
                                Modifier.fillMaxWidth().clickable { onJump(note.page) }.padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(note.text, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        "Page ${note.page + 1}" + if (note.author.isNotEmpty()) ", ${note.author}" else "",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                IconButton(onClick = { onRemoveNote(note) }, enabled = !busy) {
                                    Icon(Icons.Filled.Delete, contentDescription = "Remove comment on page ${note.page + 1}")
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
private fun UnreadableMessage(canUnlock: Boolean, onUnlock: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("This PDF cannot be shown", style = MaterialTheme.typography.titleMedium)
        Text(
            "It may be password-protected or damaged.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (canUnlock) TextButton(onClick = onUnlock) { Text("Remove the password") }
    }
}

@Composable
private fun SearchBar(
    query: String,
    searching: Boolean,
    matchCount: Int,
    matchIndex: Int,
    noTextLayer: Boolean,
    onQuery: (String) -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onOpenOcr: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = query,
                onValueChange = onQuery,
                singleLine = true,
                placeholder = { Text("Find in this document") },
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onPrevious, enabled = matchCount > 0) { Text("Prev") }
            TextButton(onClick = onNext, enabled = matchCount > 0) { Text("Next") }
        }
        val status = when {
            searching -> "Searching..."
            query.isBlank() -> ""
            matchCount == 0 && noTextLayer -> "This PDF has no text layer. Use Text to read it with OCR."
            matchCount == 0 -> "No matches"
            else -> "Match ${matchIndex + 1} of $matchCount (pages with the word)"
        }
        if (status.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    status,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                if (noTextLayer && matchCount == 0) TextButton(onClick = onOpenOcr) { Text("Read text") }
            }
        }
    }
}

@Composable
private fun SelectionOverlay(boxes: List<MarkBox>, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val highlight = Color(0xFF1976D2).copy(alpha = 0.28f)
        for (box in boxes) {
            drawRect(
                color = highlight,
                topLeft = Offset(box.u0 * size.width, box.v0 * size.height),
                size = Size((box.u1 - box.u0) * size.width, (box.v1 - box.v0) * size.height),
            )
        }
    }
}

private fun Modifier.textSelectGesture(
    pageIndex: Int,
    selectKey: Any,
    hasCachedWord: (Float, Float) -> Boolean,
    onDragStart: (Float, Float) -> Boolean,
    onDragMove: (Float, Float) -> Unit,
    onTap: (Float, Float) -> Unit,
): Modifier = this.pointerInput(pageIndex, selectKey) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val w = size.width.toFloat().coerceAtLeast(1f)
        val h = size.height.toFloat().coerceAtLeast(1f)
        val startU = (down.position.x / w).coerceIn(0f, 1f)
        val startV = (down.position.y / h).coerceIn(0f, 1f)
        val startedOnWord = hasCachedWord(startU, startV)
        val slop = viewConfiguration.touchSlop
        var dragging = false
        var multiTouch = false
        var movedBeyondSlop = false
        var lastPos = down.position

        while (true) {
            val event = awaitPointerEvent()
            val pressed = event.changes.filter { it.pressed }
            if (pressed.size >= 2) {
                multiTouch = true
                break
            }
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            lastPos = change.position
            if (!change.pressed) break
            val dist = (change.position - down.position).getDistance()
            if (dist > slop) movedBeyondSlop = true
            if (startedOnWord && movedBeyondSlop && !dragging) {
                dragging = onDragStart(startU, startV)
            }
            if (dragging) {
                change.consume()
                onDragMove(
                    (change.position.x / w).coerceIn(0f, 1f),
                    (change.position.y / h).coerceIn(0f, 1f),
                )
            }
        }
        if (!multiTouch && !dragging && !movedBeyondSlop) {
            onTap(
                (lastPos.x / w).coerceIn(0f, 1f),
                (lastPos.y / h).coerceIn(0f, 1f),
            )
        }
    }
}

@Composable
private fun SelectionCommentDialog(
    quote: String,
    dialogKey: Any?,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var comment by rememberSaveable(dialogKey) { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Comment on selection") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "\"${quote.replace('\n', ' ').take(120)}\"",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                OutlinedTextField(
                    value = comment,
                    onValueChange = { comment = it.take(aktarjabed.com.jaascanner.pdf.PdfNotes.MAX_TEXT) },
                    label = { Text("Comment") },
                    maxLines = 4,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(comment.trim()) }, enabled = comment.isNotBlank()) {
                Text("Add")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private fun copySelection(context: Context, text: String) {
    val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    manager.setPrimaryClip(ClipData.newPlainText("JAScanner selection", text))
}
