package it.piperreader.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Debug
import it.piperreader.app.cache.LibraryStore
import it.piperreader.app.comic.ComicPanelSegmenter
import it.piperreader.app.doc.DocumentEngine
import it.piperreader.app.model.BookmarkEntry
import it.piperreader.app.model.DocumentFormat
import it.piperreader.app.model.LibraryBook
import it.piperreader.app.model.LibraryFilter
import it.piperreader.app.model.NormRect
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ReaderUiState(
    val isDocumentOpen: Boolean = false,
    val documentName: String = "",
    val docKey: String = "",
    val format: DocumentFormat? = null,
    val currentPage: Int = 0,
    val pageCount: Int = 0,
    val pageBitmap: Bitmap? = null,
    val textPageTitle: String = "",
    val textPageBody: String = "",
    val textFontSizeSp: Float = 19f,
    val isBusy: Boolean = false,
    val isFullscreen: Boolean = false,
    val statusMessage: String = "",
    val errorMessage: String? = null,
    val pssMb: Int = 0,
    val renderTimeMs: Long = 0L,

    // Optional panel-by-panel Guided View (0 MB ML, classical gutter projection)
    val isGuidedView: Boolean = false,
    val panels: List<NormRect> = emptyList(),
    val activePanelIndex: Int = 0,

    // Library & Bookmarks
    val libraryBooks: List<LibraryBook> = emptyList(),
    val searchQuery: String = "",
    val activeFilter: LibraryFilter = LibraryFilter.ALL,
    val currentBookBookmarks: List<BookmarkEntry> = emptyList(),
    val isCurrentBookFavorite: Boolean = false
)

class ReaderController(context: Context) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val docEngine = DocumentEngine(appContext)
    private val libraryStore = LibraryStore(appContext)

    private val _state = MutableStateFlow(ReaderUiState())
    val state: StateFlow<ReaderUiState> = _state.asStateFlow()

    // Lightweight 3-page LRU cache (prev, current, next) for instant swipes
    private val bitmapCache = LinkedHashMap<Int, Bitmap>(4, 0.75f, true)
    private val maxCachedBitmaps = 3

    private var currentUriString: String = ""

    init {
        _state.update {
            it.copy(
                libraryBooks = libraryStore.getAll(),
                pssMb = currentPssMb()
            )
        }
    }

    fun openDocument(uri: Uri, targetPage: Int? = null) {
        scope.launch {
            _state.update { it.copy(isBusy = true, errorMessage = null, statusMessage = "Apertura file...") }
            clearBitmapCache()
            try {
                val openMs = docEngine.open(uri)
                currentUriString = uri.toString()
                val fmt = docEngine.format ?: DocumentFormat.PDF

                val existing = libraryStore.findByKey(docEngine.docKey)
                val startPage = (targetPage ?: existing?.lastPage ?: 0)
                    .coerceIn(0, (docEngine.pageCount - 1).coerceAtLeast(0))

                val updatedLib = libraryStore.updateProgress(
                    uriString = currentUriString,
                    displayName = docEngine.displayName,
                    docKey = docEngine.docKey,
                    format = fmt,
                    lastPage = startPage,
                    pageCount = docEngine.pageCount
                )
                val curBook = updatedLib.firstOrNull { it.docKey == docEngine.docKey }

                _state.update {
                    it.copy(
                        isDocumentOpen = true,
                        documentName = docEngine.displayName,
                        docKey = docEngine.docKey,
                        format = fmt,
                        pageCount = docEngine.pageCount,
                        currentPage = startPage,
                        isBusy = false,
                        isFullscreen = false,
                        isGuidedView = false,
                        panels = emptyList(),
                        activePanelIndex = 0,
                        libraryBooks = updatedLib,
                        currentBookBookmarks = curBook?.bookmarks ?: emptyList(),
                        isCurrentBookFavorite = curBook?.isFavorite ?: false,
                        statusMessage = "Aperto in ${openMs} ms",
                        pssMb = currentPssMb()
                    )
                }
                if (docEngine.pageCount > 0) {
                    goToPage(startPage)
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        isBusy = false,
                        errorMessage = "Impossibile aprire il file (se è su USB, verifica che la chiavetta sia collegata): ${e.message}"
                    )
                }
            }
        }
    }

    fun openBookFromLibrary(book: LibraryBook) {
        openDocument(Uri.parse(book.uriString), targetPage = book.lastPage)
    }

    fun importFolderToLibrary(treeUri: Uri) {
        scope.launch {
            _state.update { it.copy(isBusy = true, errorMessage = null, statusMessage = "Scansione cartella in corso...") }
            try {
                val (added, updated) = withContext(Dispatchers.IO) {
                    libraryStore.scanFolderIntoLibrary(treeUri)
                }
                _state.update {
                    it.copy(
                        isBusy = false,
                        libraryBooks = updated,
                        statusMessage = if (added > 0) "Aggiunti $added file alla biblioteca!" else "Biblioteca aggiornata (${updated.size} file)."
                    )
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(isBusy = false, errorMessage = "Errore scansione cartella: ${e.message}")
                }
            }
        }
    }

    fun closeDocument() {
        clearBitmapCache()
        scope.launch {
            docEngine.close()
            _state.update {
                it.copy(
                    isDocumentOpen = false,
                    isFullscreen = false,
                    isGuidedView = false,
                    pageBitmap = null,
                    panels = emptyList(),
                    errorMessage = null,
                    libraryBooks = libraryStore.getAll(),
                    pssMb = currentPssMb()
                )
            }
        }
    }

    fun goToPage(pageIndex: Int) {
        if (!state.value.isDocumentOpen) return
        val clamped = pageIndex.coerceIn(0, (docEngine.pageCount - 1).coerceAtLeast(0))

        scope.launch {
            _state.update {
                it.copy(
                    currentPage = clamped,
                    activePanelIndex = 0,
                    panels = emptyList(),
                    isBusy = true,
                    errorMessage = null
                )
            }

            val fmt = docEngine.format ?: DocumentFormat.PDF
            val updatedLib = libraryStore.updateProgress(
                uriString = currentUriString,
                displayName = docEngine.displayName,
                docKey = docEngine.docKey,
                format = fmt,
                lastPage = clamped,
                pageCount = docEngine.pageCount
            )

            if (docEngine.isVisualDocument()) {
                val t0 = System.currentTimeMillis()
                val bmp = getOrRenderBitmap(clamped)
                val renderMs = System.currentTimeMillis() - t0
                val detectedPanels = if (state.value.isGuidedView && bmp != null) {
                    withContext(Dispatchers.Default) { ComicPanelSegmenter.detectPanels(bmp) }
                } else {
                    emptyList()
                }
                _state.update {
                    it.copy(
                        pageBitmap = bmp,
                        panels = detectedPanels,
                        activePanelIndex = 0,
                        isBusy = false,
                        renderTimeMs = renderMs,
                        libraryBooks = updatedLib,
                        pssMb = currentPssMb()
                    )
                }
                prefetchVisualPage(clamped + 1)
                prefetchVisualPage(clamped - 1)
            } else {
                val (title, body) = docEngine.getTextPage(clamped)
                _state.update {
                    it.copy(
                        pageBitmap = null,
                        textPageTitle = title,
                        textPageBody = body,
                        isBusy = false,
                        renderTimeMs = 1L,
                        libraryBooks = updatedLib,
                        pssMb = currentPssMb()
                    )
                }
            }
        }
    }

    fun toggleGuidedView() {
        val nextGuided = !state.value.isGuidedView
        scope.launch {
            val bmp = state.value.pageBitmap
            val panels = if (nextGuided && bmp != null) {
                withContext(Dispatchers.Default) { ComicPanelSegmenter.detectPanels(bmp) }
            } else {
                emptyList()
            }
            _state.update {
                it.copy(isGuidedView = nextGuided, panels = panels, activePanelIndex = 0)
            }
        }
    }

    fun stepGuidedPanel(delta: Int) {
        val s = state.value
        if (!s.isGuidedView || s.panels.isEmpty()) {
            goToPage(s.currentPage + delta)
            return
        }
        val next = s.activePanelIndex + delta
        when {
            next in s.panels.indices -> _state.update { it.copy(activePanelIndex = next) }
            next >= s.panels.size && s.currentPage < s.pageCount - 1 -> goToPage(s.currentPage + 1)
            next < 0 && s.currentPage > 0 -> goToPage(s.currentPage - 1)
        }
    }

    fun toggleCurrentPageBookmark(customLabel: String? = null) {
        val key = state.value.docKey
        if (key.isEmpty()) return
        val updated = libraryStore.toggleBookmark(key, state.value.currentPage, customLabel)
        val cur = updated.firstOrNull { it.docKey == key }
        _state.update {
            it.copy(
                libraryBooks = updated,
                currentBookBookmarks = cur?.bookmarks ?: emptyList()
            )
        }
    }

    fun removeBookmark(pageIndex: Int) {
        val key = state.value.docKey
        if (key.isEmpty()) return
        val updated = libraryStore.removeBookmark(key, pageIndex)
        val cur = updated.firstOrNull { it.docKey == key }
        _state.update {
            it.copy(
                libraryBooks = updated,
                currentBookBookmarks = cur?.bookmarks ?: emptyList()
            )
        }
    }

    fun toggleFavorite(docKey: String) {
        val updated = libraryStore.toggleFavorite(docKey)
        val isCurFav = updated.firstOrNull { it.docKey == state.value.docKey }?.isFavorite ?: false
        _state.update {
            it.copy(libraryBooks = updated, isCurrentBookFavorite = isCurFav)
        }
    }

    fun removeBookFromLibrary(docKey: String) {
        val updated = libraryStore.removeBook(docKey)
        _state.update { it.copy(libraryBooks = updated) }
    }

    fun setSearchQuery(q: String) {
        _state.update { it.copy(searchQuery = q) }
    }

    fun setFilter(filter: LibraryFilter) {
        _state.update { it.copy(activeFilter = filter) }
    }

    fun toggleFullscreen() {
        _state.update { it.copy(isFullscreen = !it.isFullscreen) }
    }

    fun adjustFontSize(delta: Float) {
        _state.update { it.copy(textFontSizeSp = (it.textFontSizeSp + delta).coerceIn(14f, 30f)) }
    }

    fun onTrimMemory() {
        val cur = state.value.currentPage
        val keysToRemove = bitmapCache.keys.filter { it != cur }
        for (k in keysToRemove) {
            bitmapCache.remove(k)?.let { if (!it.isRecycled) it.recycle() }
        }
    }

    private fun prefetchVisualPage(pageIdx: Int) {
        if (!docEngine.isVisualDocument() || pageIdx !in 0 until docEngine.pageCount) return
        if (bitmapCache.containsKey(pageIdx)) return
        scope.launch {
            try {
                val bmp = docEngine.renderDisplayPage(pageIdx)
                if (bmp != null) putBitmapInCache(pageIdx, bmp)
            } catch (_: Exception) {
            }
        }
    }

    private suspend fun getOrRenderBitmap(pageIndex: Int): Bitmap? {
        bitmapCache[pageIndex]?.let { if (!it.isRecycled) return it }
        val bmp = docEngine.renderDisplayPage(pageIndex) ?: return null
        putBitmapInCache(pageIndex, bmp)
        return bmp
    }

    private fun putBitmapInCache(pageIndex: Int, bmp: Bitmap) {
        bitmapCache[pageIndex] = bmp
        val cur = state.value.currentPage
        while (bitmapCache.size > maxCachedBitmaps) {
            val evictKey = bitmapCache.keys.firstOrNull { it != cur && it != pageIndex } ?: break
            val evicted = bitmapCache.remove(evictKey)
            if (evicted != null && evicted !== state.value.pageBitmap && !evicted.isRecycled) {
                evicted.recycle()
            }
        }
    }

    private fun clearBitmapCache() {
        _state.update { it.copy(pageBitmap = null) }
        for (bmp in bitmapCache.values) {
            if (!bmp.isRecycled) bmp.recycle()
        }
        bitmapCache.clear()
    }

    private fun currentPssMb(): Int {
        val info = Debug.MemoryInfo()
        Debug.getMemoryInfo(info)
        return (info.totalPss / 1024).coerceAtLeast(0)
    }
}
