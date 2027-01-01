package org.readera.openreadera.ui.reader

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.speech.tts.TextToSpeech
import android.util.Log
import android.util.LruCache
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.Mutex
import org.readera.openreadera.data.model.*
import org.readera.openreadera.data.model.Collection as BookCollection
import org.readera.openreadera.data.db.CollectionWithCount
import org.readera.openreadera.data.preferences.ReaderPreferences
import org.readera.openreadera.data.repository.BookRepository
import org.readera.openreadera.data.repository.DrawingStrokeSyncGate
import org.readera.openreadera.data.scanner.StorageScanner
import org.readera.openreadera.data.ai.AiAnnotation
import org.readera.openreadera.data.ai.AiDocument
import org.readera.openreadera.data.ai.AiOutlineEntry
import org.readera.openreadera.data.scanner.PageOcrRecognizer
import org.readera.openreadera.data.stats.ReadingStatsManager
import org.readera.openreadera.engine.*
import org.readera.openreadera.tts.NaturalTtsPlayer
import org.readera.openreadera.ui.reader.components.DrawingTool
import org.readera.openreadera.ui.reader.components.ReaderRenderCache
import org.readera.openreadera.ui.reader.components.ZoomTile
import org.readera.openreadera.ui.reader.components.ZoomTileGeometry
import org.readera.openreadera.ui.reader.components.ZoomTileSpec
import org.readera.openreadera.ui.reader.components.readerPrefetchPages
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.ceil
import kotlin.math.sqrt

data class ReaderPageTextState(
    val layout: PageTextLayout? = null,
    val status: String = "Preparando texto…",
    val isLoading: Boolean = true
)

data class ReaderUiState(
    val book: Book? = null,
    val currentPage: Int = 0,
    val totalPages: Int = 1,
    val estimatedMinutesRemaining: Int = 0,
    val isControlsVisible: Boolean = false,
    val currentPageBitmap: Bitmap? = null,
    val secondPageBitmap: Bitmap? = null,
    val zoomTile: ZoomTile? = null,
    val isLoadingPage: Boolean = false,
    val readingAnchorPage: Int? = null,
    val settings: ReaderSettings = ReaderSettings(),
    val outline: List<OutlineItem> = emptyList(),
    val bookmarks: List<Bookmark> = emptyList(),
    val quotes: List<Quote> = emptyList(),
    val strokes: List<DrawingStroke> = emptyList(),
    val activeInkPage: Int = 0,
    val removedInkStrokes: List<DrawingStroke> = emptyList(),
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val writingMode: Boolean = false,
    val textLayoutGeneration: Int = 0,
    val pageText: Map<Int, ReaderPageTextState> = emptyMap(),
    val currentDrawingTool: DrawingTool = DrawingTool.PEN,
    val currentStrokeColorHex: String = "#FACC15",
    val currentStrokeWidth: Float = 4f,
    val isTtsActive: Boolean = false,
    val isTtsPlaying: Boolean = false,
    val ttsSleepTimerMinutes: Int? = null,
    val ttsPage: Int = -1,
    val ttsWord: Int = -1,
    val ttsText: String = "",
    val searchResults: List<SearchResult> = emptyList(),
    val isSearching: Boolean = false,
    val error: String? = null
)

class ReaderViewModel(
    private val bookId: Long,
    private val repository: BookRepository,
    private val preferences: ReaderPreferences,
    private val engineManager: EngineManager,
    private val context: Context,
    private var requestedPage: Int = -1
) : ViewModel() {

    val allCollectionsWithCount: Flow<List<CollectionWithCount>> = repository.getCollectionsWithCount()
    val currentBookCollections: Flow<List<BookCollection>> = repository.getCollectionsForBook(bookId)

    private val _uiState = MutableStateFlow(
        ReaderUiState(
            currentDrawingTool = runCatching { DrawingTool.valueOf(preferences.drawingToolName()) }
                .getOrDefault(DrawingTool.PEN),
            currentStrokeColorHex = preferences.drawingColorHex(),
            currentStrokeWidth = preferences.drawingStrokeWidth().coerceIn(1f, 32f),
        )
    )
    val uiState: StateFlow<ReaderUiState> = _uiState.asStateFlow()

    val appThemeMode: StateFlow<AppThemeMode> = preferences.appThemeMode

    private var references: List<org.readera.openreadera.papers.PaperReference>? = null
    private val referencesMutex = Mutex()

    suspend fun downloadReference(reference: org.readera.openreadera.papers.PaperReference, progress: (Float) -> Unit): File {
        val client = org.readera.openreadera.papers.AcademicPapersClient(context)
        return client.downloadPaper(client.resolveReference(reference), progress).getOrThrow()
    }

    private suspend fun bibliography(): List<org.readera.openreadera.papers.PaperReference> =
        withContext(Dispatchers.IO) {
            referencesMutex.withLock {
                if (references == null) {
                    val currentEngine = engine ?: return@withLock emptyList()
                    val count = synchronized(currentEngine) { currentEngine.getPageCount() }
                    val pages = mutableListOf<Pair<Int, String>>()
                    var bytes = 0
                    // shortcut: index the final 80 pages / 1M characters; expand only when long-book references need it.
                    for (page in maxOf(0, count - 80) until count) {
                        currentCoroutineContext().ensureActive()
                        val text = synchronized(currentEngine) { PdfReferenceText.bibliographyText(currentEngine.getPageTextLayout(page)) }
                        bytes += text.length
                        if (bytes > 1_000_000) break
                        pages += page to text
                    }
                    references = org.readera.openreadera.papers.PdfReferences.parse(pages)
                }
                references.orEmpty()
            }
        }

    suspend fun findReferences(target: org.readera.openreadera.papers.CitationTarget): List<org.readera.openreadera.papers.PaperReference> =
        target.reference?.let { listOf(it) } ?: org.readera.openreadera.papers.PdfReferences.resolve(target, bibliography())

    private var engine: DocumentEngine? = null
    private var activeRenderJob: Job? = null
    private var prefetchJob: Job? = null
    private var zoomTileJob: Job? = null
    private data class ZoomTileRequest(
        val page: Int,
        val scale: Float,
        val spec: ZoomTileSpec,
        val options: RenderOptions
    )
    @Volatile private var pendingZoomRequest: ZoomTileRequest? = null
    private var progressDebounceJob: Job? = null
    private var renderOptionsJob: Job? = null
    private var searchJob: Job? = null
    private var ttsStartJob: Job? = null
    private var searchGeneration = 0
    private val persistentScope = kotlinx.coroutines.CoroutineScope(Dispatchers.IO + kotlinx.coroutines.SupervisorJob())
    private val drawingMutationLock = Any()
    private var lastDrawingMutation: Job? = null
    private val redoStack = java.util.concurrent.ConcurrentLinkedDeque<DrawingStroke>()
    private var navigationDirection = 1
    private val renderCache = ReaderRenderCache((Runtime.getRuntime().maxMemory() / 3)
        .coerceIn(48L * 1024 * 1024, 256L * 1024 * 1024).toInt())
    private var lastPdfRenderMs: Long? = null

    private val ttsSleepTimer = TtsSleepTimer(viewModelScope, ::stopTts)
    // Filled on the existing IO render path, never by Compose. Bitmap rounding is not page geometry.
    private val pageAspectRatios = ConcurrentHashMap<Int, Float>()
    private val pageTextCache = object : LruCache<Int, ReaderPageTextState>(2 * 1024 * 1024) {
        override fun sizeOf(key: Int, value: ReaderPageTextState): Int =
            ((value.layout?.text?.length ?: 0) * 2 + (value.layout?.words?.size ?: 0) * 64 + 128)
    }
    private val pageTextJobs = mutableMapOf<Int, Job>()
    private var requestedTextPages: Set<Int> = emptySet()
    private val ocrMutex = Mutex()
    private val ocrDelegate = lazy { PageOcrRecognizer() }

    private fun invalidatePageText() {
        references = null
        pageTextJobs.values.forEach(Job::cancel)
        pageTextJobs.clear()
        pageTextCache.evictAll()
        _uiState.update { it.copy(textLayoutGeneration = it.textLayoutGeneration + 1, pageText = emptyMap()) }
    }

    /** Visible pages only; neither display bitmaps nor zoom are recognition cache keys. */
    fun requestPageText(pages: Set<Int>) {
        val docEngine = engine ?: return
        requestedTextPages = pages.filter { it in 0 until _uiState.value.totalPages }.toSet()
        val obsolete = pageTextJobs.keys - requestedTextPages
        obsolete.forEach { pageTextJobs.remove(it)?.cancel() }
        _uiState.update { it.copy(pageText = it.pageText.filterKeys(requestedTextPages::contains)) }
        for (page in requestedTextPages) {
            val cached = pageTextCache.get(page)
            if (cached != null) {
                _uiState.update { it.copy(pageText = it.pageText + (page to cached)) }
                continue
            }
            if (pageTextJobs.containsKey(page)) continue
            val generation = _uiState.value.textLayoutGeneration
            val options = createRenderOptions(_uiState.value.settings).copy(
                nightMode = false, oledMode = false, twilightMode = false, consoleMode = false)
            _uiState.update { it.copy(pageText = it.pageText + (page to ReaderPageTextState())) }
            pageTextJobs[page] = viewModelScope.launch {
                var native: PageTextLayout? = null
                try {
                    delay(180)
                    val extracted = withContext(Dispatchers.IO) {
                        if (docEngine is AndroidPdfEngine) docEngine.getPageTextLayout(page)
                        else synchronized(docEngine) { docEngine.getPageTextLayout(page) }
                    }
                    native = extracted
                    val layout = if (extracted.text.isNotBlank() && extracted.words.isNotEmpty()) extracted else {
                        if (engine === docEngine && generation == _uiState.value.textLayoutGeneration &&
                            page in requestedTextPages) {
                            _uiState.update { it.copy(pageText = it.pageText +
                                (page to ReaderPageTextState(status = "Reconociendo texto en el dispositivo…"))) }
                        }
                        val recognized = withContext(Dispatchers.IO) {
                            ocrMutex.withLock {
                                currentCoroutineContext().ensureActive()
                                val bitmap = renderPageForOcr(page, docEngine, options, currentCoroutineContext())
                                try { ocrDelegate.value.recognize(bitmap) } finally { bitmap.recycle() }
                            }
                        }
                        if (recognized.text.isBlank() && extracted.text.isNotBlank()) extracted else recognized
                    }
                    currentCoroutineContext().ensureActive()
                    val linkedLayout = if (_uiState.value.book?.format?.equals("PDF", true) == true &&
                        layout.source == PageTextSource.NATIVE) withContext(Dispatchers.IO) {
                        PdfReferenceText.withReferences(layout, page, bibliography())
                    } else layout
                    val resolved = ReaderPageTextState(linkedLayout, when {
                        layout.text.isBlank() -> "No se detectó texto en esta página"
                        layout.words.isEmpty() -> "Texto disponible; no se pudo localizar para resaltar"
                        layout.source == PageTextSource.OCR -> "Texto reconocido · OCR local"
                        else -> "Texto del documento disponible"
                    }, isLoading = false)
                    publishPageText(page, generation, docEngine, resolved)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    publishPageText(page, generation, docEngine, ReaderPageTextState(
                        layout = native?.takeIf { it.text.isNotBlank() },
                        status = "No se pudo reconocer el texto de esta página", isLoading = false))
                } finally {
                    if (pageTextJobs[page] === currentCoroutineContext()[Job]) pageTextJobs.remove(page)
                }
            }
        }
    }

    private fun publishPageText(page: Int, generation: Int, docEngine: DocumentEngine, value: ReaderPageTextState) {
        if (engine !== docEngine || generation != _uiState.value.textLayoutGeneration) return
        pageTextCache.put(page, value)
        if (page in requestedTextPages) _uiState.update { it.copy(pageText = it.pageText + (page to value)) }
    }

    private fun renderPageForOcr(
        page: Int, docEngine: DocumentEngine, options: RenderOptions, renderContext: kotlin.coroutines.CoroutineContext
    ): Bitmap {
        val render = {
                renderContext.ensureActive()
                val size = docEngine.getPageSize(page)
                require(size.width.isFinite() && size.height.isFinite() && size.width > 0f && size.height > 0f)
                val scale = minOf(2400f / maxOf(size.width, size.height),
                    sqrt(4_000_000.0 / (size.width.toDouble() * size.height)).toFloat())
                val bitmap = Bitmap.createBitmap((size.width * scale).toInt().coerceAtLeast(1),
                    (size.height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                try {
                    bitmap.eraseColor(android.graphics.Color.WHITE)
                    check(docEngine.renderPage(page, bitmap, options)) { "Page render failed" }
                    renderContext.ensureActive()
                    bitmap
                } catch (failure: Throwable) {
                    bitmap.recycle()
                    throw failure
                }
        }
        return if (docEngine is AndroidPdfEngine) render() else synchronized(docEngine, render)
    }

    private fun invalidateRenderedPages() {
        activeRenderJob?.cancel()
        prefetchJob?.cancel()
        zoomTileJob?.cancel()
        pendingZoomRequest = null
        renderCache.clear()
        if (_uiState.value.zoomTile != null) {
            _uiState.update { it.copy(zoomTile = null) }
        }
    }
    private val statsManager by lazy { ReadingStatsManager(context) }
    private val countedPagesThisSession = mutableSetOf<Int>()
    private var lastPageEnteredAtMs: Long = android.os.SystemClock.elapsedRealtime()
    private val driveSyncManager by lazy { org.readera.openreadera.sync.GoogleDriveSyncManager(context) }
    private val readingSession = org.readera.openreadera.data.stats.ReadingSession(
        android.os.SystemClock::elapsedRealtime,
        { elapsed, pages -> statsManager.recordReadingTime(elapsed, pages, _uiState.value.book?.format.orEmpty()) }
    )
    private var readingClockJob: Job? = null

    private val naturalTtsPlayerDelegate: Lazy<NaturalTtsPlayer> = lazy {
        NaturalTtsPlayer(
            context = context,
            onSentenceChanged = { _, sentence ->
                _uiState.update { it.copy(ttsText = sentence) }
            },
            onStateChanged = { isPlaying ->
                val active = naturalTtsPlayer.isActiveForPlayback
                if (!active) ttsSleepTimer.cancel()
                _uiState.update {
                    it.copy(
                        isTtsPlaying = isPlaying,
                        isTtsActive = active,
                        ttsWord = if (active) it.ttsWord else -1,
                        ttsSleepTimerMinutes = if (active) it.ttsSleepTimerMinutes else null
                    )
                }
            },
            onError = { message -> _uiState.update { it.copy(error = message) } },
            initialSpeechRate = preferences.ttsSpeechRate.value,
            initialOnlineTtsEnabled = preferences.useNeuralTtsOnline.value,
            initialVoice = preferences.phononVoice.value,
            onWord = { offset ->
                if (fragmentOffset >= 0) _uiState.update { it.copy(ttsWord = fragmentOffset + offset) }
            },
            onPageEnd = {
                val more = spokenPage < finalPage
                if (more) {
                    _uiState.update { it.copy(ttsWord = -1) }
                    narratePage(spokenPage + 1, null, true)
                }
                more
            }
        )
    }
    private val naturalTtsPlayer: NaturalTtsPlayer by naturalTtsPlayerDelegate

    fun setReadingActive(active: Boolean) {
        if (active) {
            lastPageEnteredAtMs = android.os.SystemClock.elapsedRealtime()
            readingSession.resume()
            if (readingClockJob?.isActive != true) readingClockJob = viewModelScope.launch {
                while (true) { delay(30_000); readingSession.flush() }
            }
        } else {
            readingClockJob?.cancel()
            readingClockJob = null
            readingSession.pause()
        }
    }

    fun onReadingInteraction() {
        readingSession.activity()
    }

    private fun calculateEstimatedTimeRemaining(currentPage: Int, totalPages: Int): Int {
        val remainingPages = maxOf(0, totalPages - currentPage - 1)
        if (remainingPages == 0) return 0
        val format = _uiState.value.book?.format.orEmpty()
        val secondsPerPage = statsManager.getSecondsPerPage(format)
        return maxOf(1, kotlin.math.ceil((remainingPages * secondsPerPage) / 60f).toInt())
    }

    fun toggleBionicReading() {
        val current = _uiState.value.settings.bionicReading
        preferences.updateBionicReading(!current)
    }

    private var isSystemDark: Boolean = run {
        val uiMode = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        uiMode == Configuration.UI_MODE_NIGHT_YES
    }

    fun setSystemDark(isDark: Boolean) {
        if (isSystemDark != isDark) {
            isSystemDark = isDark
            if (_uiState.value.settings.theme == ReaderColorTheme.SYSTEM) {
                applyThemeAndRerender()
            }
        }
    }

    private fun getEffectiveTheme(theme: ReaderColorTheme): ReaderColorTheme {
        return if (theme == ReaderColorTheme.SYSTEM) {
            val appMode = preferences.appThemeMode.value
            if (appMode == AppThemeMode.OLED) {
                ReaderColorTheme.OLED
            } else if (isSystemDark) {
                ReaderColorTheme.NIGHT
            } else {
                ReaderColorTheme.DAY
            }
        } else {
            theme
        }
    }

    private var viewportWidth: Int = 0
    private var viewportHeight: Int = 0
    private var currentTargetAspectRatio: Float = 0f
    private var windowedMode: Boolean = false
    private var presentationMode: Boolean = false

    private fun effectiveViewMode(settings: ReaderSettings = _uiState.value.settings): ReaderViewMode {
        return if (windowedMode || presentationMode) ReaderViewMode.PAGED else settings.viewMode
    }

    private fun isDoublePageMode(settings: ReaderSettings = _uiState.value.settings): Boolean {
        return effectiveViewMode(settings) == ReaderViewMode.DOUBLE_PAGE
    }

    fun setWindowedMode(enabled: Boolean) {
        if (windowedMode == enabled) return
        windowedMode = enabled
        invalidateRenderedPages()
        if (engine !is AndroidPdfEngine) {
            currentTargetAspectRatio = 0f
            recalculateAspectRatioAndRepaginateIfNeeded()
        } else {
            renderCurrentPage()
        }
    }
    fun setPresentationMode(enabled: Boolean) {
        if (enabled && _uiState.value.book?.format?.equals("PDF", ignoreCase = true) != true) return
        presentationMode = enabled
        invalidateRenderedPages()
        if (engine !is AndroidPdfEngine) {
            currentTargetAspectRatio = 0f
            recalculateAspectRatioAndRepaginateIfNeeded()
        } else {
            renderCurrentPage()
        }
    }

    fun setViewportDimensions(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        if (viewportWidth == width && viewportHeight == height) return
        viewportWidth = width
        viewportHeight = height
        if (engine is AndroidPdfEngine || engine is CbzEngine) {
            invalidateRenderedPages()
            renderCurrentPage()
            return
        }
        recalculateAspectRatioAndRepaginateIfNeeded()
    }

    fun setZoomScale(scale: Float) {
        updateZoomViewport(scale = scale, panOffsetX = 0f, panOffsetY = 0f)
    }

    fun updateZoomViewport(
        scale: Float,
        panOffsetX: Float,
        panOffsetY: Float,
        width: Int = viewportWidth,
        height: Int = viewportHeight
    ) {
        val docEngine = engine
        val state = _uiState.value
        val clampedScale = scale.coerceIn(1f, ZoomTileGeometry.MAX_ZOOM)
        val supportsRegion = docEngine != null
        if (!supportsRegion || clampedScale < ZoomTileGeometry.MIN_TILE_ZOOM || isDoublePageMode(state.settings)) {
            zoomTileJob?.cancel()
            pendingZoomRequest = null
            if (state.zoomTile != null) _uiState.update { it.copy(zoomTile = null) }
            return
        }
        val page = state.currentPage
        val aspect = getPageAspectRatio(page).takeIf { it > 0f }
            ?: state.currentPageBitmap?.let { it.width.toFloat() / it.height.coerceAtLeast(1) }
            ?: return
        val spec = ZoomTileGeometry.computeTileSpec(
            viewportWidth = width,
            viewportHeight = height,
            pageAspectRatio = aspect,
            zoomScale = clampedScale,
            panOffsetX = panOffsetX,
            panOffsetY = panOffsetY
        ) ?: return
        state.zoomTile?.let { existing ->
            if (ZoomTileGeometry.tileCovers(existing, page, clampedScale, spec)) return
        }
        val options = createRenderOptions(state.settings)
        val request = ZoomTileRequest(page, clampedScale, spec, options)
        pendingZoomRequest = request
        if (zoomTileJob?.isActive == true) {
            // Let the in-flight render finish so the page sharpens progressively during pinch/pan;
            // the worker loop will immediately pick up this latest request next.
            return
        }
        zoomTileJob = viewModelScope.launch {
            while (true) {
                val next = pendingZoomRequest ?: break
                pendingZoomRequest = null
                val currentEngine = engine ?: break
                val currentState = _uiState.value
                if (next.page != currentState.currentPage) continue
                currentState.zoomTile?.let { existing ->
                    if (ZoomTileGeometry.tileCovers(existing, next.page, next.scale, next.spec)) {
                        continue
                    }
                }
                val bitmap = withContext(Dispatchers.IO) {
                    val renderContext = currentCoroutineContext()
                    var allocated: Bitmap? = null
                    try {
                        renderContext.ensureActive()
                        val tileBitmap = Bitmap.createBitmap(
                            next.spec.bitmapWidth,
                            next.spec.bitmapHeight,
                            Bitmap.Config.ARGB_8888
                        ).apply { density = 480 }
                        allocated = tileBitmap
                        val regionOptions = if (currentEngine is AndroidPdfEngine) next.options.copy(
                            zoom = next.scale,
                            nightMode = false,
                            oledMode = false,
                            twilightMode = false,
                            consoleMode = false
                        ) else next.options.copy(zoom = next.scale)
                        val ok = currentEngine.renderPageRegion(next.page, next.spec.renderRegion, tileBitmap, regionOptions)
                        renderContext.ensureActive()
                        if (ok) tileBitmap else {
                            tileBitmap.recycle()
                            null
                        }
                    } catch (cancelled: CancellationException) {
                        allocated?.recycle()
                        throw cancelled
                    } catch (e: Exception) {
                        allocated?.recycle()
                        Log.w(TAG, "Error rendering zoom tile for page ${next.page}", e)
                        null
                    }
                } ?: continue
                if (engine === currentEngine && _uiState.value.currentPage == next.page) {
                    _uiState.update {
                        it.copy(zoomTile = ZoomTile(next.page, next.spec.renderRegion, next.scale, bitmap))
                    }
                } else {
                    bitmap.recycle()
                }
            }
        }
    }

    private fun getTargetAspectRatioForMode(viewMode: ReaderViewMode, width: Int, height: Int): Float {
        if (width <= 0 || height <= 0) return 1600f / 1200f
        return when (viewMode) {
            ReaderViewMode.DOUBLE_PAGE -> (height.toFloat() * 2f) / width.toFloat()
            ReaderViewMode.VERTICAL_SCROLL -> 1.4f
            else -> height.toFloat() / width.toFloat()
        }
    }

    private fun getCurrentProgressRatio(): Float {
        val oldTotal = _uiState.value.totalPages
        val oldPage = _uiState.value.currentPage
        if (oldTotal > 1 && oldPage > 0) {
            return (oldPage.toFloat() / (oldTotal - 1)).coerceIn(0f, 1f)
        }
        val b = _uiState.value.book
        if (b != null) {
            if (b.totalPages > 1 && b.currentPage > 0) {
                return (b.currentPage.toFloat() / (b.totalPages - 1)).coerceIn(0f, 1f)
            }
            if (b.progressPercent > 0f) {
                return (b.progressPercent / 100f).coerceIn(0f, 1f)
            }
        }
        return 0f
    }

    private fun recalculateAspectRatioAndRepaginateIfNeeded() {
        if (viewportWidth <= 0 || viewportHeight <= 0) return
        // PDF and comic dimensions belong to the document, not reflow aspect ratio.
        if (engine is AndroidPdfEngine || engine is CbzEngine) return
        val newRatio = getTargetAspectRatioForMode(effectiveViewMode(), viewportWidth, viewportHeight)
        if (kotlin.math.abs(newRatio - currentTargetAspectRatio) > 0.02f) {
            currentTargetAspectRatio = newRatio
            val currentEngine = engine
            if (currentEngine != null) {
                applyOptionsAndRender(currentEngine)
            }
        }
    }

    private fun createRenderOptions(settings: ReaderSettings): RenderOptions {
        val effective = getEffectiveTheme(settings.theme)
        return RenderOptions(
            nightMode = effective == ReaderColorTheme.NIGHT,
            oledMode = effective == ReaderColorTheme.OLED,
            twilightMode = effective == ReaderColorTheme.SEPIA,
            fontSizeSp = settings.fontSizeSp,
            fontFamily = settings.fontFamily,
            lineSpacing = settings.lineSpacing,
            marginHorizontalDp = settings.marginHorizontalDp,
            bionicReading = settings.bionicReading,
            fontBold = settings.fontBold,
            targetAspectRatio = currentTargetAspectRatio
        )
    }

    private fun applyThemeAndRerender() {
        val currentEngine = engine ?: return
        if (currentEngine is AndroidPdfEngine) {
            return
        } else {
            applyOptionsAndRender(currentEngine)
        }
    }

    private fun applyOptionsAndRender(currentEngine: DocumentEngine) {
        renderOptionsJob?.cancel()
        invalidateRenderedPages()
        val options = createRenderOptions(_uiState.value.settings)
        renderOptionsJob = viewModelScope.launch {
            try {
                _uiState.update { it.copy(isLoadingPage = true, error = null) }
                val (count, outline) = withContext(Dispatchers.IO) {
                    val optionsContext = currentCoroutineContext()
                    synchronized(currentEngine) {
                        optionsContext.ensureActive()
                        currentEngine.applyOptions(options).coerceAtLeast(1) to currentEngine.getOutline().toList()
                    }
                }
                // Navigation while reflow was running still uses the previous page count.
                val oldPage = _uiState.value.currentPage
                val progress = getCurrentProgressRatio()
                val page = if (progress > 0f) (progress * (count - 1)).toInt().coerceIn(0, count - 1)
                    else oldPage.coerceIn(0, count - 1)
                invalidatePageText()
                pageAspectRatios.clear()
                _uiState.update {
                    it.copy(totalPages = count, currentPage = page, outline = outline,
                        activeInkPage = if (oldPage == page) it.activeInkPage else page,
                        currentPageBitmap = if (oldPage == page) it.currentPageBitmap else null,
                        secondPageBitmap = if (oldPage == page) it.secondPageBitmap else null,
                        estimatedMinutesRemaining = calculateEstimatedTimeRemaining(page, count)).withInkActions()
                }
                renderOptionsJob = null
                renderCurrentPage()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w(TAG, "Unable to apply reader options", error)
                _uiState.update { it.copy(isLoadingPage = false, error = "No se pudo actualizar la configuración de lectura") }
            } finally {
                if (renderOptionsJob === currentCoroutineContext()[Job]) renderOptionsJob = null
            }
        }
    }

    companion object {
        private const val TAG = "ReaderViewModel"
        private const val MAX_PDF_PAGE_PIXELS = 16L * 1024 * 1024
    }

    init {
        loadBookAndOpen()
        observePreferences()
        observeAppTheme()
        observeTtsSettings()
        observeBookmarks()
        observeQuotes()
        observeStrokes()
        observeHardwareEvents()
    }

    private fun observeAppTheme() {
        viewModelScope.launch {
            preferences.appThemeMode.collect {
                if (_uiState.value.settings.theme == ReaderColorTheme.SYSTEM) {
                    applyThemeAndRerender()
                }
            }
        }
    }

    private fun observeTtsSettings() {
        viewModelScope.launch {
            preferences.phononVoice.collect {
                if (naturalTtsPlayerDelegate.isInitialized()) naturalTtsPlayer.setVoice(it)
            }
        }
        viewModelScope.launch {
            preferences.ttsSpeechRate.collect { rate ->
                if (naturalTtsPlayerDelegate.isInitialized()) {
                    naturalTtsPlayer.setSpeechRate(rate)
                }
            }
        }
        viewModelScope.launch {
            preferences.useNeuralTtsOnline.collect { enabled ->
                if (naturalTtsPlayerDelegate.isInitialized()) {
                    naturalTtsPlayer.setOnlineTtsEnabled(enabled)
                }
            }
        }
    }

    private fun loadBookAndOpen() {
        viewModelScope.launch {
            repository.markAsReading(bookId)
            val book = repository.getBookByIdSync(bookId)
            if (book == null) {
                _uiState.update { it.copy(error = "No se ha encontrado el libro") }
                return@launch
            }

            _uiState.update { it.copy(book = book, currentPage = book.currentPage, isLoadingPage = true) }

            withContext(Dispatchers.IO) {
                var docEngine: DocumentEngine? = null
                try {
                    val activeEngine = engineManager.getEngineForDocument(book.filePath)
                    docEngine = activeEngine
                    val opened = try {
                        activeEngine.open(book.filePath)
                    } catch (openError: Exception) {
                        if (openError is CancellationException) throw openError
                        Log.w(TAG, "Error opening ${activeEngine::class.simpleName}", openError)
                        false
                    }

                    if (!opened) {
                        val unsupported = activeEngine.engineName.takeIf {
                            it.startsWith("Formato no compatible")
                        }
                        try {
                            activeEngine.close()
                        } catch (_: Exception) {
                        }
                        docEngine = null
                        _uiState.update {
                            it.copy(
                                isLoadingPage = false,
                                error = unsupported ?: "No se pudo abrir ${book.format}: archivo dañado o formato incompatible"
                            )
                        }
                        return@withContext
                    }

                    if (currentTargetAspectRatio > 0.2f) {
                        val options = createRenderOptions(_uiState.value.settings)
                        activeEngine.applyOptions(options)
                    }
                    val count = maxOf(1, activeEngine.getPageCount())
                    val outline = activeEngine.getOutline().toList()

                    val targetPage = if (requestedPage >= 0) {
                        requestedPage.coerceIn(0, count - 1).also { requestedPage = -1 }
                    } else if (activeEngine is AndroidPdfEngine) {
                        book.currentPage.coerceIn(0, count - 1)
                    } else if (book.totalPages > 1 && count > 1 && book.currentPage > 0) {
                        val ratio = (book.currentPage.toFloat() / (book.totalPages - 1)).coerceIn(0f, 1f)
                        (ratio * (count - 1)).toInt().coerceIn(0, count - 1)
                    } else if (book.progressPercent > 0f && count > 1) {
                        ((book.progressPercent / 100f) * (count - 1)).toInt().coerceIn(0, count - 1)
                    } else {
                        book.currentPage.coerceIn(0, count - 1)
                    }

                    val remaining = calculateEstimatedTimeRemaining(targetPage, count)
                    withContext(Dispatchers.Main.immediate) {
                        engine = activeEngine
                        _uiState.update {
                            it.copy(
                                totalPages = count,
                                currentPage = targetPage,
                                outline = outline,
                                estimatedMinutesRemaining = remaining
                            )
                        }
                        renderCurrentPage()
                    }
                    docEngine = null
                } catch (e: Exception) {
                    if (engine === docEngine) engine = null
                    try {
                        docEngine?.close()
                    } catch (_: Exception) {
                    }
                    if (e is CancellationException) throw e
                    Log.e(TAG, "Error initializing reader engine", e)
                    _uiState.update {
                        it.copy(isLoadingPage = false, error = e.message ?: "No se pudo abrir ${book.format}")
                    }
                }
            }
        }
    }

    private fun observePreferences() {
        viewModelScope.launch {
            preferences.settings.collect { settings ->
                val previousSettings = _uiState.value.settings
                val prevViewMode = previousSettings.viewMode
                _uiState.update {
                    it.copy(settings = settings,
                        activeInkPage = if (prevViewMode != settings.viewMode) it.currentPage else it.activeInkPage)
                        .withInkActions()
                }
                if (prevViewMode != settings.viewMode && viewportWidth > 0 && viewportHeight > 0) {
                    currentTargetAspectRatio = getTargetAspectRatioForMode(effectiveViewMode(settings), viewportWidth, viewportHeight)
                }
                val currentEngine = engine
                if (currentEngine is AndroidPdfEngine) {
                    val sameColors = getEffectiveTheme(previousSettings.theme) == getEffectiveTheme(settings.theme)
                    val samePageWidth = isDoublePageMode(previousSettings) == isDoublePageMode(settings)
                    // Brightness, font, spacing and margins do not change PDF pixels.
                    if (sameColors && samePageWidth) return@collect
                    invalidateRenderedPages()
                    renderCurrentPage()
                    return@collect
                }
                val samePixels = createRenderOptions(previousSettings) == createRenderOptions(settings)
                if (samePixels && prevViewMode == settings.viewMode) return@collect
                if (currentEngine != null) applyOptionsAndRender(currentEngine)
                else invalidateRenderedPages()
            }
        }
    }

    private fun observeBookmarks() {
        viewModelScope.launch {
            repository.getBookmarksForBook(bookId).collect { bookmarks ->
                _uiState.update { it.copy(bookmarks = bookmarks) }
            }
        }
    }

    private fun observeQuotes() {
        viewModelScope.launch {
            repository.getQuotesForBook(bookId).collect { quotes ->
                _uiState.update { it.copy(quotes = quotes) }
            }
        }
    }


    private fun isStrokeOnPage(stroke: DrawingStroke, page: Int): Boolean {
        val range = engine?.getPageTextRange(page)
        val anchor = stroke.pageAnchor()
        return if (anchor != null && range != null) range.contains(anchor) else stroke.page == page
    }

    private fun strokesOnPage(strokes: Iterable<DrawingStroke>, page: Int): List<DrawingStroke> =
        strokes.filter { isStrokeOnPage(it, page) }

    fun strokesForPage(page: Int): List<DrawingStroke> =
        strokesOnPage(_uiState.value.strokes, page)

    fun strokesForRemovedPage(page: Int): List<DrawingStroke> =
        strokesOnPage(_uiState.value.removedInkStrokes, page)

    private fun actionPage(state: ReaderUiState): Int =
        if (state.activeInkPage == state.currentPage ||
            (effectiveViewMode(state.settings) == ReaderViewMode.VERTICAL_SCROLL &&
                state.activeInkPage in 0 until state.totalPages) ||
            (isDoublePageMode(state.settings) && state.secondPageBitmap != null &&
                state.activeInkPage == state.currentPage + 1)) state.activeInkPage else state.currentPage

    private fun ReaderUiState.withInkActions(strokes: List<DrawingStroke> = this.strokes): ReaderUiState {
        val page = actionPage(this)
        return copy(strokes = strokes, activeInkPage = page,
            removedInkStrokes = removedInkStrokes.filter {
                isStrokeOnPage(it, page) ||
                    isStrokeOnPage(it, currentPage) || (isDoublePageMode(settings) &&
                    secondPageBitmap != null && isStrokeOnPage(it, currentPage + 1))
            },
            canUndo = strokesOnPage(strokes, page).isNotEmpty(),
            canRedo = strokesOnPage(redoStack, page).isNotEmpty())
    }

    fun setActiveInkPage(page: Int) {
        _uiState.update { state -> state.copy(activeInkPage = page).withInkActions() }
    }

    fun acknowledgeRemovedInkStrokes(removed: List<DrawingStroke>) {
        val ids = removed.mapTo(HashSet()) { it.id }
        _uiState.update { state -> state.copy(removedInkStrokes = state.removedInkStrokes.filterNot { it.id in ids }) }
    }

    private suspend fun refreshInkState(removed: List<DrawingStroke> = emptyList(), restoredId: Long? = null) {
        val saved = repository.getStrokesForBook(bookId).first()
        _uiState.update {
            it.copy(removedInkStrokes = (it.removedInkStrokes + removed).filterNot { stroke ->
                stroke.id == restoredId
            }).withInkActions(saved)
        }
    }

    private fun observeStrokes() {
        viewModelScope.launch {
            repository.getStrokesForBook(bookId).collect {
                // A queued mutation may have overtaken this Flow emission. Read the database
                // under the same gate, rather than publishing an older snapshot over its result.
                DrawingStrokeSyncGate.mutex.withLock { refreshInkState() }
            }
        }
    }

    private fun observeHardwareEvents() {
        viewModelScope.launch {
            ReaderEventBus.events.collect { event ->
                if (ReaderEventBus.activeReader.let { it != null && it !== this@ReaderViewModel }) return@collect
                if (event.isStylus && _uiState.value.writingMode) return@collect
                when (event.event) {
                    ReaderHardwareEvent.PAGE_NEXT -> nextPage()
                    ReaderHardwareEvent.PAGE_PREVIOUS -> previousPage()
                }
            }
        }
    }

    fun toggleControls() {
        _uiState.update { it.copy(isControlsVisible = !it.isControlsVisible) }
    }

    fun setWritingMode(enabled: Boolean) {
        _uiState.update { it.copy(writingMode = enabled) }
    }

    fun nextPage() {
        val state = _uiState.value
        val step = if (isDoublePageMode(state.settings)) 2 else 1
        if (state.currentPage + step < state.totalPages) {
            goToPage(state.currentPage + step)
        } else if (state.currentPage < state.totalPages - 1) {
            goToPage(state.totalPages - 1)
        }
    }

    fun previousPage() {
        val state = _uiState.value
        val step = if (isDoublePageMode(state.settings)) 2 else 1
        if (state.currentPage - step >= 0) {
            goToPage(state.currentPage - step)
        } else if (state.currentPage > 0) {
            goToPage(0)
        }
    }

    fun goToPage(page: Int) {
        val total = _uiState.value.totalPages
        val validPage = page.coerceIn(0, maxOf(0, total - 1))
        val currentState = _uiState.value
        readingSession.activity()
        val isDouble = isDoublePageMode(currentState.settings)

        if (validPage == currentState.currentPage && currentState.currentPageBitmap != null) return
        if (validPage != currentState.currentPage) {
            navigationDirection = if (validPage > currentState.currentPage) 1 else -1
        }

        val nowMs = android.os.SystemClock.elapsedRealtime()
        val dwellMs = nowMs - lastPageEnteredAtMs
        lastPageEnteredAtMs = nowMs
        val maxStep = if (isDoublePageMode(currentState.settings)) 2 else 1
        val delta = validPage - currentState.currentPage
        val pagesReadIncrement = if (dwellMs >= 2_000L && delta in 1..maxStep) {
            ((currentState.currentPage + 1)..validPage).count { countedPagesThisSession.add(it) }
        } else {
            0
        }
        readingSession.flush(pages = pagesReadIncrement)
        val remainingMin = calculateEstimatedTimeRemaining(validPage, total)

        // Set or keep reading anchor point ("Punto de lectura original") for visual checkpoint
        val anchor = currentState.readingAnchorPage ?: currentState.currentPage

        // 1. Cancel previous in-flight jobs immediately so rapid taps never queue or stall
        activeRenderJob?.cancel()
        prefetchJob?.cancel()
        zoomTileJob?.cancel()

        // 2. Check Tier 1 (High-Res Cache) for instantaneous 0ms crisp display
        val highFirst = renderCache.get(validPage)
        val highSecond = if (isDouble && validPage + 1 < total) renderCache.get(validPage + 1) else null
        val isFullHighHit = highFirst != null && (!isDouble || validPage + 1 >= total || highSecond != null)

        if (isFullHighHit) {
            _uiState.update {
                it.copy(
                    currentPage = validPage,
                    activeInkPage = validPage,
                    currentPageBitmap = highFirst,
                    secondPageBitmap = highSecond,
                    zoomTile = null,
                    isLoadingPage = false,
                    error = null,
                    readingAnchorPage = anchor,
                    estimatedMinutesRemaining = remainingMin,
                    canUndo = strokesOnPage(it.strokes, validPage).isNotEmpty(),
                    canRedo = strokesOnPage(redoStack, validPage).isNotEmpty()
                ).withInkActions()
            }
            saveProgressNow(validPage)
            schedulePrefetch(validPage)
            return
        }

        // 3. Check Tier 2 (Preview / Puntos Cache - "páginas no cargadas por completo")
        val prevFirst = highFirst ?: renderCache.get(validPage, preview = true)
        val prevSecond = if (isDouble && validPage + 1 < total) (highSecond ?: renderCache.get(validPage + 1, preview = true)) else null
        val hasPreview = prevFirst != null && (!isDouble || validPage + 1 >= total || prevSecond != null)

        if (hasPreview) {
            _uiState.update {
                it.copy(
                    currentPage = validPage,
                    activeInkPage = validPage,
                    currentPageBitmap = prevFirst,
                    secondPageBitmap = prevSecond,
                    zoomTile = null,
                    isLoadingPage = false,
                    error = null,
                    readingAnchorPage = anchor,
                    estimatedMinutesRemaining = remainingMin,
                    canUndo = strokesOnPage(it.strokes, validPage).isNotEmpty(),
                    canRedo = strokesOnPage(redoStack, validPage).isNotEmpty()
                ).withInkActions()
            }
            saveProgressNow(validPage)
            renderCurrentPageWithFastPreview(validPage)
            return
        }

        // 4. Cache miss on both tiers (e.g. huge jump on slider)
        // Drop the old page immediately: its pixels and ink must not be labeled as the new page.
        _uiState.update {
            it.copy(
                currentPage = validPage,
                activeInkPage = validPage,
                currentPageBitmap = null,
                secondPageBitmap = null,
                zoomTile = null,
                error = null,
                isLoadingPage = true,
                readingAnchorPage = anchor,
                estimatedMinutesRemaining = remainingMin,
                canUndo = strokesOnPage(it.strokes, validPage).isNotEmpty(),
                canRedo = strokesOnPage(redoStack, validPage).isNotEmpty()
            ).withInkActions()
        }
        saveProgressNow(validPage)
        renderCurrentPageWithFastPreview(validPage)
    }

    fun resetReadingAnchor() {
        _uiState.update { it.copy(readingAnchorPage = null) }
    }

    private val progressQueue = kotlinx.coroutines.channels.Channel<suspend () -> Unit>(
        kotlinx.coroutines.channels.Channel.CONFLATED
    )
    private val progressWriter = persistentScope.launch {
        for (write in progressQueue) write()
    }

    fun saveProgressNow(page: Int = _uiState.value.currentPage, immediate: Boolean = false) {
        val total = _uiState.value.totalPages
        val book = _uiState.value.book
        val bookTotal = book?.totalPages ?: 1

        // If totalPages is not initialized (> 1) and page is 0, but book previously had saved progress,
        // do not accidentally overwrite with 0!
        if (total <= 1 && page == 0 && (book?.currentPage ?: 0) > 0) {
            Log.d(TAG, "Skipping saveProgressNow: totalPages is <= 1 and page is 0 while book had saved currentPage > 0")
            return
        }

        val effectiveTotal = if (total > 1) total else bookTotal
        val progress = if (effectiveTotal > 1) (page.toFloat() / (effectiveTotal - 1)) * 100f else 0f

        _uiState.update {
            it.copy(
                book = it.book?.copy(
                    currentPage = page,
                    totalPages = effectiveTotal,
                    progressPercent = progress
                )
            )
        }

        val writeAction: suspend () -> Unit = {
            awaitDrawingMutations()
            try {
                repository.updateProgress(bookId, page, progress, effectiveTotal)
                Log.d(TAG, "Reading progress saved immediately: bookId=$bookId, page=$page, total=$effectiveTotal ($progress%)")
                if (driveSyncManager.isDriveConnected() && driveSyncManager.isAutoSyncEnabled) {
                    driveSyncManager.triggerImmediateBackgroundSync()
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error saving reading progress for book $bookId", e)
            }
        }
        progressDebounceJob?.cancel()
        if (immediate) {
            progressQueue.trySend(writeAction)
        } else {
            progressDebounceJob = viewModelScope.launch {
                delay(300L)
                progressQueue.trySend(writeAction)
            }
        }
    }

    fun renderCurrentPage() {
        renderCurrentPageWithFastPreview(_uiState.value.currentPage)
    }

    suspend fun renderPageForVerticalScroll(page: Int): Bitmap? {
        val currentEngine = engine ?: return null
        val state = _uiState.value
        if (page !in 0 until state.totalPages) return null
        renderCache.get(page)?.let { return it }
        val options = createRenderOptions(state.settings)
        val rendered = renderSinglePageToBitmap(page, currentEngine, options, isDouble = false)
        if (rendered != null) renderCache.put(page, rendered)
        return rendered
    }

    fun onVerticalScrollPageVisible(page: Int) {
        val state = _uiState.value
        val validPage = page.coerceIn(0, maxOf(0, state.totalPages - 1))
        if (validPage == state.currentPage) return
        readingSession.activity()
        navigationDirection = if (validPage > state.currentPage) 1 else -1
        readingSession.flush(pages = 1)
        val remainingMin = calculateEstimatedTimeRemaining(validPage, state.totalPages)
        val anchor = state.readingAnchorPage ?: state.currentPage
        _uiState.update {
            it.copy(
                currentPage = validPage,
                activeInkPage = validPage,
                currentPageBitmap = renderCache.get(validPage) ?: it.currentPageBitmap,
                readingAnchorPage = anchor,
                estimatedMinutesRemaining = remainingMin,
                canUndo = strokesOnPage(it.strokes, validPage).isNotEmpty(),
                canRedo = strokesOnPage(redoStack, validPage).isNotEmpty()
            ).withInkActions()
        }
        saveProgressNow(validPage)
    }

    private fun renderCurrentPageWithFastPreview(targetPage: Int) {
        val currentEngine = engine ?: return
        if (renderOptionsJob?.isActive == true) return
        val state = _uiState.value
        val settings = state.settings
        val isDouble = isDoublePageMode(settings)
        val needsSecond = isDouble && targetPage + 1 < state.totalPages

        activeRenderJob?.cancel()
        prefetchJob?.cancel()
        activeRenderJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoadingPage = true, error = null) }
            val options = createRenderOptions(settings)
            val cachedFirst = renderCache.get(targetPage)
            val cachedSecond = if (needsSecond) renderCache.get(targetPage + 1) else null
            val skipPreview = currentEngine is AndroidPdfEngine && lastPdfRenderMs?.let { it < 80L } == true
            val previewFirst = if (skipPreview) cachedFirst else cachedFirst ?: renderCache.get(targetPage, preview = true)
                ?: renderSinglePageToBitmap(targetPage, currentEngine, options, isDouble, isPreview = true)
                    ?.also { renderCache.put(targetPage, it, preview = true) }
            val previewSecond = if (needsSecond) {
                if (skipPreview) cachedSecond else cachedSecond ?: renderCache.get(targetPage + 1, preview = true)
                    ?: renderSinglePageToBitmap(targetPage + 1, currentEngine, options, isDouble, isPreview = true)
                        ?.also { renderCache.put(targetPage + 1, it, preview = true) }
            } else null
            if (previewFirst != null) {
                _uiState.update {
                    it.copy(currentPageBitmap = previewFirst, secondPageBitmap = previewSecond,
                        isLoadingPage = false).withInkActions()
                }
            }

            val fullFirst = cachedFirst ?: renderSinglePageToBitmap(targetPage, currentEngine, options, isDouble)
                ?.also { renderCache.put(targetPage, it) }
            val fullSecond = if (needsSecond) {
                cachedSecond ?: renderSinglePageToBitmap(targetPage + 1, currentEngine, options, isDouble)
                    ?.also { renderCache.put(targetPage + 1, it) }
            } else null
            ensureActive()
            _uiState.update {
                it.copy(currentPageBitmap = fullFirst ?: previewFirst,
                    secondPageBitmap = fullSecond ?: previewSecond,
                    isLoadingPage = false,
                    error = if (fullFirst == null || (needsSecond && fullSecond == null))
                        "No se pudo cargar la página ${if (fullFirst == null) targetPage + 1 else targetPage + 2}"
                    else null).withInkActions()
            }
            if (fullFirst != null && (!needsSecond || fullSecond != null)) schedulePrefetch(targetPage)
        }
    }

    private fun schedulePrefetch(centerPage: Int) {
        prefetchJob?.cancel()
        val currentEngine = engine ?: return
        val state = _uiState.value
        val isDouble = isDoublePageMode(state.settings)
        val step = if (isDouble) 2 else 1
        val pages = readerPrefetchPages(centerPage, state.totalPages, isDouble, navigationDirection)
        renderCache.retainPages(((centerPage - 6).coerceAtLeast(0)..(centerPage + 6).coerceAtMost(state.totalPages - 1)).toSet())
        val options = createRenderOptions(state.settings)
        // Publish on Main after cancellable IO; never let obsolete work repopulate the cache.
        prefetchJob = viewModelScope.launch {
            // Brief grace period avoids blocking PdfRenderer's native lock during rapid page flipping.
            delay(120L)
            // First make every nearby page available quickly at preview resolution.
            for (page in pages) {
                ensureActive()
                if (renderCache.get(page) != null || renderCache.get(page, preview = true) != null) continue
                val bitmap = renderSinglePageToBitmap(page, currentEngine, options, isDouble,
                    isPreview = true, isPrefetch = true)
                if (bitmap != null) renderCache.put(page, bitmap, preview = true)
            }
            // Then sharpen the next spread and its reverse neighbour while budget remains.
            for (offset in intArrayOf(step * navigationDirection, -step * navigationDirection)) {
                for (page in centerPage + offset until centerPage + offset + step) {
                    if (page !in 0 until state.totalPages || renderCache.get(page) != null) continue
                    ensureActive()
                    val bitmap = renderSinglePageToBitmap(page, currentEngine, options, isDouble, isPrefetch = true)
                    if (bitmap != null) renderCache.put(page, bitmap)
                }
            }
        }
    }

    private suspend fun renderSinglePageToBitmap(
        page: Int,
        docEngine: DocumentEngine,
        options: RenderOptions,
        isDouble: Boolean,
        isPreview: Boolean = false,
        isPrefetch: Boolean = false
    ): Bitmap? = withContext(Dispatchers.IO) {
        val renderContext = currentCoroutineContext()
        var allocated: Bitmap? = null
        val startedAt = android.os.SystemClock.elapsedRealtime()
        try {
            val renderBlock = renderBlock@ {
                renderContext.ensureActive()
                val pageSize = docEngine.getPageSize(page)
                require(pageSize.width.isFinite() && pageSize.height.isFinite() &&
                    pageSize.width > 0f && pageSize.height > 0f) { "Invalid page dimensions" }
                pageAspectRatios[page] = pageSize.width / maxOf(1f, pageSize.height)
                val aspectRatio = pageSize.height / maxOf(1f, pageSize.width)
                val baseWidth = if (isPreview) {
                    if (isDouble) 480 else 600
                } else if (docEngine is AndroidPdfEngine) {
                    val availableWidth = if (viewportWidth > 0) viewportWidth else if (isDouble) 3200 else 2400
                    val pageSlotWidth = if (isDouble) (availableWidth / 2f) else availableWidth.toFloat()
                    val pageSlotHeight = if (viewportHeight > 0) viewportHeight.toFloat() else pageSlotWidth
                    val fitWidth = minOf(pageSlotWidth, pageSlotHeight / aspectRatio.coerceAtLeast(0.01f))
                    val maxWidth = if (isDouble) 1600 else 2400
                    ceil(fitWidth.coerceAtMost(maxWidth.toFloat())).toInt().coerceAtLeast(1)
                } else {
                    val availableWidth = if (viewportWidth > 0) viewportWidth else if (isDouble) 3200 else 2400
                    val slotWidth = if (isDouble) availableWidth / 2 else availableWidth
                    val minWidth = if (isDouble) 480 else 720
                    val maxWidth = if (isDouble) 1600 else 2400
                    slotWidth.coerceIn(minWidth, maxWidth)
                }
                val naturalHeight = (baseWidth * aspectRatio).toInt().coerceAtLeast(1)
                val maxHeight = if (isPreview) 3000 else 8000
                val maxPixels = minOf(MAX_PDF_PAGE_PIXELS,
                    renderCache.maxBytes.toLong() / (4 * if (isDouble) 2 else 1))
                val renderScale = minOf(1f, maxHeight.toFloat() / naturalHeight,
                    sqrt(maxPixels.toDouble() / (baseWidth.toDouble() * naturalHeight)).toFloat())
                val bitmapWidth = (baseWidth * renderScale).toInt().coerceAtLeast(1)
                val height = (naturalHeight * renderScale).toInt().coerceAtLeast(1)
                // Android PdfRenderer rejects RGB_565, including its preview path.
                val config = if (isPreview && docEngine !is AndroidPdfEngine) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888
                val bytes = bitmapWidth.toLong() * height * if (config == Bitmap.Config.RGB_565) 2 else 4
                if (isPrefetch && !renderCache.canFit(page, bytes, isPreview)) return@renderBlock null
                val bitmap = Bitmap.createBitmap(bitmapWidth, height, config).apply {
                    density = if (isPreview) 160 else 480
                }
                allocated = bitmap
                val renderOptions = if (docEngine is AndroidPdfEngine) options.copy(
                    zoom = 1f, nightMode = false, oledMode = false,
                    twilightMode = false, consoleMode = false
                ) else options
                val success = docEngine.renderPage(page, bitmap, renderOptions)
                renderContext.ensureActive()
                if (success) bitmap else {
                    bitmap.recycle()
                    null
                }
            }
            val result = if (docEngine is AndroidPdfEngine) renderBlock() else synchronized(docEngine, renderBlock)
            if (docEngine is AndroidPdfEngine && !isPreview) {
                val elapsed = android.os.SystemClock.elapsedRealtime() - startedAt
                lastPdfRenderMs = lastPdfRenderMs?.let { (it * 3 + elapsed) / 4 } ?: elapsed
            }
            result
        } catch (cancelled: CancellationException) {
            allocated?.recycle()
            throw cancelled
        } catch (e: Exception) {
            allocated?.recycle()
            Log.w(TAG, "Error rendering page $page for cache (preview=$isPreview)", e)
            null
        }
    }

    fun updateTheme(theme: ReaderColorTheme) {
        preferences.updateTheme(theme)
    }

    fun toggleThemeDayNight() {
        val current = _uiState.value.settings.theme
        val nextTheme = when (current) {
            ReaderColorTheme.SYSTEM -> {
                val appMode = preferences.appThemeMode.value
                if (appMode == AppThemeMode.OLED || isSystemDark) ReaderColorTheme.DAY else ReaderColorTheme.NIGHT
            }
            ReaderColorTheme.DAY -> ReaderColorTheme.NIGHT
            ReaderColorTheme.NIGHT -> ReaderColorTheme.OLED
            ReaderColorTheme.OLED -> ReaderColorTheme.DAY
            ReaderColorTheme.SEPIA -> ReaderColorTheme.NIGHT
        }
        updateTheme(nextTheme)
    }

    fun updateViewMode(mode: ReaderViewMode) {
        preferences.updateViewMode(mode)
    }

    fun updateFontSize(size: Int) {
        preferences.updateFontSize(size)
    }

    fun updateLineSpacing(spacing: Float) {
        preferences.updateLineSpacing(spacing)
    }

    fun updateMargin(marginDp: Int) {
        preferences.updateMargin(marginDp)
    }

    fun updateFontFamily(fontFamily: String) {
        preferences.updateFontFamily(fontFamily)
    }

    fun updateFontBold(enabled: Boolean) {
        preferences.updateFontBold(enabled)
    }

    fun updateBrightness(brightness: Float) {
        preferences.updateBrightness(brightness)
    }

    fun toggleBookmark() {
        val state = _uiState.value
        val page = state.currentPage
        val existing = state.bookmarks.find { it.page == page }

        viewModelScope.launch {
            if (existing != null) {
                repository.deleteBookmark(existing)
            } else {
                repository.addBookmark(
                    Bookmark(
                        bookId = bookId,
                        page = page,
                        title = "Página ${page + 1}",
                        snippet = "Marcador guardado en la página ${page + 1}"
                    )
                )
            }
        }
    }

    fun deleteBookmark(bookmark: Bookmark) {
        viewModelScope.launch {
            repository.deleteBookmark(bookmark)
        }
    }

    fun deleteAllBookmarks() {
        viewModelScope.launch {
            repository.deleteAllBookmarksForBook(bookId)
        }
    }

    fun addQuote(text: String, note: String, colorHex: String, page: Int = _uiState.value.currentPage) {
        viewModelScope.launch {
            repository.addQuote(
                Quote(
                    bookId = bookId,
                    page = page,
                    text = text,
                    note = note,
                    colorHex = colorHex
                )
            )
        }
    }

    /** Saves a quote AND draws a persistent rectangular highlight stroke on the page. */
    fun addHighlightFromSelection(
        page: Int,
        text: String,
        colorHex: String,
        lineRects: List<android.graphics.RectF>
    ) {
        addQuote(text = text, note = "", colorHex = colorHex, page = page)
        if (lineRects.isEmpty()) return
        val normalizedCorners = lineRects.flatMap { r ->
            listOf(
                StrokePoint(r.left.coerceIn(0f, 1f), r.top.coerceIn(0f, 1f)),
                StrokePoint(r.right.coerceIn(0f, 1f), r.bottom.coerceIn(0f, 1f))
            )
        }
        val anchor = engine?.getPageTextRange(page)?.let { range ->
            DrawingPageAnchor(range.chapterIndex, range.startOffset)
        }
        val json = DrawingStroke.serializeRectangularHighlights(normalizedCorners, anchor)
        onStrokeFinished(
            DrawingStroke(
                bookId = bookId,
                page = page,
                toolType = StrokeToolType.HIGHLIGHTER,
                colorHex = colorHex,
                strokeWidth = 20f,
                pointsJson = json
            )
        )
    }

    fun updateQuote(quote: Quote) {
        viewModelScope.launch {
            repository.updateQuote(quote)
        }
    }

    fun deleteQuote(quote: Quote) {
        viewModelScope.launch {
            repository.deleteQuote(quote)
        }
    }

    fun deleteAllQuotes() {
        viewModelScope.launch {
            repository.deleteAllQuotesForBook(bookId)
        }
    }

    // Stylus Inking & Drawing methods

    val readerLayout: StateFlow<ReaderLayoutConfig> = preferences.readerLayout

    fun moveReaderModule(id: ReaderModuleId, edge: DockEdge, edgeOffset: Float = preferences.readerLayout.value.stateFor(id).edgeOffset) {
        preferences.updateReaderLayout(preferences.readerLayout.value.moveModule(id, edge, edgeOffset))
    }

    fun setReadAloudVisible(visible: Boolean) {
        preferences.updateReaderLayout(preferences.readerLayout.value.copy(showReadAloud = visible))
    }

    fun setReaderModuleEnabled(id: ReaderModuleId, enabled: Boolean) {
        preferences.updateReaderLayout(preferences.readerLayout.value.setEnabled(id, enabled))
    }

    fun resetReaderLayout() {
        preferences.resetReaderLayout()
    }

    fun setDrawingTool(tool: DrawingTool) {
        val state = _uiState.value
        val width = if (tool == state.currentDrawingTool || tool == DrawingTool.ERASER) state.currentStrokeWidth
        else when (tool) {
            DrawingTool.PEN -> 4f
            DrawingTool.MARKER -> 12f
            DrawingTool.HIGHLIGHTER, DrawingTool.FREE_HIGHLIGHTER -> 20f
            DrawingTool.ERASER -> state.currentStrokeWidth
        }
        preferences.updateDrawingToolName(tool.name)
        preferences.updateDrawingStrokeWidth(width)
        _uiState.update { it.copy(currentDrawingTool = tool, currentStrokeWidth = width) }
    }

    fun setDrawingColor(hex: String) {
        preferences.updateDrawingColorHex(hex)
        _uiState.update { it.copy(currentStrokeColorHex = hex) }
    }

    fun setDrawingStrokeWidth(width: Float) {
        val safeWidth = width.coerceIn(1f, 32f)
        preferences.updateDrawingStrokeWidth(safeWidth)
        _uiState.update { it.copy(currentStrokeWidth = safeWidth) }
    }

    private fun enqueueDrawingMutation(block: suspend () -> Unit) {
        synchronized(drawingMutationLock) {
            val previous = lastDrawingMutation
            lastDrawingMutation = persistentScope.launch {
                previous?.join()
                DrawingStrokeSyncGate.mutex.withLock { block() }
            }
        }
    }

    private suspend fun awaitDrawingMutations() {
        val pending = synchronized(drawingMutationLock) { lastDrawingMutation }
        pending?.join()
    }


    fun saveComparisonInk(id: Long, stroke: DrawingStroke, erase: Boolean) {
        if (id <= 0 || id == bookId) return
        enqueueDrawingMutation {
            if (erase) {
                val saved = repository.getStrokesForPage(id, stroke.page).first().find { it.id == stroke.id }
                if (saved != null) repository.deleteDrawingStroke(saved)
            } else check(repository.addDrawingStroke(stroke.copy(bookId = id)) > 0)
        }
    }

    fun onStrokeFinished(stroke: DrawingStroke) {
        setActiveInkPage(stroke.page)
        val strokeWithBook = stroke.copy(bookId = bookId)
        enqueueDrawingMutation {
            val insertedId = repository.addDrawingStroke(strokeWithBook)
            check(insertedId > 0L) { "The drawing stroke was not saved" }
            redoStack.removeAll { isStrokeOnPage(it, stroke.page) }
            refreshInkState()
        }
    }

    fun deleteStroke(stroke: DrawingStroke) {
        enqueueDrawingMutation {
            val saved = repository.getStrokesForBook(bookId).first().firstOrNull { it.id == stroke.id }
                ?: return@enqueueDrawingMutation
            repository.deleteDrawingStroke(saved)
            redoStack.add(saved)
            refreshInkState(removed = listOf(saved))
        }
    }


    fun undoLastStroke(page: Int = actionPage(_uiState.value)) {
        enqueueDrawingMutation {
            val saved = repository.getStrokesForBook(bookId).first()
            val strokeToUndo = strokesOnPage(saved, page)
                .maxWithOrNull(compareBy<DrawingStroke> { it.createdAt }.thenBy { it.id })
                ?: return@enqueueDrawingMutation
            repository.deleteDrawingStroke(strokeToUndo)
            redoStack.add(strokeToUndo)
            refreshInkState(removed = listOf(strokeToUndo))
        }
    }

    fun redoLastStroke(page: Int = actionPage(_uiState.value)) {
        enqueueDrawingMutation {
            val strokeToRedo = redoStack.lastOrNull { isStrokeOnPage(it, page) }
                ?: return@enqueueDrawingMutation
            val restoredStroke = strokeToRedo.copy(
                id = 0L, createdAt = maxOf(System.currentTimeMillis(), strokeToRedo.createdAt + 1L))
            val insertedId = repository.addDrawingStroke(restoredStroke)
            check(insertedId > 0L) { "The drawing stroke was not restored" }
            redoStack.remove(strokeToRedo)
            refreshInkState(restoredId = strokeToRedo.id)
        }
    }

    fun clearPageStrokes(page: Int = actionPage(_uiState.value)) {
        enqueueDrawingMutation {
            val pageStrokes = strokesOnPage(repository.getStrokesForBook(bookId).first(), page)
            if (pageStrokes.isEmpty()) return@enqueueDrawingMutation
            pageStrokes.forEach { repository.deleteDrawingStroke(it) }
            redoStack.addAll(pageStrokes)
            refreshInkState(removed = pageStrokes)
        }
    }

    fun getPageAspectRatio(pageIndex: Int): Float = pageAspectRatios[pageIndex] ?: 0f

    fun getPageTextRange(pageIndex: Int): PageTextRange? = engine?.getPageTextRange(pageIndex)

    fun scanGeneratedBook(file: File) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                checkNotNull(StorageScanner.scanSingleFile(context, file)) { "Generated document was not indexed" }
                val syncManager = org.readera.openreadera.sync.GoogleDriveSyncManager(context)
                if (syncManager.isDriveConnected() && syncManager.isAutoSyncEnabled) {
                    syncManager.triggerImmediateBackgroundSync()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w(TAG, "Unable to index generated document", error)
                _uiState.update { it.copy(error = "La copia se guardó, pero no se pudo añadir a la biblioteca.") }
            }
        }
    }

    fun updateReview(rating: Float, review: String) {
        viewModelScope.launch {
            repository.updateReview(bookId, rating, review)
        }
    }

    fun moveToTrash() {
        viewModelScope.launch {
            repository.moveToTrash(bookId)
        }
    }

    fun addToReadingNow() {
        viewModelScope.launch {
            repository.markAsReading(bookId)
        }
    }

    fun saveCollections(collectionIds: List<Long>) {
        viewModelScope.launch {
            repository.setBookCollections(bookId, collectionIds)
        }
    }

    fun createCollection(name: String) {
        viewModelScope.launch {
            val clean = name.trim()
            if (clean.isNotEmpty()) repository.addCollection(clean)
        }
    }

    fun search(query: String) {
        val normalizedQuery = query.trim()
        val generation = ++searchGeneration
        searchJob?.cancel()
        if (normalizedQuery.isBlank()) {
            _uiState.update { it.copy(searchResults = emptyList(), isSearching = false) }
            return
        }

        val currentEngine = engine ?: return
        searchJob = viewModelScope.launch {
            _uiState.update { it.copy(isSearching = true, error = null) }
            try {
                val results = withContext(Dispatchers.IO) {
                    val searchContext = currentCoroutineContext()
                    val search = {
                        searchContext.ensureActive()
                        currentEngine.search(normalizedQuery)
                    }
                    if (currentEngine is AndroidPdfEngine) search() else synchronized(currentEngine, search)
                }
                if (generation == searchGeneration) {
                    _uiState.update { it.copy(searchResults = results) }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w(TAG, "Document search failed", error)
                if (generation == searchGeneration) {
                    _uiState.update { it.copy(searchResults = emptyList(), error = "No se pudo buscar en el documento") }
                }
            } finally {
                if (generation == searchGeneration) {
                    _uiState.update { it.copy(isSearching = false) }
                }
            }
        }
    }

    private var spokenPage = -1
    private var finalPage = -1
    private var fragmentOffset = 0
    private var narrationCover: Bitmap? = null

    internal suspend fun linkExisting(item: org.readera.openreadera.tts.ExistingReading): org.readera.openreadera.tts.ReadingExport {
        val doc = requireNotNull(engine)
        val pages = withContext(Dispatchers.IO) {
            (item.first..item.last).mapNotNull { page ->
                ensureActive()
                check(engine === doc)
                val text = synchronized(doc) { doc.getPageText(page) }
                if (text.isBlank()) null else page to text
            }
        }
        return org.readera.openreadera.tts.ReadingExport(File(context.cacheDir,"eleven"), pages, linkedTitle = item.title)
    }

    internal suspend fun exportNarration(first: Int, last: Int, selection: String?): org.readera.openreadera.tts.ReadingExport {
        val state = _uiState.value
        val doc = requireNotNull(engine)
        require(first in 0..last && last < state.totalPages)
        val source = assistantDocument(doc, state.totalPages)
        val dir = File(context.cacheDir, "eleven")
        return withContext(Dispatchers.IO) {
            dir.mkdirs()
            dir.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 86400000L }?.forEach { it.delete() }
            val title = state.book?.title.orEmpty().filter { it.isLetterOrDigit() || it == ' ' }.take(50)
            val range = if (first == last) "p. ${first+1}" else "pp. ${first+1}-${last+1}"
            val file = File(dir, "$title - $range - ${java.util.UUID.randomUUID().toString().take(8)}.txt")
            check(file.createNewFile())
            val pages = mutableListOf<Pair<Int, String>>()
            try {
                file.bufferedWriter().use { writer ->
                    for (page in first..last) {
                        ensureActive()
                        check(engine === doc)
                        val text = selection ?: state.pageText[page]?.layout?.text?.takeIf { it.isNotBlank() }
                            ?: source.readableText(page)
                        if (text.isBlank()) continue
                        if (pages.isNotEmpty()) writer.write("\n\n")
                        writer.write(text)
                        pages.add(page to text)
                        if (selection != null) break
                    }
                }
                check(pages.isNotEmpty())
                org.readera.openreadera.tts.ReadingExport(file, pages, selection != null)
            } catch (e: Throwable) {
                file.delete()
                throw e
            }
        }
    }

    fun startTts(customText: String? = null, untilPage: Int = _uiState.value.currentPage, remoteSpeaker: String? = null, directVoice: String? = null, pitch: Float = 1f) {
        val state = _uiState.value
        if (state.totalPages <= 0) return
        stopTts()
        finalPage = untilPage.coerceIn(state.currentPage, state.totalPages - 1)
        narratePage(state.currentPage, customText, false, remoteSpeaker, directVoice, pitch)
    }

    private fun narratePage(first: Int, fragment: String?, continuing: Boolean, remoteSpeaker: String? = null, directVoice: String? = null, pitch: Float = 1f) {
        val doc = engine ?: return
        ttsStartJob = viewModelScope.launch {
            if (continuing) kotlinx.coroutines.yield()
            try {
                for (page in first..finalPage) {
                    ensureActive()
                    val state = _uiState.value
                    val text = state.pageText[page]?.layout?.text?.takeIf { it.isNotBlank() }
                        ?: withContext(Dispatchers.IO) {
                            synchronized(doc) { doc.getPageTextLayout(page).text }
                        }.ifBlank { assistantDocument(doc, state.totalPages).readableText(page) }
                    val speech = fragment?.takeIf { it.isNotBlank() } ?: text
                    if (speech.isBlank()) continue
                    if (!continuing) narrationCover = withContext(Dispatchers.IO) {
                        state.book?.coverPath?.let { path ->
                            val options = android.graphics.BitmapFactory.Options().apply { inSampleSize = 2 }
                            android.graphics.BitmapFactory.decodeFile(path, options)
                        }
                    }
                    ensureActive()
                    if (engine !== doc || continuing && !naturalTtsPlayer.isActiveForPlayback) return@launch
                    spokenPage = page
                    fragmentOffset = text.indexOf(speech)
                    if (state.currentPage != page) goToPage(page)
                    _uiState.update { it.copy(ttsPage = page, ttsWord = -1, error = null) }
                    naturalTtsPlayer.metadata(state.book?.title ?: "Axiom", state.book?.author.orEmpty(), page, narrationCover)
                    naturalTtsPlayer.narrationPage = page
                    naturalTtsPlayer.start(speech, continuing = continuing, remoteSpeaker = remoteSpeaker, directVoice = directVoice, pitch = pitch)
                    if (directVoice != null && fragment == null) {
                        val limit = finalPage
                        naturalTtsPlayer.readAhead = next@{ previous ->
                            for (target in previous+1..limit) {
                                currentCoroutineContext().ensureActive()
                                check(engine === doc)
                                val content = withContext(Dispatchers.IO) {
                                    synchronized(doc) { doc.getPageTextLayout(target).text }
                                }.ifBlank { assistantDocument(doc, state.totalPages).readableText(target) }
                                if (content.isNotBlank()) return@next org.readera.openreadera.tts.SpokenPage(target, content)
                            }
                            null
                        }
                        naturalTtsPlayer.onSpokenPage = { target ->
                            spokenPage = target
                            fragmentOffset = 0
                            goToPage(target)
                            _uiState.update { it.copy(ttsPage = target, ttsWord = -1) }
                            naturalTtsPlayer.metadata(state.book?.title ?: "Axiom", state.book?.author.orEmpty(), target, narrationCover)
                        }
                    }
                    return@launch
                }
                stopTts()
                if (!continuing) _uiState.update { it.copy(error = "No hay texto para leer en estas páginas.") }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w(TAG, "Unable to prepare speech", error)
                stopTts()
                _uiState.update { it.copy(error = "No se pudo preparar la lectura de esta página") }
            }
        }
    }

    fun setTtsSleepTimer(minutes: Int?) {
        if (minutes == null) {
            ttsSleepTimer.cancel()
            _uiState.update { it.copy(ttsSleepTimerMinutes = null) }
        } else {
            ttsSleepTimer.start(minutes)
            _uiState.update { it.copy(ttsSleepTimerMinutes = minutes) }
        }
    }

    fun pauseTts() {
        naturalTtsPlayer.pause()
        _uiState.update { it.copy(isTtsPlaying = false) }
    }

    fun resumeTts() {
        naturalTtsPlayer.resume()
        _uiState.update { it.copy(isTtsPlaying = true) }
    }

    fun stopTts() {
        ttsStartJob?.cancel()
        ttsSleepTimer.cancel()
        if (naturalTtsPlayerDelegate.isInitialized()) naturalTtsPlayer.stop()
        _uiState.update { it.copy(isTtsActive = false, isTtsPlaying = false, ttsSleepTimerMinutes = null) }
    }

    fun nextTtsSentence() {
        naturalTtsPlayer.nextSentence()
    }

    fun previousTtsSentence() {
        naturalTtsPlayer.previousSentence()
    }

    fun stepTtsWord(delta: Int) {
        naturalTtsPlayer.stepWord(delta)
    }

    fun seekTtsToOffset(textOffset: Int) {
        if (fragmentOffset >= 0) naturalTtsPlayer.seekToOffset(textOffset - fragmentOffset)
    }

    val assistant: AiAssistantController by lazy(LazyThreadSafetyMode.NONE) {
        AiAssistantController(context, viewModelScope, bookId, repository) {
            val docEngine = engine ?: return@AiAssistantController null
            val state = _uiState.value
            Triple(docEngine, state.textLayoutGeneration, state.totalPages) to assistantDocument(docEngine, state.totalPages)
        }
    }

    private fun assistantDocument(docEngine: DocumentEngine, pages: Int) = object : AiDocument {
        override val editablePdf get() = _uiState.value.book?.filePath?.endsWith(".pdf", true) == true
        override val title get() = _uiState.value.book?.title ?: "Documento"
        override val author get() = _uiState.value.book?.author.orEmpty()
        override val pageCount = pages
        override val currentPage get() = _uiState.value.currentPage.coerceIn(0, pages - 1)

        override suspend fun embeddedText(page: Int): String = withContext(Dispatchers.IO) {
            if (docEngine is AndroidPdfEngine) docEngine.getPageText(page)
            else synchronized(docEngine) { docEngine.getPageText(page) }
        }

        override suspend fun readableText(page: Int): String = embeddedText(page).ifBlank {
            withContext(Dispatchers.IO) {
                try {
                    ocrMutex.withLock {
                        val bitmap = renderForAssistant(page)
                        try { ocrDelegate.value.recognize(bitmap).text } finally { bitmap.recycle() }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    ""
                }
            }
        }

        override suspend fun pageJpeg(page: Int): ByteArray? = withContext(Dispatchers.IO) {
            try {
                val bitmap = renderForAssistant(page)
                try {
                    java.io.ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
                } finally {
                    bitmap.recycle()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        }

        private suspend fun renderForAssistant(page: Int): Bitmap = renderPageForOcr(
            page, docEngine, createRenderOptions(_uiState.value.settings).copy(
                nightMode = false, oledMode = false, twilightMode = false, consoleMode = false
            ), currentCoroutineContext()
        )

        override suspend fun outline(): List<AiOutlineEntry> {
            fun flatten(items: List<OutlineItem>): List<AiOutlineEntry> =
                items.flatMap { listOf(AiOutlineEntry(it.title, it.page, it.level)) + flatten(it.children) }
            return flatten(_uiState.value.outline)
        }

        override fun annotations(): List<AiAnnotation> =
            _uiState.value.quotes.map { AiAnnotation(it.page, it.text, it.note) }
    }

    override fun onCleared() {
        setReadingActive(false)
        ttsSleepTimer.cancel()
        saveProgressNow(immediate = true)
        progressQueue.close()
        super.onCleared()
        activeRenderJob?.cancel()
        prefetchJob?.cancel()
        zoomTileJob?.cancel()
        renderOptionsJob?.cancel()
        ttsStartJob?.cancel()
        invalidatePageText()
        requestedTextPages = emptySet()
        if (ocrDelegate.isInitialized()) ocrDelegate.value.close()
        renderCache.clear()
        pageAspectRatios.clear()
        redoStack.clear()
        // Drop the ViewModel's references without recycling: Compose may still be drawing a frame.
        _uiState.update { it.copy(currentPageBitmap = null, secondPageBitmap = null, zoomTile = null, pageText = emptyMap()) }
        val closingEngine = engine
        engine = null
        persistentScope.launch(Dispatchers.IO) {
            closingEngine?.let { synchronized(it) { it.close() } }
        }
        if (naturalTtsPlayerDelegate.isInitialized()) naturalTtsPlayer.release()
    }
}
