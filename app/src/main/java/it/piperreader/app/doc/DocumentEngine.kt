package it.piperreader.app.doc

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import it.piperreader.app.model.DocumentFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.sf.sevenzipjbinding.IInArchive
import net.sf.sevenzipjbinding.SevenZip
import net.sf.sevenzipjbinding.impl.RandomAccessFileInStream
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Featherweight local & USB OTG (SAF) document engine.
 * - PDF: Zero-copy via ParcelFileDescriptor + Android PdfRenderer (0 MB copied from USB!).
 * - CBR / CB7 / RAR4 / RAR5: Native 7-Zip-JBinding on-demand single-page decoding (with ZIP fallback).
 * - CBZ: Fast random-access ZipFile image decoding.
 * - EPUB: Lightweight Zip + Jsoup chapter reader.
 * - TXT: UTF-8 paginated text reader.
 */
class DocumentEngine(private val context: Context) {

    private val mutex = Mutex()

    var format: DocumentFormat? = null
        private set
    var displayName: String = ""
        private set
    var docKey: String = ""
        private set
    var pageCount: Int = 0
        private set

    private var pdfPfd: ParcelFileDescriptor? = null
    private var pdfRenderer: PdfRenderer? = null

    private var cbzTempFile: File? = null
    private var cbzZip: ZipFile? = null
    private var cbzEntries: List<String> = emptyList()

    private var cbrTempFile: File? = null
    private var cbrRaf: RandomAccessFile? = null
    private var cbrArchive: IInArchive? = null
    private var cbrItemIndices: List<Int> = emptyList()

    private var textPages: List<Pair<String, String>> = emptyList()

    suspend fun open(uri: Uri): Long = withContext(Dispatchers.IO) {
        val t0 = System.currentTimeMillis()
        mutex.withLock {
            closeInternal()

            val meta = queryMeta(uri)
            displayName = meta.first
            val fileSize = meta.second
            docKey = "${displayName}_${fileSize}"

            val lower = displayName.lowercase()
            val detectedFormat = when {
                lower.endsWith(".pdf") -> DocumentFormat.PDF
                lower.endsWith(".cbz") || lower.endsWith(".zip") -> DocumentFormat.CBZ
                lower.endsWith(".cbr") || lower.endsWith(".rar") || lower.endsWith(".cb7") || lower.endsWith(".7z") -> DocumentFormat.CBR
                lower.endsWith(".epub") -> DocumentFormat.EPUB
                else -> DocumentFormat.TXT
            }
            format = detectedFormat

            when (detectedFormat) {
                DocumentFormat.PDF -> openPdfZeroCopy(uri)
                DocumentFormat.CBZ -> openCbz(uri)
                DocumentFormat.CBR -> openCbr(uri)
                DocumentFormat.EPUB -> openEpub(uri)
                DocumentFormat.TXT -> openTxt(uri)
            }
        }
        System.currentTimeMillis() - t0
    }

    private fun openPdfZeroCopy(uri: Uri) {
        val pfd = context.contentResolver.openFileDescriptor(uri, "r")
            ?: throw IOException("Impossibile aprire il file PDF (verifica collegamento USB)")
        try {
            val renderer = PdfRenderer(pfd)
            pdfPfd = pfd
            pdfRenderer = renderer
            pageCount = renderer.pageCount
        } catch (e: Exception) {
            try { pfd.close() } catch (_: Exception) {}
            throw e
        }
    }

    private fun openCbz(uri: Uri) {
        val tmp = File(context.cacheDir, "active_comic.cbz")
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(tmp).use { output ->
                input.copyTo(output, bufferSize = 64 * 1024)
            }
        } ?: throw IOException("Impossibile leggere archivio CBZ")

        val zip = ZipFile(tmp)
        val imageExts = setOf("jpg", "jpeg", "png", "webp")
        val names = zip.entries().asSequence()
            .filter { !it.isDirectory }
            .map { it.name }
            .filter { name ->
                val ext = name.substringAfterLast('.', "").lowercase()
                ext in imageExts && !name.startsWith("__MACOSX")
            }
            .sortedWith(naturalOrderComparator())
            .toList()

        cbzTempFile = tmp
        cbzZip = zip
        cbzEntries = names
        pageCount = names.size
    }

    private fun openCbr(uri: Uri) {
        val tmp = File(context.cacheDir, "active_comic.cbr")
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(tmp).use { output ->
                input.copyTo(output, bufferSize = 64 * 1024)
            }
        } ?: throw IOException("Impossibile leggere archivio CBR")

        val header = ByteArray(4)
        tmp.inputStream().use { it.read(header) }
        if (header[0] == 0x50.toByte() && header[1] == 0x4B.toByte()) {
            format = DocumentFormat.CBZ
            val zip = ZipFile(tmp)
            val imageExts = setOf("jpg", "jpeg", "png", "webp")
            val names = zip.entries().asSequence()
                .filter { !it.isDirectory }
                .map { it.name }
                .filter { name ->
                    val ext = name.substringAfterLast('.', "").lowercase()
                    ext in imageExts && !name.startsWith("__MACOSX")
                }
                .sortedWith(naturalOrderComparator())
                .toList()
            cbzTempFile = tmp
            cbzZip = zip
            cbzEntries = names
            pageCount = names.size
            return
        }

        val raf = RandomAccessFile(tmp, "r")
        val archive = SevenZip.openInArchive(null, RandomAccessFileInStream(raf))
        val simple = archive.simpleInterface
        val imageExts = setOf("jpg", "jpeg", "png", "webp", "bmp")

        val items = simple.archiveItems
            .filter { item ->
                val path = item.path ?: return@filter false
                if (item.isFolder || path.startsWith("__MACOSX")) return@filter false
                val ext = path.substringAfterLast('.', "").lowercase()
                ext in imageExts
            }
            .sortedWith { a, b -> naturalOrderComparator().compare(a.path ?: "", b.path ?: "") }
            .map { it.itemIndex }

        cbrTempFile = tmp
        cbrRaf = raf
        cbrArchive = archive
        cbrItemIndices = items
        pageCount = items.size
    }

    private fun openEpub(uri: Uri) {
        val entries = mutableMapOf<String, ByteArray>()
        context.contentResolver.openInputStream(uri)?.use { raw ->
            ZipInputStream(BufferedInputStream(raw)).use { zis ->
                var entry: ZipEntry? = zis.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory) {
                        val n = entry.name
                        if (n.endsWith(".xml", true) || n.endsWith(".opf", true) ||
                            n.endsWith(".xhtml", true) || n.endsWith(".html", true) ||
                            n.endsWith(".htm", true)
                        ) {
                            entries[n] = zis.readBytes()
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        } ?: throw IOException("Impossibile aprire file EPUB")

        val containerBytes = entries["META-INF/container.xml"]
        val opfPath = if (containerBytes != null) {
            val doc = Jsoup.parse(String(containerBytes), "", Parser.xmlParser())
            doc.selectFirst("rootfile")?.attr("full-path")
        } else {
            entries.keys.firstOrNull { it.endsWith(".opf", true) }
        }

        val spinePaths = mutableListOf<String>()
        if (opfPath != null && entries.containsKey(opfPath)) {
            val opfDir = opfPath.substringBeforeLast('/', "")
            val opfDoc = Jsoup.parse(String(entries[opfPath]!!), "", Parser.xmlParser())
            val idToHref = mutableMapOf<String, String>()
            for (item in opfDoc.select("manifest > item")) {
                val id = item.attr("id")
                val href = item.attr("href")
                if (id.isNotEmpty() && href.isNotEmpty()) {
                    idToHref[id] = if (opfDir.isEmpty()) href else "$opfDir/$href"
                }
            }
            for (itemRef in opfDoc.select("spine > itemref")) {
                val idref = itemRef.attr("idref")
                val path = idToHref[idref]
                if (path != null && entries.containsKey(path)) {
                    spinePaths.add(path)
                }
            }
        }

        val orderedHtml = if (spinePaths.isNotEmpty()) {
            spinePaths
        } else {
            entries.keys.filter {
                it.endsWith(".xhtml", true) || it.endsWith(".html", true) || it.endsWith(".htm", true)
            }.sortedWith(naturalOrderComparator())
        }

        val chapters = mutableListOf<Pair<String, String>>()
        for ((idx, path) in orderedHtml.withIndex()) {
            val html = String(entries[path] ?: continue, Charsets.UTF_8)
            val doc = Jsoup.parse(html)
            val title = doc.selectFirst("h1, h2, title")?.text()?.trim().orEmpty()
                .ifEmpty { "Capitolo ${idx + 1}" }
            val paragraphs = doc.select("p, h1, h2, h3, li, blockquote")
                .map { it.text().trim() }
                .filter { it.isNotEmpty() }
            val body = if (paragraphs.isNotEmpty()) {
                paragraphs.joinToString("\n\n")
            } else {
                doc.body()?.text()?.trim().orEmpty()
            }
            if (body.length >= 15) {
                chapters.add(title to body)
            }
        }

        textPages = chapters.ifEmpty { listOf("EPUB" to "Nessun testo trovato nel file EPUB.") }
        pageCount = textPages.size
    }

    private fun openTxt(uri: Uri) {
        val fullText = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use {
            it.readText()
        } ?: throw IOException("Impossibile leggere file di testo")

        val chunks = mutableListOf<Pair<String, String>>()
        val paragraphs = fullText.split(Regex("""\r?\n\s*\r?\n"""))
        val sb = StringBuilder()
        var pageNum = 1
        for (p in paragraphs) {
            val clean = p.trim()
            if (clean.isEmpty()) continue
            if (sb.length + clean.length > 2500 && sb.isNotEmpty()) {
                chunks.add("Pagina $pageNum" to sb.toString().trim())
                sb.clear()
                pageNum++
            }
            if (sb.isNotEmpty()) sb.append("\n\n")
            sb.append(clean)
        }
        if (sb.isNotEmpty()) chunks.add("Pagina $pageNum" to sb.toString().trim())

        textPages = chunks.ifEmpty { listOf("Testo" to fullText) }
        pageCount = textPages.size
    }

    fun isVisualDocument(): Boolean =
        format == DocumentFormat.PDF || format == DocumentFormat.CBZ || format == DocumentFormat.CBR

    fun getTextPage(pageIndex: Int): Pair<String, String> =
        textPages.getOrNull(pageIndex) ?: ("Pagina ${pageIndex + 1}" to "")

    suspend fun renderDisplayPage(pageIndex: Int, maxWidth: Int = 1400): Bitmap? = withContext(Dispatchers.IO) {
        mutex.withLock {
            when (format) {
                DocumentFormat.PDF -> {
                    val renderer = pdfRenderer ?: return@withLock null
                    if (pageIndex !in 0 until renderer.pageCount) return@withLock null
                    renderer.openPage(pageIndex).use { page ->
                        val scale = maxWidth.toFloat() / page.width.coerceAtLeast(1)
                        val w = max(1, (page.width * scale).roundToInt())
                        val h = max(1, (page.height * scale).roundToInt())
                        val argb = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        argb.eraseColor(Color.WHITE)
                        page.render(argb, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        val rgb565 = argb.copy(Bitmap.Config.RGB_565, false)
                        argb.recycle()
                        rgb565
                    }
                }
                DocumentFormat.CBZ -> {
                    val zip = cbzZip ?: return@withLock null
                    val entryName = cbzEntries.getOrNull(pageIndex) ?: return@withLock null
                    decodeZipBitmap(zip, entryName, maxWidth)
                }
                DocumentFormat.CBR -> {
                    val bytes = extractCbrPageBytes(pageIndex) ?: return@withLock null
                    decodeByteArrayBitmap(bytes, maxWidth)
                }
                else -> null
            }
        }
    }

    private fun extractCbrPageBytes(pageIndex: Int): ByteArray? {
        val archive = cbrArchive ?: return null
        val itemIdx = cbrItemIndices.getOrNull(pageIndex) ?: return null
        val item = archive.simpleInterface.getArchiveItem(itemIdx) ?: return null
        val baos = ByteArrayOutputStream()
        item.extractSlow { data ->
            baos.write(data)
            data.size
        }
        return baos.toByteArray()
    }

    private fun decodeByteArrayBitmap(bytes: ByteArray, targetMaxWidth: Int): Bitmap? {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, boundsOpts)
        var sample = 1
        while (boundsOpts.outWidth / (sample * 2) >= targetMaxWidth) {
            sample *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
    }

    private fun decodeZipBitmap(zip: ZipFile, entryName: String, targetMaxWidth: Int): Bitmap? {
        val entry = zip.getEntry(entryName) ?: return null
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        zip.getInputStream(entry).use { BitmapFactory.decodeStream(it, null, boundsOpts) }

        var sample = 1
        while (boundsOpts.outWidth / (sample * 2) >= targetMaxWidth) {
            sample *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        return zip.getInputStream(entry).use { BitmapFactory.decodeStream(it, null, decodeOpts) }
    }

    private fun queryMeta(uri: Uri): Pair<String, Long> {
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "documento"
        var size = 0L
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val nIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sIdx = c.getColumnIndex(OpenableColumns.SIZE)
                if (nIdx >= 0 && !c.isNull(nIdx)) name = c.getString(nIdx)
                if (sIdx >= 0 && !c.isNull(sIdx)) size = c.getLong(sIdx)
            }
        }
        return name to size
    }

    private fun naturalOrderComparator(): Comparator<String> {
        val numRegex = Regex("""(\d+|\D+)""")
        return Comparator { a, b ->
            val pa = numRegex.findAll(a.lowercase()).map { it.value }.toList()
            val pb = numRegex.findAll(b.lowercase()).map { it.value }.toList()
            for (i in 0 until min(pa.size, pb.size)) {
                val sa = pa[i]
                val sb = pb[i]
                val na = sa.toLongOrNull()
                val nb = sb.toLongOrNull()
                val cmp = if (na != null && nb != null) na.compareTo(nb) else sa.compareTo(sb)
                if (cmp != 0) return@Comparator cmp
            }
            pa.size.compareTo(pb.size)
        }
    }

    suspend fun close() = withContext(Dispatchers.IO) {
        mutex.withLock { closeInternal() }
    }

    private fun closeInternal() {
        try { pdfRenderer?.close() } catch (_: Exception) {}
        try { pdfPfd?.close() } catch (_: Exception) {}
        pdfRenderer = null
        pdfPfd = null

        try { cbzZip?.close() } catch (_: Exception) {}
        cbzZip = null
        cbzTempFile?.delete()
        cbzTempFile = null
        cbzEntries = emptyList()

        try { cbrArchive?.close() } catch (_: Exception) {}
        try { cbrRaf?.close() } catch (_: Exception) {}
        cbrArchive = null
        cbrRaf = null
        cbrTempFile?.delete()
        cbrTempFile = null
        cbrItemIndices = emptyList()

        textPages = emptyList()
        pageCount = 0
    }
}
