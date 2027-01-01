package it.piperreader.app.model

enum class DocumentFormat {
    PDF,
    CBZ,
    CBR,
    EPUB,
    TXT
}

enum class LibraryFilter {
    ALL,
    COMICS,
    PDF,
    EBOOK,
    FAVORITES
}

/**
 * Normalized rectangle in [0f..1f] coordinates relative to page width/height.
 */
data class NormRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    fun width(): Float = (right - left).coerceAtLeast(0f)
    fun height(): Float = (bottom - top).coerceAtLeast(0f)
    fun centerX(): Float = (left + right) / 2f
    fun centerY(): Float = (top + bottom) / 2f
}

data class BookmarkEntry(
    val pageIndex: Int,
    val label: String,
    val createdAt: Long
)

data class LibraryBook(
    val uriString: String,
    val displayName: String,
    val docKey: String,
    val format: DocumentFormat,
    val folderName: String = "",
    val lastPage: Int = 0,
    val pageCount: Int = 0,
    val isFavorite: Boolean = false,
    val bookmarks: List<BookmarkEntry> = emptyList(),
    val lastOpenedAt: Long = 0L
)
