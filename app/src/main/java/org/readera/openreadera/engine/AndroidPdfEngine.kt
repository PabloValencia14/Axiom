package org.readera.openreadera.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.Log
import java.io.File
import android.content.Context
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineNode
import com.tom_roush.pdfbox.text.PDFTextStripper

class AndroidPdfEngine(context: Context) : DocumentEngine {
    private val textScratchDir = context.applicationContext.cacheDir
    private val rendererLock = Any()
    private val textLock = Any()
    private var pfd: ParcelFileDescriptor? = null
    private var pdfRenderer: PdfRenderer? = null
    private var currentPage: PdfRenderer.Page? = null
    private val pageSizes = mutableMapOf<Int, PageSize>()
    private val pageTextLayoutCache = PageTextLayoutCache()
    @Volatile
    private var textDocument: PDDocument? = null
    private var filterScratchBitmap: Bitmap? = null
    @Volatile
    private var openedFile: File? = null
    @Volatile
    private var openedPageCount: Int = 0

    companion object {
        private const val TAG = "AndroidPdfEngine"
        private const val MAX_SEARCH_RESULTS = 50
        private const val MAX_NATIVE_TEXT_SCRATCH_BYTES = 64L * 1024 * 1024
        private const val MAX_EAGER_OUTLINE_BYTES = 24L * 1024 * 1024
        private const val MAX_OUTLINE_NODES = 1_000
        private const val MAX_OUTLINE_DEPTH = 16
    }

    override val isAvailable: Boolean = true

    override val engineName: String
        get() = "Android Core Renderer"

    override fun open(path: String, password: String?): Boolean = synchronized(rendererLock) {
        synchronized(textLock) {
            closeLocked()
            try {
                val file = File(path)
                if (!file.exists() || !file.canRead()) {
                    Log.e(TAG, "File not accessible: $path")
                    return@synchronized false
                }
                pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                pdfRenderer = PdfRenderer(pfd!!)
                openedPageCount = pdfRenderer?.pageCount ?: 0
                openedFile = file
                true
            } catch (e: Exception) {
                Log.e(TAG, "Failed to open PDF with PdfRenderer", e)
                closeLocked()
                false
            }
        }
    }

    override fun getPageCount(): Int = synchronized(rendererLock) { pdfRenderer?.pageCount ?: 0 }

    override fun getPageSize(pageIndex: Int): PageSize = synchronized(rendererLock) {
        val renderer = pdfRenderer ?: return PageSize(595f, 842f)
        if (pageIndex < 0 || pageIndex >= renderer.pageCount) return PageSize(595f, 842f)

        return try {
            pageSizes[pageIndex]?.let { return it }
            val page = obtainPage(pageIndex)
            val size = PageSize(page.width.toFloat(), page.height.toFloat())
            pageSizes[pageIndex] = size
            size
        } catch (e: Exception) {
            Log.e(TAG, "Error getting page size for $pageIndex", e)
            PageSize(595f, 842f)
        }
    }

    override fun renderPage(pageIndex: Int, targetBitmap: Bitmap, options: RenderOptions): Boolean {
        val needsFilter = options.consoleMode || options.oledMode || options.nightMode || options.twilightMode
        val paint = if (needsFilter) createFilterPaint(options) else null
        return synchronized(rendererLock) {
        val renderer = pdfRenderer ?: return false
        if (pageIndex < 0 || pageIndex >= renderer.pageCount) return false

        return try {
            val page = obtainPage(pageIndex)

            val renderMode = PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY
            val fallbackMode = PdfRenderer.Page.RENDER_MODE_FOR_PRINT

            if (!needsFilter) {
                val canvas = Canvas(targetBitmap)
                canvas.drawColor(Color.WHITE)
                try {
                    page.render(targetBitmap, null, null, renderMode)
                } catch (e: Exception) {
                    page.render(targetBitmap, null, null, fallbackMode)
                }
            } else {
                // Filtered rendering (Night, Sepia, OLED, Console) with buffer reuse
                val intermediate = if (filterScratchBitmap != null &&
                    filterScratchBitmap!!.width == targetBitmap.width &&
                    filterScratchBitmap!!.height == targetBitmap.height &&
                    !filterScratchBitmap!!.isRecycled
                ) {
                    filterScratchBitmap!!
                } else {
                    filterScratchBitmap?.recycle()
                    val newBmp = Bitmap.createBitmap(
                        targetBitmap.width,
                        targetBitmap.height,
                        Bitmap.Config.ARGB_8888
                    ).apply {
                        density = 480
                    }
                    filterScratchBitmap = newBmp
                    newBmp
                }

                val canvas = Canvas(intermediate)
                canvas.drawColor(Color.WHITE)

                try {
                    page.render(intermediate, null, null, renderMode)
                } catch (e: Exception) {
                    Log.w(TAG, "PDF render mode failed, falling back", e)
                    page.render(intermediate, null, null, fallbackMode)
                }

                // Apply color filter to targetBitmap
                val targetCanvas = Canvas(targetBitmap)
                val filterPaint = checkNotNull(paint)

                when {
                    options.consoleMode -> {
                        // Green on black terminal mode
                        targetCanvas.drawColor(Color.parseColor("#001400"))
                        targetCanvas.drawBitmap(intermediate, 0f, 0f, filterPaint)
                    }
                    options.oledMode -> {
                        // Pure pitch-black background with clean light text for OLED displays
                        targetCanvas.drawColor(Color.parseColor("#000000"))
                        targetCanvas.drawBitmap(intermediate, 0f, 0f, filterPaint)
                    }
                    options.nightMode -> {
                        // Invert colors for dark mode reading
                        targetCanvas.drawColor(Color.parseColor("#121212"))
                        targetCanvas.drawBitmap(intermediate, 0f, 0f, filterPaint)
                    }
                    options.twilightMode -> {
                        // Warm sepia tone tint
                        targetCanvas.drawColor(Color.parseColor("#FBF0D9"))
                        targetCanvas.drawBitmap(intermediate, 0f, 0f, filterPaint)
                    }
                }
            }
            true
        } catch (e: Exception) {
            Log.e(TAG, "Error rendering PDF page $pageIndex", e)
            false
        }
        }
    }

    override fun renderPageRegion(
        pageIndex: Int,
        region: RectF,
        targetBitmap: Bitmap,
        options: RenderOptions
    ): Boolean = synchronized(rendererLock) {
        val renderer = pdfRenderer ?: return@synchronized false
        if (pageIndex < 0 || pageIndex >= renderer.pageCount) return@synchronized false
        val left = region.left.coerceIn(0f, 1f)
        val top = region.top.coerceIn(0f, 1f)
        val right = region.right.coerceIn(left, 1f)
        val bottom = region.bottom.coerceIn(top, 1f)
        val regionW = right - left
        val regionH = bottom - top
        if (regionW <= 0.001f || regionH <= 0.001f) return@synchronized false

        try {
            val page = obtainPage(pageIndex)
            val pageW = page.width.toFloat().coerceAtLeast(1f)
            val pageH = page.height.toFloat().coerceAtLeast(1f)
            val matrix = Matrix().apply {
                setTranslate(-left * pageW, -top * pageH)
                postScale(
                    targetBitmap.width.toFloat() / (regionW * pageW),
                    targetBitmap.height.toFloat() / (regionH * pageH)
                )
            }
            Canvas(targetBitmap).drawColor(Color.WHITE)
            try {
                page.render(targetBitmap, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            } catch (_: Exception) {
                page.render(targetBitmap, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
            }
            true
        } catch (e: Exception) {
            Log.e(TAG, "Error rendering PDF region on page $pageIndex", e)
            false
        }
    }

    private fun createFilterPaint(options: RenderOptions): Paint {
        val values = when {
            options.consoleMode -> floatArrayOf(
                0f, 0f, 0f, 0f, 0f,
                -0.2f, -0.7f, -0.1f, 0f, 255f,
                0f, 0f, 0f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f
            )
            options.oledMode -> floatArrayOf(
                -0.85f, 0f, 0f, 0f, 240f,
                0f, -0.85f, 0f, 0f, 240f,
                0f, 0f, -0.85f, 0f, 240f,
                0f, 0f, 0f, 1f, 0f
            )
            options.nightMode -> floatArrayOf(
                -1f, 0f, 0f, 0f, 255f,
                0f, -1f, 0f, 0f, 255f,
                0f, 0f, -1f, 0f, 255f,
                0f, 0f, 0f, 1f, 0f
            )
            else -> floatArrayOf(
                0.393f, 0.769f, 0.189f, 0f, 0f,
                0.349f, 0.686f, 0.168f, 0f, 0f,
                0.272f, 0.534f, 0.131f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f
            )
        }
        return Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(ColorMatrix(values))
        }
    }

    // PdfRenderer allows one open page. Reuse it for size, preview and sharp render.
    private fun obtainPage(pageIndex: Int): PdfRenderer.Page {
        currentPage?.takeIf { it.index == pageIndex }?.let { return it }
        currentPage?.close()
        currentPage = null
        return checkNotNull(pdfRenderer).openPage(pageIndex).also { currentPage = it }
    }

    override fun getPageText(pageIndex: Int): String = getPageTextLayout(pageIndex).text

    override fun getPageTextLineBounds(pageIndex: Int): List<RectF> = getPageTextLayout(pageIndex).lineBounds()

    override fun getPageTextLayout(pageIndex: Int): PageTextLayout {
        // LruCache synchronizes its own reads and writes; keep hits out of the parser monitor.
        pageTextLayoutCache.get(pageIndex)?.let { return it }
        return synchronized(textLock) {
            pageTextLayoutCache.get(pageIndex)?.let { return@synchronized it }
            val file = openedFile ?: return@synchronized PageTextLayout("", emptyList())
            val layout = try {
                // One parser per document, with a finite decoded-stream budget even for glyph-free pages.
                val document = obtainTextDocument(file)
                if (pageIndex !in 0 until document.numberOfPages) {
                    return@synchronized PageTextLayout("", emptyList())
                }
                PdfPageTextExtractor(document.getPage(pageIndex), pageIndex).extract(document)
            } catch (e: Exception) {
                val failedDocument = textDocument
                textDocument = null
                try {
                    failedDocument?.close()
                } catch (_: Exception) {
                    Log.w(TAG, "Could not close failed PDF text parser")
                }
                // Parser exceptions can contain input operands; never send them to document logs.
                Log.w(TAG, "Could not read native text for page $pageIndex")
                PageTextLayout("", emptyList())
            }
            pageTextLayoutCache.put(pageIndex, layout)
            layout
        }
    }

    private fun obtainTextDocument(file: File): PDDocument =
        textDocument ?: PDDocument.load(
            file,
            MemoryUsageSetting.setupTempFileOnly(MAX_NATIVE_TEXT_SCRATCH_BYTES).setTempDir(textScratchDir)
        ).also { textDocument = it }

    override fun getOutline(): List<OutlineItem> {
        val file = openedFile ?: return emptyList()
        if (file.length() > MAX_EAGER_OUTLINE_BYTES && textDocument == null) {
            // Opening a large PDF just to inspect its outline can take several seconds.
            return syntheticOutline(openedPageCount)
        }
        return synchronized(textLock) {
        if (openedFile !== file) return@synchronized emptyList()
        val document = try {
            obtainTextDocument(file)
        } catch (e: Exception) {
            Log.w(TAG, "Could not read PDF outline")
            return emptyList()
        }

        val root = document.documentCatalog.documentOutline
        if (root != null) {
            var visited = 0
            fun readChildren(parent: PDOutlineNode, depth: Int): List<OutlineItem> {
                if (depth >= MAX_OUTLINE_DEPTH || visited >= MAX_OUTLINE_NODES) return emptyList()
                val result = mutableListOf<OutlineItem>()
                var item = parent.firstChild
                while (item != null && visited < MAX_OUTLINE_NODES) {
                    visited++
                    val children = readChildren(item, depth + 1)
                    val page = try { item.findDestinationPage(document)?.let { document.pages.indexOf(it) } ?: -1 }
                    catch (_: Exception) { -1 }
                    if (page >= 0 && page < document.numberOfPages) {
                        result += OutlineItem(item.title.orEmpty(), page, depth, children)
                    }
                    item = item.nextSibling
                }
                return result
            }
            val embedded = readChildren(root, 0)
            if (embedded.isNotEmpty()) return embedded
        }

        syntheticOutline(document.numberOfPages)
        }
    }

    private fun syntheticOutline(total: Int): List<OutlineItem> {
        if (total <= 0) return emptyList()
        val step = maxOf(1, total / 10)
        return (0 until total step step).map { index ->
            OutlineItem(title = "Capítulo ${(index / step) + 1}", page = index, level = 0)
        }
    }

    override fun search(query: String): List<SearchResult> = synchronized(textLock) {
        val file = openedFile?.takeIf { it.isFile && it.canRead() } ?: return emptyList()
        val normalizedQuery = normalizeWhitespace(query)
        if (normalizedQuery.isEmpty()) return emptyList()
        try {
            val document = obtainTextDocument(file)
            val stripper = PDFTextStripper()
            val results = ArrayList<SearchResult>(MAX_SEARCH_RESULTS)
            for (pageIndex in 0 until document.numberOfPages) {
                if (Thread.currentThread().isInterrupted) break
                stripper.startPage = pageIndex + 1
                stripper.endPage = pageIndex + 1
                val text = normalizeWhitespace(stripper.getText(document))
                var match = text.indexOf(normalizedQuery, ignoreCase = true)
                while (match >= 0 && results.size < MAX_SEARCH_RESULTS) {
                    val start = (match - 35).coerceAtLeast(0)
                    val end = (match + normalizedQuery.length + 35).coerceAtMost(text.length)
                    results += SearchResult(
                        pageIndex,
                        buildString {
                            if (start > 0) append('…')
                            append(text, start, end)
                            if (end < text.length) append('…')
                        }
                    )
                    if (Thread.currentThread().isInterrupted) break
                    match = text.indexOf(normalizedQuery, match + normalizedQuery.length, ignoreCase = true)
                }
                if (results.size >= MAX_SEARCH_RESULTS || Thread.currentThread().isInterrupted) break
            }
            results
        } catch (e: Exception) {
            Log.w(TAG, "Could not search PDF text")
            emptyList()
        }
    }

    private fun normalizeWhitespace(value: String): String = buildString(value.length) {
        var pendingSpace = false
        for (character in value) {
            if (character.isWhitespace()) {
                if (isNotEmpty()) pendingSpace = true
            } else {
                if (pendingSpace) append(' ')
                append(character)
                pendingSpace = false
            }
        }
    }

    override fun close() {
        // Release parser resources even while a PdfRenderer call owns rendererLock.
        synchronized(textLock) {
            closeTextResourcesLocked()
        }
        synchronized(rendererLock) {
            closeRendererResourcesLocked()
        }
    }

    private fun closeLocked() {
        closeTextResourcesLocked()
        closeRendererResourcesLocked()
    }

    private fun closeTextResourcesLocked() {
        try {
            textDocument?.close()
        } catch (e: Exception) {
            Log.w(TAG, "Error closing PDF text resources", e)
        } finally {
            textDocument = null
            pageTextLayoutCache.evictAll()
            openedFile = null
        }
    }

    private fun closeRendererResourcesLocked() {
        try {
            currentPage?.close()
        } catch (e: Exception) {
            Log.w(TAG, "Error closing current PDF page", e)
        } finally {
            currentPage = null
        }
        try {
            pdfRenderer?.close()
        } catch (e: Exception) {
            Log.w(TAG, "Error closing PdfRenderer", e)
        } finally {
            pdfRenderer = null
            openedPageCount = 0
        }
        try {
            pfd?.close()
        } catch (e: Exception) {
            Log.w(TAG, "Error closing PDF file descriptor", e)
        } finally {
            pfd = null
        }
        try {
            filterScratchBitmap?.recycle()
        } catch (e: Exception) {
            Log.w(TAG, "Error recycling PDF filter bitmap", e)
        } finally {
            filterScratchBitmap = null
            pageSizes.clear()
        }
    }
}
