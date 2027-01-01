package it.piperreader.app.cache

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import it.piperreader.app.model.BookmarkEntry
import it.piperreader.app.model.DocumentFormat
import it.piperreader.app.model.LibraryBook
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Persistent local Library & Bookmarks store (filesDir/library_v3.json).
 * - Stores books/comics imported individually OR scanned from folders (including USB OTG via SAF).
 * - Stores per-book reading progress (lastPage / pageCount), favorite flag, and full Bookmark list.
 */
class LibraryStore(private val context: Context) {

    private val file = File(context.filesDir, "library_v3.json")

    @Synchronized
    fun getAll(): List<LibraryBook> {
        if (!file.exists()) return emptyList()
        return try {
            val arr = JSONArray(file.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val bmArr = o.optJSONArray("bookmarks")
                    val bookmarks = buildList {
                        if (bmArr != null) {
                            for (j in 0 until bmArr.length()) {
                                val b = bmArr.getJSONObject(j)
                                add(
                                    BookmarkEntry(
                                        pageIndex = b.getInt("page"),
                                        label = b.optString("label", "Pag. ${b.getInt("page") + 1}"),
                                        createdAt = b.optLong("ts", 0L)
                                    )
                                )
                            }
                        }
                    }.sortedBy { it.pageIndex }

                    val fmt = try {
                        DocumentFormat.valueOf(o.optString("fmt", "PDF"))
                    } catch (_: Exception) {
                        DocumentFormat.PDF
                    }

                    add(
                        LibraryBook(
                            uriString = o.getString("uri"),
                            displayName = o.getString("name"),
                            docKey = o.getString("key"),
                            format = fmt,
                            folderName = o.optString("folder", ""),
                            lastPage = o.optInt("page", 0),
                            pageCount = o.optInt("total", 0),
                            isFavorite = o.optBoolean("fav", false),
                            bookmarks = bookmarks,
                            lastOpenedAt = o.optLong("opened", 0L)
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    @Synchronized
    fun findByKey(docKey: String): LibraryBook? = getAll().firstOrNull { it.docKey == docKey }

    @Synchronized
    fun upsertBook(book: LibraryBook): List<LibraryBook> {
        val list = getAll().toMutableList()
        val idx = list.indexOfFirst { it.docKey == book.docKey || it.uriString == book.uriString }
        if (idx >= 0) {
            list[idx] = book
        } else {
            list.add(0, book)
        }
        saveAll(list)
        return list
    }

    @Synchronized
    fun updateProgress(
        uriString: String,
        displayName: String,
        docKey: String,
        format: DocumentFormat,
        lastPage: Int,
        pageCount: Int
    ): List<LibraryBook> {
        val list = getAll().toMutableList()
        val idx = list.indexOfFirst { it.docKey == docKey || it.uriString == uriString }
        val existing = if (idx >= 0) list[idx] else null
        val updated = (existing ?: LibraryBook(
            uriString = uriString,
            displayName = displayName,
            docKey = docKey,
            format = format
        )).copy(
            uriString = uriString,
            displayName = displayName,
            format = format,
            lastPage = lastPage,
            pageCount = pageCount,
            lastOpenedAt = System.currentTimeMillis()
        )
        if (idx >= 0) list[idx] = updated else list.add(0, updated)
        saveAll(list)
        return list
    }

    @Synchronized
    fun toggleFavorite(docKey: String): List<LibraryBook> {
        val list = getAll().map {
            if (it.docKey == docKey) it.copy(isFavorite = !it.isFavorite) else it
        }
        saveAll(list)
        return list
    }

    @Synchronized
    fun toggleBookmark(docKey: String, pageIndex: Int, customLabel: String? = null): List<LibraryBook> {
        val list = getAll().map { book ->
            if (book.docKey != docKey) book
            else {
                val exists = book.bookmarks.any { it.pageIndex == pageIndex }
                val newBm = if (exists && customLabel == null) {
                    book.bookmarks.filterNot { it.pageIndex == pageIndex }
                } else {
                    val cleaned = book.bookmarks.filterNot { it.pageIndex == pageIndex }
                    (cleaned + BookmarkEntry(
                        pageIndex = pageIndex,
                        label = customLabel?.takeIf { it.isNotBlank() } ?: "Pagina ${pageIndex + 1}",
                        createdAt = System.currentTimeMillis()
                    )).sortedBy { it.pageIndex }
                }
                book.copy(bookmarks = newBm)
            }
        }
        saveAll(list)
        return list
    }

    @Synchronized
    fun removeBookmark(docKey: String, pageIndex: Int): List<LibraryBook> {
        val list = getAll().map { book ->
            if (book.docKey != docKey) book
            else book.copy(bookmarks = book.bookmarks.filterNot { it.pageIndex == pageIndex })
        }
        saveAll(list)
        return list
    }

    @Synchronized
    fun removeBook(docKey: String): List<LibraryBook> {
        val list = getAll().filterNot { it.docKey == docKey }
        saveAll(list)
        return list
    }

    /**
     * Scans a SAF folder (e.g. a comics/ebooks folder on USB OTG or internal storage)
     * up to 3 levels deep and adds all supported files (PDF, CBR, CBZ, EPUB, TXT) to the library.
     */
    fun scanFolderIntoLibrary(treeUri: Uri): Pair<Int, List<LibraryBook>> {
        val root = DocumentFile.fromTreeUri(context, treeUri) ?: return 0 to getAll()
        val found = mutableListOf<LibraryBook>()
        scanRecursive(root, root.name ?: "Cartella", depth = 0, out = found)

        val current = getAll().toMutableList()
        var added = 0
        for (book in found) {
            val idx = current.indexOfFirst { it.docKey == book.docKey || it.uriString == book.uriString }
            if (idx < 0) {
                current.add(book)
                added++
            } else {
                // Refresh URI in case USB was remounted
                current[idx] = current[idx].copy(uriString = book.uriString, folderName = book.folderName)
            }
        }
        saveAll(current)
        return added to current
    }

    private fun scanRecursive(dir: DocumentFile, folderLabel: String, depth: Int, out: MutableList<LibraryBook>) {
        if (depth > 3) return
        val children = try { dir.listFiles() } catch (_: Exception) { emptyArray() }
        for (child in children) {
            val name = child.name ?: continue
            if (name.startsWith(".")) continue
            if (child.isDirectory) {
                scanRecursive(child, name, depth + 1, out)
            } else if (child.isFile) {
                val fmt = detectFormat(name) ?: continue
                val size = child.length()
                out.add(
                    LibraryBook(
                        uriString = child.uri.toString(),
                        displayName = name,
                        docKey = "${name}_${size}",
                        format = fmt,
                        folderName = folderLabel
                    )
                )
            }
        }
    }

    private fun detectFormat(name: String): DocumentFormat? {
        val lower = name.lowercase()
        return when {
            lower.endsWith(".pdf") -> DocumentFormat.PDF
            lower.endsWith(".cbr") || lower.endsWith(".rar") || lower.endsWith(".cb7") || lower.endsWith(".7z") -> DocumentFormat.CBR
            lower.endsWith(".cbz") || lower.endsWith(".zip") -> DocumentFormat.CBZ
            lower.endsWith(".epub") -> DocumentFormat.EPUB
            lower.endsWith(".txt") -> DocumentFormat.TXT
            else -> null
        }
    }

    private fun saveAll(list: List<LibraryBook>) {
        try {
            val arr = JSONArray()
            for (b in list) {
                val bmArr = JSONArray()
                for (bm in b.bookmarks) {
                    bmArr.put(
                        JSONObject().apply {
                            put("page", bm.pageIndex)
                            put("label", bm.label)
                            put("ts", bm.createdAt)
                        }
                    )
                }
                arr.put(
                    JSONObject().apply {
                        put("uri", b.uriString)
                        put("name", b.displayName)
                        put("key", b.docKey)
                        put("fmt", b.format.name)
                        put("folder", b.folderName)
                        put("page", b.lastPage)
                        put("total", b.pageCount)
                        put("fav", b.isFavorite)
                        put("opened", b.lastOpenedAt)
                        put("bookmarks", bmArr)
                    }
                )
            }
            file.writeText(arr.toString())
        } catch (_: Exception) {
        }
    }
}
