package it.piperreader.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.NavigateBefore
import androidx.compose.material.icons.automirrored.filled.NavigateNext
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.TextDecrease
import androidx.compose.material.icons.filled.TextIncrease
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.piperreader.app.model.DocumentFormat
import it.piperreader.app.model.LibraryBook
import it.piperreader.app.model.LibraryFilter
import it.piperreader.app.model.NormRect
import it.piperreader.app.ui.ReaderController
import it.piperreader.app.ui.ReaderUiState
import kotlin.math.min
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {

    private val controller: ReaderController
        get() = (application as PiperReaderApplication).controller

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFFFFB74D),
                    secondary = Color(0xFF4FC3F7),
                    background = Color(0xFF121214),
                    surface = Color(0xFF1C1C20)
                )
            ) {
                ReaderAppScreen(controller = controller)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderAppScreen(controller: ReaderController) {
    val state by controller.state.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current

    var showBookmarksDialog by remember { mutableStateOf(false) }

    val openFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {
            }
            controller.openDocument(uri)
        }
    }

    val openFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {
            }
            controller.importFolderToLibrary(treeUri)
        }
    }

    val launchFilePicker = {
        openFileLauncher.launch(
            arrayOf(
                "application/pdf",
                "application/epub+zip",
                "application/zip",
                "application/x-cbz",
                "application/x-cbr",
                "application/vnd.rar",
                "text/plain",
                "*/*"
            )
        )
    }

    val isCurrentPageBookmarked = state.currentBookBookmarks.any { it.pageIndex == state.currentPage }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            AnimatedVisibility(
                visible = !state.isFullscreen || !state.isDocumentOpen,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF1A1A1E)),
                    navigationIcon = {
                        if (state.isDocumentOpen) {
                            IconButton(onClick = { controller.closeDocument() }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Biblioteca")
                            }
                        }
                    },
                    title = {
                        Column {
                            Text(
                                text = if (state.isDocumentOpen) state.documentName else "SimplReed",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (state.isDocumentOpen) {
                                    "Pag. ${state.currentPage + 1}/${state.pageCount} • RAM ${state.pssMb} MB • ${state.renderTimeMs}ms"
                                } else {
                                    "${state.libraryBooks.size} elementi • 100% offline, senza pubblicità"
                                },
                                fontSize = 11.sp,
                                color = Color(0xFF90CAF9),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    },
                    actions = {
                        if (state.isDocumentOpen) {
                            // Toggle Bookmark on current page
                            IconButton(onClick = { controller.toggleCurrentPageBookmark() }) {
                                Icon(
                                    imageVector = if (isCurrentPageBookmarked) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                                    contentDescription = "Segnalibro pagina corrente",
                                    tint = if (isCurrentPageBookmarked) MaterialTheme.colorScheme.primary else Color.White
                                )
                            }
                            // Open Bookmarks list
                            IconButton(onClick = { showBookmarksDialog = true }) {
                                Icon(Icons.Default.Bookmarks, contentDescription = "Elenco segnalibri")
                            }
                            if (state.pageBitmap != null) {
                                IconButton(onClick = { controller.toggleGuidedView() }) {
                                    Icon(
                                        Icons.Default.CenterFocusStrong,
                                        contentDescription = "Modalità Vignetta",
                                        tint = if (state.isGuidedView) MaterialTheme.colorScheme.primary else Color.White
                                    )
                                }
                            } else {
                                IconButton(onClick = { controller.adjustFontSize(-2f) }) {
                                    Icon(Icons.Default.TextDecrease, contentDescription = "Riduci testo")
                                }
                                IconButton(onClick = { controller.adjustFontSize(+2f) }) {
                                    Icon(Icons.Default.TextIncrease, contentDescription = "Ingrandisci testo")
                                }
                            }
                            IconButton(onClick = { controller.toggleFullscreen() }) {
                                Icon(Icons.Default.Fullscreen, contentDescription = "Schermo intero")
                            }
                        } else {
                            IconButton(onClick = { openFolderLauncher.launch(null) }) {
                                Icon(Icons.Default.CreateNewFolder, contentDescription = "Aggiungi cartella USB")
                            }
                            IconButton(onClick = launchFilePicker) {
                                Icon(Icons.Default.FolderOpen, contentDescription = "Apri singolo file")
                            }
                        }
                    }
                )
            }
        },
        bottomBar = {
            AnimatedVisibility(
                visible = state.isDocumentOpen && !state.isFullscreen,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                ReaderBottomBar(state = state, controller = controller)
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(Color(0xFF101012))
        ) {
            if (!state.isDocumentOpen) {
                LibraryScreen(
                    state = state,
                    controller = controller,
                    onOpenFile = launchFilePicker,
                    onImportFolder = { openFolderLauncher.launch(null) }
                )
            } else if (state.pageBitmap != null) {
                ComicPageViewer(
                    state = state,
                    onNext = { controller.stepGuidedPanel(+1) },
                    onPrev = { controller.stepGuidedPanel(-1) },
                    onToggleFullscreen = { controller.toggleFullscreen() }
                )
            } else {
                TextPageViewer(
                    state = state,
                    onNextPage = { controller.goToPage(state.currentPage + 1) },
                    onPrevPage = { controller.goToPage(state.currentPage - 1) },
                    onToggleFullscreen = { controller.toggleFullscreen() }
                )
            }

            if (state.isBusy) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 12.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color(0xDD222228))
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(state.statusMessage.ifEmpty { "Caricamento..." }, fontSize = 13.sp, color = Color.White)
                    }
                }
            }

            state.errorMessage?.let { err ->
                Surface(
                    color = Color(0xDD8E2424),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(16.dp)
                ) {
                    Text(
                        text = err,
                        color = Color.White,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        }
    }

    if (showBookmarksDialog) {
        BookmarksDialog(
            state = state,
            onDismiss = { showBookmarksDialog = false },
            onAddCurrent = { label ->
                controller.toggleCurrentPageBookmark(label)
            },
            onJumpToPage = { pageIdx ->
                showBookmarksDialog = false
                controller.goToPage(pageIdx)
            },
            onDeleteBookmark = { pageIdx ->
                controller.removeBookmark(pageIdx)
            }
        )
    }
}

@Composable
private fun LibraryScreen(
    state: ReaderUiState,
    controller: ReaderController,
    onOpenFile: () -> Unit,
    onImportFolder: () -> Unit
) {
    val filteredBooks = remember(state.libraryBooks, state.searchQuery, state.activeFilter) {
        val q = state.searchQuery.trim().lowercase()
        state.libraryBooks
            .filter { book ->
                val matchesFilter = when (state.activeFilter) {
                    LibraryFilter.ALL -> true
                    LibraryFilter.COMICS -> book.format == DocumentFormat.CBR || book.format == DocumentFormat.CBZ
                    LibraryFilter.PDF -> book.format == DocumentFormat.PDF
                    LibraryFilter.EBOOK -> book.format == DocumentFormat.EPUB || book.format == DocumentFormat.TXT
                    LibraryFilter.FAVORITES -> book.isFavorite
                }
                val matchesQuery = q.isEmpty() ||
                    book.displayName.lowercase().contains(q) ||
                    book.folderName.lowercase().contains(q)
                matchesFilter && matchesQuery
            }
            .sortedWith(
                compareByDescending<LibraryBook> { it.lastOpenedAt }
                    .thenBy { it.displayName.lowercase() }
            )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 12.dp)
    ) {
        // Action buttons row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(onClick = onImportFolder, modifier = Modifier.height(46.dp)) {
                Icon(Icons.Default.CreateNewFolder, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Importa Cartella (USB / Memoria)")
            }
            OutlinedButton(onClick = onOpenFile, modifier = Modifier.height(46.dp)) {
                Icon(Icons.Default.FolderOpen, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Apri Singolo File")
            }
            Spacer(Modifier.weight(1f))
            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = { controller.setSearchQuery(it) },
                placeholder = { Text("Cerca titolo...", fontSize = 13.sp) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                trailingIcon = {
                    if (state.searchQuery.isNotEmpty()) {
                        IconButton(onClick = { controller.setSearchQuery("") }) {
                            Icon(Icons.Default.Close, contentDescription = "Pulisci", modifier = Modifier.size(16.dp))
                        }
                    }
                },
                singleLine = true,
                modifier = Modifier.width(260.dp)
            )
        }

        Spacer(Modifier.height(10.dp))

        // Filter chips
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val chips = listOf(
                LibraryFilter.ALL to "Tutti",
                LibraryFilter.COMICS to "Fumetti (CBR/CBZ)",
                LibraryFilter.PDF to "PDF",
                LibraryFilter.EBOOK to "eBook (EPUB/TXT)",
                LibraryFilter.FAVORITES to "Preferiti ★"
            )
            items(chips) { (filter, label) ->
                FilterChip(
                    selected = state.activeFilter == filter,
                    onClick = { controller.setFilter(filter) },
                    label = { Text(label) }
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        if (filteredBooks.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.AutoMirrored.Filled.MenuBook,
                        contentDescription = null,
                        tint = Color(0xFF666670),
                        modifier = Modifier.size(64.dp)
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = if (state.libraryBooks.isEmpty()) {
                            "La tua biblioteca è vuota.\nTocca \"Importa Cartella\" per aggiungere subito tutti i fumetti dalla chiavetta USB!"
                        } else {
                            "Nessun file corrisponde al filtro selezionato."
                        },
                        color = Color(0xFFB0B0B8),
                        fontSize = 15.sp
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                items(filteredBooks, key = { it.docKey }) { book ->
                    LibraryBookCard(
                        book = book,
                        onOpen = { controller.openBookFromLibrary(book) },
                        onToggleFav = { controller.toggleFavorite(book.docKey) },
                        onRemove = { controller.removeBookFromLibrary(book.docKey) }
                    )
                }
            }
        }
    }
}

@Composable
private fun LibraryBookCard(
    book: LibraryBook,
    onOpen: () -> Unit,
    onToggleFav: () -> Unit,
    onRemove: () -> Unit
) {
    val progress = if (book.pageCount > 0) ((book.lastPage + 1).toFloat() / book.pageCount).coerceIn(0f, 1f) else 0f
    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF1C1C22)),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onOpen() }
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    color = when (book.format) {
                        DocumentFormat.PDF -> Color(0xFF4A2525)
                        DocumentFormat.CBR, DocumentFormat.CBZ -> Color(0xFF3E3119)
                        else -> Color(0xFF1D3549)
                    },
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = book.format.name,
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = book.displayName,
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val meta = buildString {
                        if (book.folderName.isNotEmpty()) append("${book.folderName} • ")
                        if (book.pageCount > 0) append("Pag. ${book.lastPage + 1}/${book.pageCount}")
                        else append("Non ancora aperto")
                        if (book.bookmarks.isNotEmpty()) append(" • ${book.bookmarks.size} segnalibri")
                    }
                    Text(text = meta, color = Color(0xFF90CAF9), fontSize = 12.sp)
                }
                IconButton(onClick = onToggleFav) {
                    Icon(
                        imageVector = if (book.isFavorite) Icons.Default.Star else Icons.Default.StarBorder,
                        contentDescription = "Preferito",
                        tint = if (book.isFavorite) MaterialTheme.colorScheme.primary else Color.Gray
                    )
                }
                IconButton(onClick = onRemove) {
                    Icon(Icons.Default.Delete, contentDescription = "Rimuovi", tint = Color.Gray, modifier = Modifier.size(18.dp))
                }
            }
            if (book.pageCount > 0 && book.lastPage > 0) {
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp))
                )
            }
        }
    }
}

@Composable
private fun BookmarksDialog(
    state: ReaderUiState,
    onDismiss: () -> Unit,
    onAddCurrent: (String?) -> Unit,
    onJumpToPage: (Int) -> Unit,
    onDeleteBookmark: (Int) -> Unit
) {
    var note by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Segnalibri (${state.currentBookBookmarks.size})") },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        placeholder = { Text("Nota opzionale pag. ${state.currentPage + 1}", fontSize = 13.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(onClick = {
                        onAddCurrent(note.ifBlank { "Pagina ${state.currentPage + 1}" })
                        note = ""
                    }) {
                        Text("Salva")
                    }
                }
                Spacer(Modifier.height(12.dp))
                if (state.currentBookBookmarks.isEmpty()) {
                    Text(
                        text = "Nessun segnalibro salvato per questo documento.",
                        color = Color(0xFFB0B0B8),
                        fontSize = 13.sp
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.height(220.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(state.currentBookBookmarks, key = { it.pageIndex }) { bm ->
                            Surface(
                                color = Color(0xFF25252C),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onJumpToPage(bm.pageIndex) }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.Default.Bookmark,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(bm.label, color = Color.White, fontSize = 14.sp)
                                        Text("Pagina ${bm.pageIndex + 1}", color = Color(0xFF90CAF9), fontSize = 11.sp)
                                    }
                                    IconButton(onClick = { onDeleteBookmark(bm.pageIndex) }) {
                                        Icon(Icons.Default.Delete, contentDescription = "Elimina", tint = Color.Gray, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Chiudi") }
        }
    )
}

@Composable
private fun ComicPageViewer(
    state: ReaderUiState,
    onNext: () -> Unit,
    onPrev: () -> Unit,
    onToggleFullscreen: () -> Unit
) {
    val bmp = state.pageBitmap ?: return
    val imageBitmap = remember(bmp) { bmp.asImageBitmap() }

    var userScale by remember(state.currentPage) { mutableFloatStateOf(1f) }
    var userOffset by remember(state.currentPage) { mutableStateOf(Offset.Zero) }
    var swipeDragX by remember(state.currentPage) { mutableFloatStateOf(0f) }

    val activePanel: NormRect? = if (state.isGuidedView) {
        state.panels.getOrNull(state.activePanelIndex)
    } else null

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val boxW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val boxH = constraints.maxHeight.toFloat().coerceAtLeast(1f)

        val fitScale = min(boxW / bmp.width.toFloat(), boxH / bmp.height.toFloat())
        val imgW = bmp.width * fitScale
        val imgH = bmp.height * fitScale
        val imgLeft = (boxW - imgW) / 2f
        val imgTop = (boxH - imgH) / 2f

        val targetScale: Float
        val targetTx: Float
        val targetTy: Float

        if (activePanel != null) {
            val panelPxW = (activePanel.width() * imgW).coerceAtLeast(40f)
            val panelPxH = (activePanel.height() * imgH).coerceAtLeast(40f)
            targetScale = min((boxW * 0.94f) / panelPxW, (boxH * 0.88f) / panelPxH).coerceIn(1.1f, 3.0f)

            val panelCenterX = imgLeft + activePanel.centerX() * imgW
            val panelCenterY = imgTop + activePanel.centerY() * imgH
            targetTx = (boxW / 2f - panelCenterX) * targetScale
            targetTy = (boxH / 2f - panelCenterY) * targetScale
        } else {
            targetScale = userScale
            targetTx = userOffset.x + swipeDragX
            targetTy = userOffset.y
        }

        val animScale by animateFloatAsState(targetScale, tween(280), label = "scale")
        val animTx by animateFloatAsState(targetTx, tween(280), label = "tx")
        val animTy by animateFloatAsState(targetTy, tween(280), label = "ty")

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(state.currentPage, state.isGuidedView) {
                    detectTapGestures(
                        onTap = { onToggleFullscreen() },
                        onDoubleTap = {
                            if (!state.isGuidedView) {
                                if (userScale > 1.05f) {
                                    userScale = 1f
                                    userOffset = Offset.Zero
                                } else {
                                    userScale = 2f
                                }
                            }
                        }
                    )
                }
                .pointerInput(state.currentPage, state.isGuidedView) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        var totalSwipeX = 0f
                        var isPinching = false

                        do {
                            val event = awaitPointerEvent()
                            val pointerCount = event.changes.count { it.pressed }
                            if (pointerCount >= 2 && !state.isGuidedView) {
                                isPinching = true
                                swipeDragX = 0f
                                val zoom = event.calculateZoom()
                                val pan = event.calculatePan()
                                val nextScale = (userScale * zoom).coerceIn(1f, 3.5f)
                                userScale = nextScale
                                userOffset = if (nextScale <= 1.02f) {
                                    Offset.Zero
                                } else {
                                    Offset(
                                        (userOffset.x + pan.x).coerceIn(-size.width * 0.8f, size.width * 0.8f),
                                        (userOffset.y + pan.y).coerceIn(-size.height * 0.8f, size.height * 0.8f)
                                    )
                                }
                                event.changes.forEach { it.consume() }
                            } else if (pointerCount == 1 && !isPinching) {
                                val pan = event.calculatePan()
                                if (userScale > 1.05f && !state.isGuidedView) {
                                    userOffset = Offset(
                                        (userOffset.x + pan.x).coerceIn(-size.width * 0.8f, size.width * 0.8f),
                                        (userOffset.y + pan.y).coerceIn(-size.height * 0.8f, size.height * 0.8f)
                                    )
                                    event.changes.forEach { it.consume() }
                                } else {
                                    totalSwipeX += pan.x
                                    if (!state.isGuidedView) {
                                        swipeDragX = totalSwipeX.coerceIn(-240f, 240f)
                                    }
                                }
                            }
                        } while (event.changes.any { it.pressed })

                        if (!isPinching && userScale <= 1.05f) {
                            if (totalSwipeX < -90f) onNext()
                            else if (totalSwipeX > 90f) onPrev()
                        }
                        swipeDragX = 0f
                    }
                }
        ) {
            Image(
                bitmap = imageBitmap,
                contentDescription = "Pagina ${state.currentPage + 1}",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        scaleX = animScale,
                        scaleY = animScale,
                        translationX = animTx,
                        translationY = animTy
                    )
            )
        }
    }
}

@Composable
private fun TextPageViewer(
    state: ReaderUiState,
    onNextPage: () -> Unit,
    onPrevPage: () -> Unit,
    onToggleFullscreen: () -> Unit
) {
    var swipeX by remember(state.currentPage) { mutableFloatStateOf(0f) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(state.currentPage) {
                detectTapGestures(onTap = { onToggleFullscreen() })
            }
            .pointerInput(state.currentPage) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        if (swipeX < -100f) onNextPage()
                        else if (swipeX > 100f) onPrevPage()
                        swipeX = 0f
                    },
                    onDragCancel = { swipeX = 0f },
                    onHorizontalDrag = { _, dragAmount -> swipeX += dragAmount }
                )
            }
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 32.dp, vertical = 22.dp)
    ) {
        Text(
            text = state.textPageTitle,
            fontSize = (state.textFontSizeSp + 4f).sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.height(14.dp))
        Text(
            text = state.textPageBody,
            fontSize = state.textFontSizeSp.sp,
            lineHeight = (state.textFontSizeSp * 1.55f).sp,
            color = Color(0xFFEAEAEF)
        )
        Spacer(Modifier.height(60.dp))
    }
}

@Composable
private fun ReaderBottomBar(state: ReaderUiState, controller: ReaderController) {
    var sliderPos by remember(state.currentPage, state.pageCount) {
        mutableFloatStateOf(state.currentPage.toFloat())
    }

    Surface(color = Color(0xFF1A1A1E), tonalElevation = 4.dp) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            if (state.pageCount > 1) {
                Slider(
                    value = sliderPos.coerceIn(0f, (state.pageCount - 1).toFloat()),
                    onValueChange = { sliderPos = it },
                    onValueChangeFinished = {
                        val target = sliderPos.roundToInt()
                        if (target != state.currentPage) {
                            controller.goToPage(target)
                        }
                    },
                    valueRange = 0f..(state.pageCount - 1).toFloat(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(26.dp)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(
                    onClick = { controller.stepGuidedPanel(-1) },
                    enabled = state.currentPage > 0 || (state.isGuidedView && state.activePanelIndex > 0)
                ) {
                    Icon(Icons.AutoMirrored.Filled.NavigateBefore, contentDescription = "Indietro")
                }

                Text(
                    text = if (state.isGuidedView && state.panels.isNotEmpty()) {
                        "Pag. ${sliderPos.roundToInt() + 1} / ${state.pageCount}  •  Vignetta ${state.activePanelIndex + 1}/${state.panels.size}"
                    } else {
                        "Pagina ${sliderPos.roundToInt() + 1} / ${state.pageCount}"
                    },
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color.White
                )

                IconButton(
                    onClick = { controller.stepGuidedPanel(+1) },
                    enabled = state.currentPage < state.pageCount - 1 ||
                        (state.isGuidedView && state.activePanelIndex < state.panels.lastIndex)
                ) {
                    Icon(Icons.AutoMirrored.Filled.NavigateNext, contentDescription = "Avanti")
                }
            }
        }
    }
}
