package org.readera.openreadera.ui.reader

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.view.WindowManager
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Velocity
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import org.readera.openreadera.ui.reader.components.DictionaryTranslationDialog
import org.readera.openreadera.ui.reader.components.ModularReaderCallbacks
import org.readera.openreadera.ui.reader.components.ModularReaderOverlay
import org.readera.openreadera.ui.reader.components.PageDrawingGeometry
import org.readera.openreadera.ui.reader.components.PageTextSelection
import org.readera.openreadera.ui.reader.components.PageTextSelectionMath
import org.readera.openreadera.ui.reader.components.PageTextSelectionOverlay
import org.readera.openreadera.ui.reader.components.QuoteCardDialog
import org.readera.openreadera.ui.reader.components.ReaderModulesSheet
import org.readera.openreadera.ui.reader.components.TextHighlightSelectionBar
import org.readera.openreadera.ui.reader.components.ZoomTileGeometry
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.abs
import org.readera.openreadera.data.model.AppThemeMode
import org.readera.openreadera.data.model.ReaderColorTheme
import org.readera.openreadera.data.model.ReaderViewMode
import org.readera.openreadera.ui.library.components.BookCollectionsDialog
import org.readera.openreadera.ui.library.components.CreateCollectionDialog
import org.readera.openreadera.ui.library.components.ReviewDialog
import org.readera.openreadera.ui.reader.components.*
import org.readera.openreadera.ui.theme.NightBackground
import org.readera.openreadera.ui.theme.OledBackground
import org.readera.openreadera.ui.theme.SepiaBackground
import java.io.File
import kotlinx.coroutines.CancellationException
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import org.readera.openreadera.data.pdf.PdfDocumentEditor
import org.readera.openreadera.data.pdf.PdfVisualSignature
import org.readera.openreadera.data.scanner.DocumentScanProcessor
import org.readera.openreadera.data.scanner.StorageScanner
import org.readera.openreadera.ui.pdf.PdfPageManagerScreen
import org.readera.openreadera.ui.pdf.PdfSignatureDialog
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import java.io.FileOutputStream

private fun Context.findActivity(): Activity? {
    var currentContext = this
    while (currentContext is ContextWrapper) {
        if (currentContext is Activity) return currentContext
        currentContext = currentContext.baseContext
    }
    return null
}

private fun pdfThemeColorFilter(theme: ReaderColorTheme): ColorFilter? = when (theme) {
    ReaderColorTheme.NIGHT -> ColorFilter.colorMatrix(
        ColorMatrix(
            floatArrayOf(
                -1f, 0f, 0f, 0f, 255f,
                0f, -1f, 0f, 0f, 255f,
                0f, 0f, -1f, 0f, 255f,
                0f, 0f, 0f, 1f, 0f
            )
        )
    )
    ReaderColorTheme.OLED -> ColorFilter.colorMatrix(
        ColorMatrix(
            floatArrayOf(
                -0.85f, 0f, 0f, 0f, 240f,
                0f, -0.85f, 0f, 0f, 240f,
                0f, 0f, -0.85f, 0f, 240f,
                0f, 0f, 0f, 1f, 0f
            )
        )
    )
    ReaderColorTheme.SEPIA -> ColorFilter.colorMatrix(
        ColorMatrix(
            floatArrayOf(
                0.393f, 0.769f, 0.189f, 0f, 0f,
                0.349f, 0.686f, 0.168f, 0f, 0f,
                0.272f, 0.534f, 0.131f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f
            )
        )
    )
    ReaderColorTheme.DAY, ReaderColorTheme.SYSTEM -> null
}

@Composable
fun ReaderScreen(
    viewModel: ReaderViewModel,
    onBack: () -> Unit,
    onOpenDocumentDetails: () -> Unit,
    onOpenReader: (Long) -> Unit = {},
    openAssistant: Boolean = false,
    onOpenChat: (Long) -> Unit = onOpenReader,
    onOpenAppSettings: () -> Unit = {},
    isWindowed: Boolean = false
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val allCollections by viewModel.allCollectionsWithCount.collectAsStateWithLifecycle(initialValue = emptyList())
    val currentCollections by viewModel.currentBookCollections.collectAsStateWithLifecycle(initialValue = emptyList())
    val context = LocalContext.current
    var studyOpen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val studyWide = LocalConfiguration.current.screenWidthDp >= 840
    val readingHistory = remember(state.book?.id) { mutableStateListOf<Int>() }
    var historyIndex by remember(state.book?.id) { mutableIntStateOf(-1) }
    LaunchedEffect(state.currentPage, state.book?.id) {
        if (readingHistory.getOrNull(historyIndex) != state.currentPage) {
            while (readingHistory.lastIndex > historyIndex) readingHistory.removeAt(readingHistory.lastIndex)
            readingHistory.add(state.currentPage)
            if (readingHistory.size > 100) readingHistory.removeAt(0)
            historyIndex = readingHistory.lastIndex
        }
    }
    val activity = remember(context) { context.findActivity() }
    var isPresenting by remember { mutableStateOf(false) }
    var presentationControlsVisible by remember { mutableStateOf(false) }
    var presentationBlackout by remember { mutableStateOf(false) }
    var laserPointerEnabled by remember { mutableStateOf(false) }
    var laserPointerPosition by remember { mutableStateOf<Offset?>(null) }
    var presentationPenEnabled by remember { mutableStateOf(false) }
    var presentationAnnotations by remember {
        mutableStateOf<Map<Int, List<PresentationStroke>>>(emptyMap())
    }
    var presentationStartedAt by remember { mutableLongStateOf(0L) }
    var presentationElapsedSeconds by remember { mutableLongStateOf(0L) }
    var presentationActivity by remember { mutableLongStateOf(0L) }
    val exitPresentation = {
        isPresenting = false
        presentationControlsVisible = false
        presentationBlackout = false
        laserPointerEnabled = false
        presentationPenEnabled = false
        laserPointerPosition = null
        presentationAnnotations = emptyMap()
        viewModel.setPresentationMode(false)
    }

    DisposableEffect(state.isControlsVisible, isWindowed, isPresenting, state.settings.fullScreen) {
        val window = activity?.window
        if (window != null) {
            val insetsController = WindowCompat.getInsetsController(window, window.decorView)
            insetsController.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (isPresenting) {
                insetsController.hide(WindowInsetsCompat.Type.systemBars())
            } else if (state.isControlsVisible || isWindowed || !state.settings.fullScreen) {
                insetsController.show(WindowInsetsCompat.Type.systemBars())
            } else {
                insetsController.hide(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            val w = activity?.window
            if (w != null) {
                val insetsController = WindowCompat.getInsetsController(w, w.decorView)
                insetsController.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    val keepScreenOn = isPresenting || state.settings.keepScreenOn
    DisposableEffect(activity, keepScreenOn) {
        val window = activity?.window
        val wasKeepScreenOn = window != null &&
            (window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0
        if (keepScreenOn) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            if (keepScreenOn && !wasKeepScreenOn) {
                window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

    DisposableEffect(viewModel) {
        ReaderEventBus.activeReader = viewModel
        onDispose {
            if (ReaderEventBus.activeReader === viewModel) {
                ReaderEventBus.activeReader = null
                ReaderEventBus.volumeKeysTurnPages = false
                activity?.window?.let { window ->
                    window.attributes = window.attributes.apply {
                        screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                    }
                }
            }
        }
    }
    LaunchedEffect(viewModel, state.settings.volumeKeysTurnPages) {
        ReaderEventBus.volumeKeysTurnPages = state.settings.volumeKeysTurnPages
    }

    LaunchedEffect(viewModel, activity, state.settings.brightness) {
        activity?.window?.let { window ->
            window.attributes = window.attributes.apply {
                screenBrightness = state.settings.brightness.takeIf { it >= 0f }?.coerceIn(0.01f, 1f)
                    ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            }
        }
    }

    DisposableEffect(viewModel) {
        onDispose {
            viewModel.setPresentationMode(false)
            presentationAnnotations = emptyMap()
        }
    }

    LaunchedEffect(isPresenting, presentationStartedAt) {
        if (isPresenting) {
            while (true) {
                presentationElapsedSeconds =
                    (SystemClock.elapsedRealtime() - presentationStartedAt) / 1_000L
                delay(1_000L)
            }
        } else {
            presentationElapsedSeconds = 0L
        }
    }

    LaunchedEffect(
        isPresenting,
        presentationControlsVisible,
        laserPointerEnabled,
        presentationPenEnabled,
        presentationActivity,
        state.currentPage
    ) {
        if (isPresenting && presentationControlsVisible && !laserPointerEnabled && !presentationPenEnabled) {
            delay(4_000L)
            presentationControlsVisible = false
        }
    }

    // Auto-save reading progress on pause, stop or screen disposal
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.setReadingActive(true)
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                viewModel.setReadingActive(false)
                viewModel.saveProgressNow()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        viewModel.setReadingActive(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
        onDispose {
            viewModel.setReadingActive(false)
            viewModel.saveProgressNow()
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    var activeTextSelection by remember { mutableStateOf<PageTextSelection?>(null) }
    var selectedHighlight by remember { mutableStateOf<org.readera.openreadera.data.model.DrawingStroke?>(null) }
    var showSelectionNoteDialog by remember { mutableStateOf(false) }
    var showSelectionQuoteCardDialog by remember { mutableStateOf(false) }
    var showSelectionDictDialog by remember { mutableStateOf(false) }
    var selectionDictInitialTab by remember { mutableIntStateOf(0) }
    var selectionDictTerm by remember { mutableStateOf("") }

    BackHandler {
        if (isPresenting) {
            exitPresentation()
        } else if (activeTextSelection != null) {
            activeTextSelection = null
        } else if (selectedHighlight != null) {
            selectedHighlight = null
        } else if (state.isControlsVisible && !isWindowed) {
            viewModel.toggleControls()
        } else {
            viewModel.saveProgressNow()
            onBack()
        }
    }

    var showSettingsSheet by remember { mutableStateOf(false) }
    var showTocSheet by remember { mutableStateOf(false) }
    var showSearchSheet by remember { mutableStateOf(false) }
    var showAddQuoteDialog by remember { mutableStateOf(false) }
    var quoteWithoutText by remember(state.book?.id, state.currentPage, showAddQuoteDialog) { mutableStateOf(false) }
    var showTextSelectorSheet by remember { mutableStateOf(false) }
    var showModulesSheet by remember { mutableStateOf(false) }
    var narrationDialog by remember { mutableStateOf(false) }
    var narrationSelection by remember { mutableStateOf<String?>(null) }
    var external by remember(state.book?.id) { mutableStateOf<org.readera.openreadera.tts.ReadingExport?>(null) }
    var exportRange by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var externalWord by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    if (exportRange != null) {
        org.readera.openreadera.ui.reader.components.ElevenTransfer(
            prepare = { viewModel.exportNarration(exportRange!!.first, exportRange!!.second, narrationSelection) },
            done = { result ->
                if (result != null) { viewModel.stopTts(); external = result }
                exportRange = null
                narrationSelection = null
            }
        )
    }
    val linkScope = rememberCoroutineScope()
    if (narrationDialog) {
        var existing by remember(state.book?.id) { mutableStateOf<org.readera.openreadera.tts.ExistingReading?>(null) }
        fun matchMedia(title: String) = org.readera.openreadera.tts.existingReading(
            state.book?.title.orEmpty(), title.removeSuffix(".txt"), state.outline, state.totalPages)
        fun activeReading() = org.readera.openreadera.tts.ElevenReader.sessions(context).firstNotNullOfOrNull {
            it.metadata?.getString(android.media.MediaMetadata.METADATA_KEY_TITLE)?.let(::matchMedia)
        }
        LaunchedEffect(state.book?.id, state.outline) {
            if (narrationSelection != null) return@LaunchedEffect
            existing = activeReading()
            if (existing == null && org.readera.openreadera.tts.ElevenReader.installed(context)) {
                try {
                    org.readera.openreadera.tts.ElevenLibrary(context).use { library ->
                        if (library.open()) existing = library.books().mapNotNull { item ->
                            matchMedia(item.description.title?.toString().orEmpty())?.copy(mediaId = item.mediaId)
                        }.firstOrNull { state.currentPage in it.first..it.last || it.first == 0 }
                    }
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { /* Direct TTS remains available. */ }
            }
        }
        org.readera.openreadera.ui.reader.components.NarrationDialog(
            state.currentPage, state.totalPages, state.outline,
            selection = narrationSelection != null,
            existing = existing?.takeIf { narrationSelection == null },
            resumeExisting = { item ->
                narrationDialog = false
                linkScope.launch {
                    try {
                        viewModel.stopTts()
                        externalWord = null
                        if (item.mediaId != null) {
                            org.readera.openreadera.tts.ElevenLibrary(context).use { library ->
                                check(library.open())
                                library.play(item.mediaId)
                                delay(700)
                            }
                        } else {
                            org.readera.openreadera.tts.ElevenReader.sessions(context).first {
                                it.metadata?.getString(android.media.MediaMetadata.METADATA_KEY_TITLE)?.removeSuffix(".txt") == item.title
                            }.transportControls.play()
                        }
                        val active = kotlinx.coroutines.withTimeoutOrNull(8000) {
                            var current = activeReading()
                            while (current == null) { delay(300); current = activeReading() }
                            current
                        } ?: error("No matching active session")
                        external = viewModel.linkExisting(active)
                        delay(1200)
                        org.readera.openreadera.tts.ElevenReader.sessions(context).firstOrNull {
                            it.metadata?.getString(android.media.MediaMetadata.METADATA_KEY_TITLE)?.removeSuffix(".txt") == active.title &&
                                it.playbackState?.state == android.media.session.PlaybackState.STATE_ERROR
                        }?.transportControls?.play()
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) {
                        android.widget.Toast.makeText(context,"Abre el capítulo en ElevenReader para volver a vincularlo.",android.widget.Toast.LENGTH_LONG).show()
                    }
                }
            },
            elevenStart = { end -> narrationDialog = false; exportRange = state.currentPage to end },
            dismiss = { narrationDialog = false; narrationSelection = null },
            start = { end, speaker, directVoice, pitch ->
                narrationDialog = false
                external = null
                externalWord = null
                viewModel.startTts(narrationSelection, untilPage = end, remoteSpeaker = speaker, directVoice = directVoice, pitch = pitch)
                narrationSelection = null
            }
        )
    }
    val readerLayout by viewModel.readerLayout.collectAsState()
    var showReviewDialog by remember { mutableStateOf(false) }
    var showCollectionsDialog by remember { mutableStateOf(false) }
    var showCreateCollectionDialog by remember { mutableStateOf(false) }
    var showTrashConfirmDialog by remember { mutableStateOf(false) }
    var showTranslateDialog by remember { mutableStateOf(false) }
    var movementLocked by remember { mutableStateOf(false) }

    var zoomScale by remember { mutableFloatStateOf(1.0f) }
    var settledZoomScale by remember { mutableFloatStateOf(1.0f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }
    var pageDragOffset by remember { mutableFloatStateOf(0f) }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }

    LaunchedEffect(state.currentPage) {
        zoomScale = 1.0f
        settledZoomScale = 1.0f
        panOffset = Offset.Zero
        pageDragOffset = 0f
        activeTextSelection = null
        selectedHighlight = null
    }
    LaunchedEffect(zoomScale, panOffset, viewportSize, state.currentPage, state.settings.theme, state.currentPageBitmap) {
        viewModel.updateZoomViewport(
            scale = zoomScale,
            panOffsetX = panOffset.x,
            panOffsetY = panOffset.y,
            width = viewportSize.width,
            height = viewportSize.height
        )
        if (zoomScale <= 1.0f) {
            settledZoomScale = 1.0f
        } else {
            delay(100L)
            settledZoomScale = zoomScale
        }
    }

    val applyZoom: (Float) -> Unit = { newScale ->
        val clamped = newScale.coerceIn(1.0f, ZoomTileGeometry.MAX_ZOOM)
        if (clamped <= 1.05f) {
            zoomScale = 1.0f
            panOffset = Offset.Zero
        } else {
            val maxPanX = (viewportSize.width * (clamped - 1f)) / 2f
            val maxPanY = (viewportSize.height * (clamped - 1f)) / 2f
            zoomScale = clamped
            panOffset = Offset(
                panOffset.x.coerceIn(-maxPanX, maxPanX),
                panOffset.y.coerceIn(-maxPanY, maxPanY)
            )
        }
    }


    val isPdf = remember(state.book?.format) {
        state.book?.format?.uppercase() == "PDF"
    }

    val isFixedDoc = remember(state.book?.format) {
        when (state.book?.format?.uppercase()) {
            "PDF", "CBZ", "CBR", "DJVU", "DJV" -> true
            else -> false
        }
    }
    val scope = rememberCoroutineScope()
    val processor = remember(context) { DocumentScanProcessor(context) }
    val pdfEditor = remember(context) { PdfDocumentEditor(context) }
    var showAssistant by rememberSaveable { mutableStateOf(openAssistant) }
    var assistantSelectionPage by rememberSaveable { mutableStateOf(0) }
    var assistantSelection by rememberSaveable { mutableStateOf<String?>(null) }
    var showPageManager by remember { mutableStateOf(false) }
    var showPdfSignature by remember { mutableStateOf(false) }
    var signatureError by remember { mutableStateOf<String?>(null) }
    var pdfPageCount by remember { mutableIntStateOf(0) }
    var pdfSaving by remember { mutableStateOf(false) }
    var pdfToolError by remember { mutableStateOf<String?>(null) }
    var pdfToolStatus by remember { mutableStateOf<String?>(null) }
    var pdfProgress by remember { mutableStateOf<Pair<Int, Int>?>(null) }

    BackHandler(enabled = showPageManager) {
        if (!pdfSaving) {
            showPageManager = false
            pdfToolError = null
        }
    }

    val exportTextLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) scope.launch {
            val book = state.book ?: return@launch
            var exported: File? = null
            pdfSaving = true
            try {
                exported = processor.pdfToText(File(book.filePath))
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { output ->
                        exported!!.inputStream().use { it.copyTo(output) }
                    } ?: error("No se pudo abrir el destino")
                }
                pdfToolStatus = "Texto exportado correctamente"
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { pdfToolError = error.message ?: "No se pudo exportar el texto" }
            finally {
                exported?.delete()
                pdfSaving = false
            }
        }
    }
    val exportImagesLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) scope.launch {
            val book = state.book ?: return@launch
            val exportToken = System.nanoTime()
            val tempDir = File(context.cacheDir, "pdf-images-$exportToken")
            pdfSaving = true
            try {
                withContext(Dispatchers.IO) {
                    val destination = context.contentResolver.openOutputStream(uri)
                        ?: error("No se pudo abrir el destino")
                    ZipOutputStream(destination.buffered()).use { zip ->
                        val job = coroutineContext[kotlinx.coroutines.Job]
                        processor.pdfToImages(File(book.filePath), tempDir) { image ->
                            if (job?.isActive == false) throw CancellationException()
                            zip.putNextEntry(ZipEntry(image.name))
                            image.inputStream().use { it.copyTo(zip) }
                            zip.closeEntry()
                        }
                    }
                }
                pdfToolStatus = "Imágenes exportadas correctamente"
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { pdfToolError = error.message ?: "No se pudo exportar el PDF" }
            finally {
                tempDir.deleteRecursively()
                pdfSaving = false
            }
        }
    }
    val outputPdf: (String) -> File = { suffix ->
        val dir = File(context.filesDir, "pdf-tools")
        check(dir.isDirectory || dir.mkdirs()) { "No se pudo crear la carpeta de PDF" }
        var output: File
        do {
            output = File(dir, "${System.nanoTime()}-$suffix.pdf")
        } while (output.exists())
        output
    }
    val registerAndOpen: suspend (File) -> Unit = { file ->
        val book = StorageScanner.scanSingleFile(context, file)
        if (book != null) onOpenReader(book.id) else error("No se pudo añadir el archivo a la biblioteca")
    }
    LaunchedEffect(pdfToolStatus, pdfToolError) {
        val message = pdfToolError ?: pdfToolStatus ?: return@LaunchedEffect
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        if (pdfToolError != null) pdfToolError = null else pdfToolStatus = null
    }

    fun managePdfPages() {
        val file = state.book?.let { File(it.filePath) }
        if (file == null) pdfToolError = "Documento no disponible"
        else scope.launch {
            try {
                pdfPageCount = pdfEditor.pageCount(file)
                pdfToolError = null
                showPageManager = true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                pdfToolError = error.message ?: "No se pudo abrir el PDF"
            }
        }
    }

    fun createSearchableCopy() {
        val book = state.book
        if (book == null) pdfToolError = "Documento no disponible"
        else scope.launch {
            pdfSaving = true
            try {
                val output = outputPdf("ocr")
                processor.makeSearchableCopy(File(book.filePath), output) { done, total ->
                    scope.launch { pdfProgress = done to total }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                pdfToolError = error.message ?: "No se pudo crear la copia OCR"
            } finally {
                pdfSaving = false
                pdfProgress = null
            }
        }
    }

    fun signPdf() {
        val file = state.book?.let { File(it.filePath) }
        if (file == null) {
            pdfToolError = "Documento no disponible"
        } else scope.launch {
            try {
                val pageCount = pdfEditor.pageCount(file)
                check(pageCount > 0) { "El PDF no contiene páginas" }
                pdfPageCount = pageCount
                signatureError = null
                showPdfSignature = true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                pdfToolError = "No se pudo leer el PDF. Comprueba que el archivo siga disponible."
            }
        }
    }

    fun startPresentation() {
        if (!isPdf) return
        viewModel.setPresentationMode(true)
        isPresenting = true
        presentationControlsVisible = true
        presentationBlackout = false
        laserPointerEnabled = false
        presentationPenEnabled = false
        laserPointerPosition = null
        presentationAnnotations = emptyMap()
        presentationStartedAt = SystemClock.elapsedRealtime()
        presentationElapsedSeconds = 0L
        applyZoom(1f)
    }

    val isDark = isSystemInDarkTheme()

    LaunchedEffect(isDark) {
        viewModel.setSystemDark(isDark)
    }

    LaunchedEffect(isWindowed) {
        viewModel.setWindowedMode(isWindowed)
    }

    val appThemeMode by viewModel.appThemeMode.collectAsStateWithLifecycle()

    val effectiveTheme = when (state.settings.theme) {
        ReaderColorTheme.SYSTEM -> {
            if (appThemeMode == AppThemeMode.OLED) ReaderColorTheme.OLED
            else if (isDark) ReaderColorTheme.NIGHT
            else ReaderColorTheme.DAY
        }
        else -> state.settings.theme
    }

    val isOled = effectiveTheme == ReaderColorTheme.OLED || appThemeMode == AppThemeMode.OLED
    val isComic = state.book?.format?.contains("CBZ", ignoreCase = true) == true
    val invertComic = isComic && state.settings.invertImagesInDark &&
        (effectiveTheme == ReaderColorTheme.NIGHT || effectiveTheme == ReaderColorTheme.OLED)
    val pageColorFilter = remember(effectiveTheme, isPdf, invertComic) {
        if (isPdf || invertComic) pdfThemeColorFilter(effectiveTheme) else null
    }
    val currentSettings by rememberUpdatedState(state.settings)
    val effectiveViewMode = if (isWindowed || isPresenting) ReaderViewMode.PAGED else state.settings.viewMode
    val navigationIsStylus = remember { booleanArrayOf(false, false) }
    val writingScrollGuard = remember(state.writingMode) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
                if (state.writingMode && navigationIsStylus[0]) available else Offset.Zero
            override suspend fun onPreFling(available: Velocity): Velocity =
                if (state.writingMode && navigationIsStylus[1]) available else Velocity.Zero
        }
    }
    LaunchedEffect(viewModel, state.book?.id, state.currentPage, state.totalPages, effectiveViewMode,
        state.textLayoutGeneration, state.currentPageBitmap != null) {
        if (state.currentPageBitmap != null) viewModel.requestPageText(
            if (effectiveViewMode == ReaderViewMode.DOUBLE_PAGE && state.currentPage + 1 < state.totalPages)
                setOf(state.currentPage, state.currentPage + 1) else setOf(state.currentPage))
        else viewModel.requestPageText(emptySet())
    }
    var citationTarget by remember(state.book?.id) { mutableStateOf<org.readera.openreadera.papers.CitationTarget?>(null) }
    if (citationTarget != null) ReferencePreviewDialog(
        target = citationTarget!!,
        load = viewModel::findReferences,
        onOpenPaper = { reference, progress ->
            registerAndOpen(viewModel.downloadReference(reference, progress))
            citationTarget = null
        },
        onPage = { page -> citationTarget = null; viewModel.goToPage(page) },
        onDismiss = { citationTarget = null }
    )
    val currentPageText = state.pageText[state.currentPage]
    LaunchedEffect(state.error) {
        state.error?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
    }
    val activePageText = state.pageText[state.activeInkPage] ?: currentPageText
    LaunchedEffect(viewModel, state.book?.id, state.currentPage, effectiveViewMode) {
        viewModel.setActiveInkPage(state.currentPage)
    }

    val backgroundColor = when (effectiveTheme) {
        ReaderColorTheme.DAY -> Color(0xFFFFFFFF)
        ReaderColorTheme.SEPIA -> SepiaBackground
        ReaderColorTheme.NIGHT -> NightBackground
        ReaderColorTheme.OLED -> Color(0xFF000000)
        ReaderColorTheme.SYSTEM -> if (appThemeMode == AppThemeMode.OLED) Color(0xFF000000) else if (isDark) NightBackground else Color(0xFFFFFFFF)
    }
    // Floating controls leave the system bars over the page, whose theme is independent.
    val appIsLight = MaterialTheme.colorScheme.surface.luminance() > 0.5f
    DisposableEffect(activity, backgroundColor, appIsLight, isPresenting) {
        val bars = activity?.window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        val lightPage = !isPresenting && backgroundColor.luminance() > 0.5f
        bars?.isAppearanceLightStatusBars = lightPage
        bars?.isAppearanceLightNavigationBars = lightPage
        onDispose {
            bars?.isAppearanceLightStatusBars = appIsLight
            bars?.isAppearanceLightNavigationBars = appIsLight
        }
    }


    var topBarHeightPx by remember { mutableIntStateOf(0) }
    var bottomBarHeightPx by remember { mutableIntStateOf(0) }

    val showTopBar = isWindowed || (state.isControlsVisible && !isPresenting)
    val showBottomBar = state.isControlsVisible && !isWindowed && !isPresenting

    val density = LocalDensity.current
    val estimatedTopBarPx = remember(density) { with(density) { 96.dp.roundToPx() } }
    val estimatedBottomBarPx = remember(density) { with(density) { 176.dp.roundToPx() } }

    val effectiveTopBarHeight = if (isFixedDoc && showTopBar) {
        if (topBarHeightPx > 0) topBarHeightPx else estimatedTopBarPx
    } else 0

    val effectiveBottomBarHeight = if (isFixedDoc && showBottomBar) {
        if (bottomBarHeightPx > 0) bottomBarHeightPx else estimatedBottomBarPx
    } else 0

    // Reserve a small safety margin while controls animate in so page text and footer lines remain visible.
    val readingTopPadding = with(density) { (effectiveTopBarHeight + if (effectiveTopBarHeight > 0) 8.dp.roundToPx() else 0).toDp() }
    val readingBottomPadding = with(density) { (effectiveBottomBarHeight + if (effectiveBottomBarHeight > 0) 12.dp.roundToPx() else 0).toDp() }

    LaunchedEffect(viewportSize) {
        if (zoomScale > 1.02f && viewportSize.width > 0 && viewportSize.height > 0) {
            val maxPanX = (viewportSize.width * (zoomScale - 1f)) / 2f
            val maxPanY = (viewportSize.height * (zoomScale - 1f)) / 2f
            panOffset = Offset(
                panOffset.x.coerceIn(-maxPanX, maxPanX),
                panOffset.y.coerceIn(-maxPanY, maxPanY)
            )
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(end = if (studyOpen && studyWide && !isPresenting) 380.dp else 0.dp)
            .background(backgroundColor)
            .onSizeChanged {
                if (!isFixedDoc) {
                    viewportSize = it
                    viewModel.setViewportDimensions(it.width, it.height)
                }
            }
            // En presentación, los toques laterales avanzan página; el centro muestra los controles.
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.changes.any { it.pressed && !it.previousPressed }) viewModel.onReadingInteraction()
                        val down = event.changes.firstOrNull { it.pressed && !it.previousPressed }
                        if (down != null && event.changes.none { it.previousPressed }) {
                            navigationIsStylus[0] = down.type == PointerType.Stylus || down.type == PointerType.Eraser
                            navigationIsStylus[1] = navigationIsStylus[0]
                        }
                        val final = awaitPointerEvent(PointerEventPass.Final)
                        if (final.changes.none { it.pressed }) navigationIsStylus[0] = false
                    }
                }
            }
            .pointerInput(isPresenting, laserPointerEnabled, presentationPenEnabled, state.writingMode) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val up = waitForUpOrCancellation() ?: return@awaitEachGesture
                    if (state.writingMode && (down.type == PointerType.Stylus || down.type == PointerType.Eraser))
                        return@awaitEachGesture
                    val offset = up.position
                        val width = size.width
                        val height = size.height
                        if (isPresenting) {
                            if (laserPointerEnabled || presentationPenEnabled) {
                                return@awaitEachGesture
                            }
                            when {
                                offset.x < width * 0.30f -> {
                                    viewModel.previousPage()
                                    presentationControlsVisible = true
                                    presentationActivity++
                                }
                                offset.x > width * 0.70f -> {
                                    viewModel.nextPage()
                                    presentationControlsVisible = true
                                    presentationActivity++
                                }
                                else -> presentationControlsVisible = !presentationControlsVisible
                            }
                        } else {
                            when {
                                currentSettings.cornerThemeToggle && offset.x < width * 0.15f && offset.y < height * 0.15f ->
                                    viewModel.toggleThemeDayNight()
                                currentSettings.cornerBookmark && offset.x > width * 0.85f && offset.y < height * 0.15f ->
                                    viewModel.toggleBookmark()
                                offset.x < width * 0.22f -> viewModel.previousPage()
                                offset.x > width * 0.78f -> viewModel.nextPage()
                                else -> viewModel.toggleControls()
                            }
                        }
                    }
            }
            .pointerInput(viewportSize, movementLocked, effectiveViewMode, effectiveTopBarHeight, isFixedDoc) {
                awaitEachGesture {
                    val firstDown = awaitFirstDown(requireUnconsumed = false)
                    if (movementLocked) {
                        // A locked pinch must not become a tap that hides chrome or turns a page.
                        do {
                            val event = awaitPointerEvent()
                            if (event.changes.size > 1) event.changes.forEach { it.consume() }
                        } while (event.changes.any { it.pressed })
                        return@awaitEachGesture
                    }
                    var includesNonTouch = firstDown.type != PointerType.Touch
                    var pastTouchSlop = false
                    var isHorizontalPageSwipe = false
                    var accumulatedPan = Offset.Zero
                    var accumulatedZoom = 1f
                    val touchSlop = viewConfiguration.touchSlop
                    try {
                        do {
                            val event = awaitPointerEvent()
                            includesNonTouch = includesNonTouch ||
                                event.changes.any { it.type != PointerType.Touch }
                            val consumed = event.changes.any { it.isConsumed }
                            if (!includesNonTouch && !consumed) {
                                val pan = event.calculatePan()
                                val zoom = event.calculateZoom()
                                val multiTouch = event.changes.count { it.pressed } > 1
                                if (!pastTouchSlop) {
                                    accumulatedPan += pan
                                    accumulatedZoom *= zoom
                                    val centroidSize = event.calculateCentroidSize(useCurrent = false)
                                    val zoomMotion = abs(1f - accumulatedZoom) * centroidSize
                                    if (multiTouch && zoomMotion > touchSlop) {
                                        pastTouchSlop = true
                                        isHorizontalPageSwipe = false
                                    } else if (accumulatedPan.getDistance() > touchSlop) {
                                        if (zoomScale <= 1.02f && !multiTouch) {
                                            if (abs(accumulatedPan.x) > abs(accumulatedPan.y) * 1.2f) {
                                                pastTouchSlop = true
                                                isHorizontalPageSwipe = true
                                            }
                                        } else {
                                            pastTouchSlop = true
                                            isHorizontalPageSwipe = false
                                        }
                                    }
                                }
                                if (pastTouchSlop) {
                                    if (isHorizontalPageSwipe && !multiTouch && zoomScale <= 1.02f) {
                                        val maxDrag = (viewportSize.width * 0.35f).coerceAtLeast(120f)
                                        val nextDrag = (pageDragOffset + pan.x).coerceIn(-maxDrag, maxDrag)
                                        pageDragOffset = nextDrag
                                    } else {
                                        isHorizontalPageSwipe = false
                                        pageDragOffset = 0f
                                        val oldScale = zoomScale
                                        val newScale = (oldScale * zoom).coerceIn(1.0f, ZoomTileGeometry.MAX_ZOOM)
                                        val centroid = event.calculateCentroid(useCurrent = false)
                                        val topInset = if (isFixedDoc) effectiveTopBarHeight.toFloat() else 0f
                                        val (nextPanX, nextPanY) = ZoomTileGeometry.computePinchPan(
                                            viewportWidth = viewportSize.width.toFloat(),
                                            viewportHeight = viewportSize.height.toFloat(),
                                            oldScale = oldScale,
                                            newScale = newScale,
                                            oldPanX = panOffset.x,
                                            oldPanY = panOffset.y,
                                            centroidX = if (centroid.isSpecified) centroid.x else viewportSize.width / 2f,
                                            centroidY = if (centroid.isSpecified) centroid.y - topInset else viewportSize.height / 2f,
                                            panDeltaX = pan.x,
                                            panDeltaY = pan.y
                                        )
                                        zoomScale = if (newScale <= 1.02f) 1.0f else newScale
                                        panOffset = Offset(nextPanX, nextPanY)
                                    }
                                    event.changes.forEach { change ->
                                        if (change.position != change.previousPosition) change.consume()
                                    }
                                }
                            }
                        } while (event.changes.any { it.pressed })
                        if (isHorizontalPageSwipe && viewportSize.width > 0) {
                            val threshold = minOf(viewportSize.width * 0.14f, 120f)
                            when {
                                pageDragOffset < -threshold -> viewModel.nextPage()
                                pageDragOffset > threshold -> viewModel.previousPage()
                            }
                        }
                    } finally {
                        pageDragOffset = 0f
                    }
                }
            }
    ) {
        // Main reading content with hardware-accelerated Zoom & Pan graphics layer
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = readingTopPadding, bottom = readingBottomPadding)
                .clipToBounds()
                .nestedScroll(writingScrollGuard)
                .onSizeChanged { size ->
                    if (size.width > 0 && size.height > 0) {
                        viewportSize = size
                        viewModel.setViewportDimensions(size.width, size.height)
                    }
                }
                .graphicsLayer {
                    scaleX = zoomScale
                    scaleY = zoomScale
                    translationX = panOffset.x + pageDragOffset
                    translationY = panOffset.y
                },
            contentAlignment = Alignment.Center
        ) {
            val firstBitmap = state.currentPageBitmap
            val secondBitmap = state.secondPageBitmap
            when {
                state.isLoadingPage && firstBitmap == null -> {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
                firstBitmap != null -> {
                    val firstImageBitmap = remember(firstBitmap) { firstBitmap.asImageBitmap() }
                    when (effectiveViewMode) {
                        ReaderViewMode.VERTICAL_SCROLL -> {
                            val listState = rememberLazyListState(
                                initialFirstVisibleItemIndex = state.currentPage.coerceIn(0, maxOf(0, state.totalPages - 1))
                            )
                            LaunchedEffect(state.currentPage) {
                                if (!listState.isScrollInProgress && listState.firstVisibleItemIndex != state.currentPage) {
                                    listState.scrollToItem(state.currentPage.coerceIn(0, maxOf(0, state.totalPages - 1)))
                                }
                            }
                            LaunchedEffect(listState) {
                                snapshotFlow { listState.firstVisibleItemIndex }
                                    .distinctUntilChanged()
                                    .collect { visiblePage ->
                                        if (listState.isScrollInProgress) {
                                            viewModel.onVerticalScrollPageVisible(visiblePage)
                                        }
                                    }
                            }
                            LazyColumn(
                                state = listState,
                                userScrollEnabled = !movementLocked && zoomScale <= 1.05f,
                                modifier = Modifier.fillMaxSize(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(count = state.totalPages, key = { it }) { pageIndex ->
                                    val pageBmp by produceState<android.graphics.Bitmap?>(
                                        initialValue = if (pageIndex == state.currentPage) firstBitmap else null,
                                        key1 = pageIndex,
                                        key2 = state.settings
                                    ) {
                                        value = viewModel.renderPageForVerticalScroll(pageIndex)
                                    }
                                    val pageRatio = viewModel.getPageAspectRatio(pageIndex)
                                        .takeIf { it > 0.1f } ?: (1f / 1.4f)
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = state.settings.marginHorizontalDp.dp)
                                            .aspectRatio(pageRatio),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        val bmp = pageBmp
                                        if (bmp != null && !bmp.isRecycled) {
                                            val imgBmp = remember(bmp) { bmp.asImageBitmap() }
                                            Image(
                                                bitmap = imgBmp,
                                                contentDescription = "Página ${pageIndex + 1}",
                                                contentScale = ContentScale.Fit,
                                                filterQuality = FilterQuality.High,
                                                colorFilter = pageColorFilter,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                            val activeScrollTile = state.zoomTile?.takeIf {
                                                it.page == pageIndex && !it.bitmap.isRecycled
                                            }
                                            if (activeScrollTile != null) {
                                                val tileImg = remember(activeScrollTile.bitmap) { activeScrollTile.bitmap.asImageBitmap() }
                                                Canvas(modifier = Modifier.fillMaxSize()) {
                                                    val fit = PageDrawingGeometry.fitRect(size.width, size.height, pageRatio)
                                                    val dstLeft = (fit.left + activeScrollTile.region.left * fit.width).roundToInt()
                                                    val dstTop = (fit.top + activeScrollTile.region.top * fit.height).roundToInt()
                                                    val dstW = (activeScrollTile.region.width() * fit.width).roundToInt().coerceAtLeast(1)
                                                    val dstH = (activeScrollTile.region.height() * fit.height).roundToInt().coerceAtLeast(1)
                                                    drawImage(
                                                        image = tileImg,
                                                        dstOffset = IntOffset(dstLeft, dstTop),
                                                        dstSize = IntSize(dstW, dstH),
                                                        filterQuality = FilterQuality.High,
                                                        colorFilter = pageColorFilter
                                                    )
                                                }
                                            }
                                            StylusInkingLayer(
                                                modifier = Modifier.matchParentSize(),
                                                page = pageIndex,
                                                savedStrokes = viewModel.strokesForPage(pageIndex),
                                                pageAspectRatio = viewModel.getPageAspectRatio(pageIndex),
                                                pageTextRange = viewModel.getPageTextRange(pageIndex),
                                                pageTextLayout = state.pageText[pageIndex]?.layout,
                                                writingMode = state.writingMode,
                                                inputScale = settledZoomScale,
                                                currentTool = state.currentDrawingTool,
                                                currentColorHex = state.currentStrokeColorHex,
                                                currentStrokeWidth = state.currentStrokeWidth,
                                                onStrokeFinished = { viewModel.onStrokeFinished(it) },
                                                onDeleteStroke = { viewModel.deleteStroke(it) },
                                                onPageActive = viewModel::setActiveInkPage,
                                                onCitation = if (state.book?.format?.equals("PDF", true) == true && !isPresenting) ({ citationTarget = it }) else null,
                                                removedStrokes = viewModel.strokesForRemovedPage(pageIndex),
                                                onRemovedStrokesApplied = viewModel::acknowledgeRemovedInkStrokes,
                                            )
                                            PageTextSelectionOverlay(
                                                spokenOffset = externalWord?.takeIf { it.first == pageIndex }?.second ?: if (state.ttsPage == pageIndex) state.ttsWord else -1,
                                                onSpokenWordTapped = if (state.isTtsActive && state.ttsPage == pageIndex) ({ offset -> viewModel.seekTtsToOffset(offset) }) else null,
                                                modifier = Modifier.matchParentSize(),
                                                page = pageIndex,
                                                pageAspectRatio = viewModel.getPageAspectRatio(pageIndex),
                                                pageTextLayout = state.pageText[pageIndex]?.layout,
                                                enabled = !state.writingMode && !isPresenting,
                                                zoomScale = zoomScale,
                                                selection = activeTextSelection,
                                                onSelectionChanged = {
                                                    activeTextSelection = it
                                                    if (it != null) selectedHighlight = null
                                                },
                                                highlights = viewModel.strokesForPage(pageIndex),
                                                onHighlightTapped = { selectedHighlight = it }
                                            )
                                        } else {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(28.dp),
                                                strokeWidth = 2.dp
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        ReaderViewMode.DOUBLE_PAGE -> {
                            Row(
                                modifier = Modifier.fillMaxSize(),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Image(
                                        bitmap = firstImageBitmap,
                                        contentDescription = "Página ${state.currentPage + 1}",
                                        contentScale = ContentScale.Fit,
                                        filterQuality = FilterQuality.High,
                                        colorFilter = pageColorFilter,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    StylusInkingLayer(
                                        page = state.currentPage,
                                        savedStrokes = viewModel.strokesForPage(state.currentPage),
                                        pageAspectRatio = viewModel.getPageAspectRatio(state.currentPage),
                                        pageTextRange = viewModel.getPageTextRange(state.currentPage),
                                        pageTextLayout = state.pageText[state.currentPage]?.layout,
                                        writingMode = state.writingMode,
                                        inputScale = settledZoomScale,
                                        currentTool = state.currentDrawingTool,
                                        currentColorHex = state.currentStrokeColorHex,
                                        currentStrokeWidth = state.currentStrokeWidth,
                                        onStrokeFinished = { viewModel.onStrokeFinished(it) },
                                        onDeleteStroke = { viewModel.deleteStroke(it) },
                                        onPageActive = viewModel::setActiveInkPage,
                                        onCitation = if (state.book?.format?.equals("PDF", true) == true && !isPresenting) ({ citationTarget = it }) else null,
                                        removedStrokes = viewModel.strokesForRemovedPage(state.currentPage),
                                        onRemovedStrokesApplied = viewModel::acknowledgeRemovedInkStrokes,
                                    )
                                    PageTextSelectionOverlay(
                                        spokenOffset = externalWord?.takeIf { it.first == state.currentPage }?.second ?: if (state.ttsPage == state.currentPage) state.ttsWord else -1,
                                        onSpokenWordTapped = if (state.isTtsActive && state.ttsPage == state.currentPage) ({ offset -> viewModel.seekTtsToOffset(offset) }) else null,
                                        page = state.currentPage,
                                        pageAspectRatio = viewModel.getPageAspectRatio(state.currentPage),
                                        pageTextLayout = state.pageText[state.currentPage]?.layout,
                                        enabled = !state.writingMode && !isPresenting,
                                        zoomScale = zoomScale,
                                        selection = activeTextSelection,
                                        onSelectionChanged = {
                                            activeTextSelection = it
                                            if (it != null) selectedHighlight = null
                                        },
                                        highlights = viewModel.strokesForPage(state.currentPage),
                                        onHighlightTapped = { selectedHighlight = it }
                                    )
                                }

                                Spacer(
                                    modifier = Modifier
                                        .width(1.dp)
                                        .fillMaxHeight()
                                        .background(
                                            if (isOled) Color.Transparent
                                            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                                        )
                                )

                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (secondBitmap != null) {
                                        val secondImageBitmap = remember(secondBitmap) { secondBitmap.asImageBitmap() }
                                        Image(
                                            bitmap = secondImageBitmap,
                                            contentDescription = "Página ${state.currentPage + 2}",
                                            contentScale = ContentScale.Fit,
                                            filterQuality = FilterQuality.High,
                                            colorFilter = pageColorFilter,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                        StylusInkingLayer(
                                            page = state.currentPage + 1,
                                            savedStrokes = viewModel.strokesForPage(state.currentPage + 1),
                                            pageAspectRatio = viewModel.getPageAspectRatio(state.currentPage + 1),
                                            pageTextRange = viewModel.getPageTextRange(state.currentPage + 1),
                                            pageTextLayout = state.pageText[state.currentPage + 1]?.layout,
                                            writingMode = state.writingMode,
                                            inputScale = settledZoomScale,
                                            currentTool = state.currentDrawingTool,
                                            currentColorHex = state.currentStrokeColorHex,
                                            currentStrokeWidth = state.currentStrokeWidth,
                                            onStrokeFinished = { viewModel.onStrokeFinished(it) },
                                            onDeleteStroke = { viewModel.deleteStroke(it) },
                                            onPageActive = viewModel::setActiveInkPage,
                                        onCitation = if (state.book?.format?.equals("PDF", true) == true && !isPresenting) ({ citationTarget = it }) else null,
                                            removedStrokes = viewModel.strokesForRemovedPage(state.currentPage + 1),
                                            onRemovedStrokesApplied = viewModel::acknowledgeRemovedInkStrokes,
                                        )
                                        PageTextSelectionOverlay(
                                            spokenOffset = externalWord?.takeIf { it.first == state.currentPage + 1 }?.second ?: if (state.ttsPage == state.currentPage + 1) state.ttsWord else -1,
                                            onSpokenWordTapped = if (state.isTtsActive && state.ttsPage == state.currentPage + 1) ({ offset -> viewModel.seekTtsToOffset(offset) }) else null,
                                            page = state.currentPage + 1,
                                            pageAspectRatio = viewModel.getPageAspectRatio(state.currentPage + 1),
                                            pageTextLayout = state.pageText[state.currentPage + 1]?.layout,
                                            enabled = !state.writingMode && !isPresenting,
                                            zoomScale = zoomScale,
                                            selection = activeTextSelection,
                                            onSelectionChanged = {
                                                activeTextSelection = it
                                                if (it != null) selectedHighlight = null
                                            },
                                            highlights = viewModel.strokesForPage(state.currentPage + 1),
                                            onHighlightTapped = { selectedHighlight = it }
                                        )
                                    }
                                }
                            }
                        }
                        else -> {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                Image(
                                    bitmap = firstImageBitmap,
                                    contentDescription = "Página ${state.currentPage + 1}",
                                    contentScale = ContentScale.Fit,
                                    filterQuality = FilterQuality.High,
                                    colorFilter = pageColorFilter,
                                    modifier = Modifier.fillMaxSize()
                                )
                                val activeTile = state.zoomTile?.takeIf {
                                    it.page == state.currentPage && !it.bitmap.isRecycled
                                }
                                if (activeTile != null) {
                                    val tileImageBitmap = remember(activeTile.bitmap) { activeTile.bitmap.asImageBitmap() }
                                    val tileAspectRatio = viewModel.getPageAspectRatio(state.currentPage)
                                        .takeIf { it > 0f }
                                        ?: (firstBitmap.width.toFloat() / firstBitmap.height.coerceAtLeast(1))
                                    Canvas(modifier = Modifier.fillMaxSize()) {
                                        val fit = PageDrawingGeometry.fitRect(size.width, size.height, tileAspectRatio)
                                        val dstLeft = (fit.left + activeTile.region.left * fit.width).roundToInt()
                                        val dstTop = (fit.top + activeTile.region.top * fit.height).roundToInt()
                                        val dstW = (activeTile.region.width() * fit.width).roundToInt().coerceAtLeast(1)
                                        val dstH = (activeTile.region.height() * fit.height).roundToInt().coerceAtLeast(1)
                                        drawImage(
                                            image = tileImageBitmap,
                                            dstOffset = IntOffset(dstLeft, dstTop),
                                            dstSize = IntSize(dstW, dstH),
                                            filterQuality = FilterQuality.High,
                                            colorFilter = pageColorFilter
                                        )
                                    }
                                }
                                StylusInkingLayer(
                                    page = state.currentPage,
                                    savedStrokes = viewModel.strokesForPage(state.currentPage),
                                    pageAspectRatio = viewModel.getPageAspectRatio(state.currentPage),
                                    pageTextRange = viewModel.getPageTextRange(state.currentPage),
                                    pageTextLayout = state.pageText[state.currentPage]?.layout,
                                    writingMode = state.writingMode,
                                    inputScale = settledZoomScale,
                                    currentTool = state.currentDrawingTool,
                                    currentColorHex = state.currentStrokeColorHex,
                                    currentStrokeWidth = state.currentStrokeWidth,
                                    onStrokeFinished = { viewModel.onStrokeFinished(it) },
                                    onDeleteStroke = { viewModel.deleteStroke(it) },
                                    onPageActive = viewModel::setActiveInkPage,
                                        onCitation = if (state.book?.format?.equals("PDF", true) == true && !isPresenting) ({ citationTarget = it }) else null,
                                    removedStrokes = viewModel.strokesForRemovedPage(state.currentPage),
                                    onRemovedStrokesApplied = viewModel::acknowledgeRemovedInkStrokes,
                                )
                                PageTextSelectionOverlay(
                                    spokenOffset = externalWord?.takeIf { it.first == state.currentPage }?.second ?: if (state.ttsPage == state.currentPage) state.ttsWord else -1,
                                    onSpokenWordTapped = if (state.isTtsActive && state.ttsPage == state.currentPage) ({ offset -> viewModel.seekTtsToOffset(offset) }) else null,
                                    page = state.currentPage,
                                    pageAspectRatio = viewModel.getPageAspectRatio(state.currentPage),
                                    pageTextLayout = state.pageText[state.currentPage]?.layout,
                                    enabled = !state.writingMode && !isPresenting,
                                    zoomScale = zoomScale,
                                    selection = activeTextSelection,
                                    onSelectionChanged = {
                                        activeTextSelection = it
                                        if (it != null) selectedHighlight = null
                                    },
                                    highlights = viewModel.strokesForPage(state.currentPage),
                                    onHighlightTapped = { selectedHighlight = it }
                                )
                            }
                        }
                    }
                }
                state.error != null -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(24.dp)
                    ) {
                        Text(
                            text = "Error al cargar la página",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = state.error ?: "",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }
        }

        // Brillo desde el borde izquierdo, disponible al leer.
        if (state.settings.edgeBrightness && zoomScale <= 1.05f) {
            Box(
                modifier = Modifier
                    .width(48.dp)
                    .fillMaxHeight()
                    .align(Alignment.CenterStart)
                    .pointerInput(Unit) {
                        detectVerticalDragGestures { change, dragAmount ->
                            change.consume()
                            val delta = -dragAmount / 600f
                            val start = currentSettings.brightness.takeIf { it >= 0f } ?: systemBrightness(context)
                            val newBrightness = (start + delta).coerceIn(0.1f, 1.0f)
                            viewModel.updateBrightness(newBrightness)
                        }
                    }
            )
        }

        // Floating on-page text selection tools bar (unscaled by zoom).
        val selectionForBar = activeTextSelection
        if (selectionForBar != null && !state.writingMode && !isPresenting) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = if (state.isControlsVisible) 96.dp else 28.dp)
            ) {
                TextHighlightSelectionBar(
                    isVisible = true,
                    selectedText = selectionForBar.text,
                    bookTitle = state.book?.title ?: "Documento",
                    bookAuthor = state.book?.author ?: "Autor desconocido",
                    page = selectionForBar.page,
                    onHighlightColor = { colorHex ->
                        val layout = state.pageText[selectionForBar.page]?.layout
                        val rects = if (layout != null) {
                            PageTextSelectionMath.selectionLineRects(
                                layout,
                                selectionForBar.startWordIndex,
                                selectionForBar.endWordIndex
                            )
                        } else emptyList()
                        viewModel.addHighlightFromSelection(
                            page = selectionForBar.page,
                            text = selectionForBar.text,
                            colorHex = colorHex,
                            lineRects = rects
                        )
                        activeTextSelection = null
                    },
                    onAddNote = {
                        showSelectionNoteDialog = true
                    },
                    onPlayTts = { text ->
                        narrationSelection = text; narrationDialog = true
                    },
                    onCreateQuoteCard = {
                        showSelectionQuoteCardDialog = true
                    },
                    onShowDictionary = { text ->
                        selectionDictTerm = text
                        selectionDictInitialTab = 0
                        showSelectionDictDialog = true
                    },
                    onTranslate = { text ->
                        selectionDictTerm = text
                        selectionDictInitialTab = 1
                        showSelectionDictDialog = true
                    },
                    onAskAssistant = { text ->
                        assistantSelectionPage = selectionForBar.page
                        assistantSelection = text.take(4_000)
                        activeTextSelection = null
                        showAssistant = true
                    },
                    onDismiss = { activeTextSelection = null }
                )
            }
        }

        val highlightToDelete = selectedHighlight
        if (highlightToDelete != null && selectionForBar == null && !state.writingMode && !isPresenting) {
            val dotColor = remember(highlightToDelete.colorHex) {
                runCatching { Color(android.graphics.Color.parseColor(highlightToDelete.colorHex)) }
                    .getOrDefault(Color(0xFFFEF08A))
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = if (state.isControlsVisible) 96.dp else 28.dp)
            ) {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    tonalElevation = 8.dp,
                    shadowElevation = 8.dp
                ) {
                    Row(
                        modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(18.dp)
                                .clip(CircleShape)
                                .background(dotColor)
                        )
                        TextButton(
                            onClick = {
                                viewModel.deleteStroke(highlightToDelete)
                                selectedHighlight = null
                            }
                        ) {
                            Icon(
                                Icons.Default.Delete,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                "Borrar subrayado",
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        IconButton(
                            onClick = { selectedHighlight = null },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = "Cerrar",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        // Modular dockable reader bubbles (phone & tablet normal reading mode)
        if (!isWindowed && !isPresenting) {
            val isCurrentPageBookmarked = state.bookmarks.any { it.page == state.currentPage }
            ModularReaderOverlay(
                visible = state.isControlsVisible,
                config = readerLayout,
                title = state.book?.title ?: "Documento",
                author = state.book?.author ?: "Autor desconocido",
                currentPage = state.currentPage,
                totalPages = state.totalPages,
                isBookmarked = isCurrentPageBookmarked,
                pageQuotesCount = state.quotes.count { it.page == state.currentPage },
                currentTheme = effectiveTheme,
                movementLocked = movementLocked,
                isWritingMode = state.writingMode,
                isOled = isOled,
                isPdf = isPdf,
                fontSize = state.settings.fontSizeSp,
                zoomScale = zoomScale,
                chapters = state.outline,
                bookmarkPages = state.bookmarks.map { it.page },
                notePages = state.quotes.map { it.page },
                isTtsActive = state.isTtsActive,
                isTtsPlaying = state.isTtsPlaying,
                ttsSleepTimerMinutes = state.ttsSleepTimerMinutes,
                callbacks = ModularReaderCallbacks(
                    onBack = {
                        viewModel.saveProgressNow()
                        onBack()
                    },
                    onOpenAssistant = { showAssistant = true },
                    onOpenSearch = { showSearchSheet = true },
                    onOpenSettings = { showSettingsSheet = true },
                    onToggleBookmark = { viewModel.toggleBookmark() },
                    onOpenToc = { showTocSheet = true },
                    onReadAloud = if (readerLayout.showReadAloud) ({ narrationDialog = true }) else null,
                    onOpenModulesSheet = { showModulesSheet = true },
                    onOpenMore = { showSettingsSheet = true },
                    onPageChange = { if (!state.writingMode || !navigationIsStylus[0]) viewModel.goToPage(it) },
                    onPreviousPage = { if (!state.writingMode || !navigationIsStylus[0]) viewModel.previousPage() },
                    onNextPage = { if (!state.writingMode || !navigationIsStylus[0]) viewModel.nextPage() },
                    onThemeChange = { viewModel.updateTheme(it) },
                    onToggleOrientation = {
                        (context as? Activity)?.let { currentActivity ->
                            currentActivity.requestedOrientation = if (
                                currentActivity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
                            ) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                        }
                    },
                    onToggleMovementLock = { movementLocked = !movementLocked },
                    onToggleWritingMode = { viewModel.setWritingMode(!state.writingMode) },
                    onMoveModule = { id, edge, offset -> viewModel.moveReaderModule(id, edge, offset) },
                    onOpenStudy = { studyOpen = !studyOpen },
                    onTtsTogglePlay = {
                        if (state.isTtsPlaying) viewModel.pauseTts() else viewModel.resumeTts()
                    },
                    onTtsNext = { viewModel.nextTtsSentence() },
                    onTtsPrevious = { viewModel.previousTtsSentence() },
                    onTtsPrevWord = { viewModel.stepTtsWord(-1) },
                    onTtsNextWord = { viewModel.stepTtsWord(1) },
                    onTtsStop = { viewModel.stopTts() },
                    onTtsSleepTimer = { minutes -> viewModel.setTtsSleepTimer(minutes) }
                ),
                modifier = Modifier.fillMaxSize()
            )
        }

        // Top Bar Overlay (windowed mode only)
        AnimatedVisibility(
            visible = isWindowed,
            enter = fadeIn() + slideInVertically(),
            exit = fadeOut() + slideOutVertically(),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            if (isWindowed) {
                WindowedReaderBar(
                    title = state.book?.title ?: "Documento",
                    currentPage = state.currentPage,
                    totalPages = state.totalPages,
                    onBack = {
                        viewModel.saveProgressNow()
                        onBack()
                    },
                    onPreviousPage = { viewModel.previousPage() },
                    onNextPage = { viewModel.nextPage() },
                    modifier = Modifier.onSizeChanged { size ->
                        if (size.height > 0) {
                            topBarHeightPx = size.height
                        }
                    }
                )
            } else {
                val isCurrentPageBookmarked = state.bookmarks.any { it.page == state.currentPage }
                ReaderTopBar(
                    onStudy = { studyOpen = !studyOpen },
                    title = state.book?.title ?: "Documento",
                    author = state.book?.author ?: "Autor desconocido",
                    currentPage = state.currentPage,
                    totalPages = state.totalPages,
                    isBookmarked = isCurrentPageBookmarked,
                    onBack = {
                        viewModel.saveProgressNow()
                        onBack()
                    },
                    onToggleBookmark = { viewModel.toggleBookmark() },
                    onAddQuote = { showAddQuoteDialog = true },
                    onOpenToc = { showTocSheet = true },
                    onOpenSearch = { showSearchSheet = true },
                    onOpenAssistant = { showAssistant = true },
                    onAddToHistory = { viewModel.addToReadingNow() },
                    onManagePdfPages = ::managePdfPages,
                    onCreateSearchableCopy = ::createSearchableCopy,
                    onExportPdfImages = { state.book?.let { exportImagesLauncher.launch("${it.title}.zip") } },
                    onExportPdfText = { state.book?.let { exportTextLauncher.launch("${it.title}.txt") } },
                    onSignPdf = ::signPdf,
                    canStartPresentation = isPdf,
                    isPdf = isPdf,
                    onStartTts = { narrationDialog = true },
                    onStartPresentation = ::startPresentation,
                    onOpenSettings = { showSettingsSheet = true },
                    onOpenReview = { showReviewDialog = true },
                    onOpenTextSelector = { showTextSelectorSheet = true },
                    onOpenTranslate = { showTranslateDialog = true },
                    pageQuotesCount = state.quotes.count { it.page == state.currentPage },
                    isWritingMode = state.writingMode,
                    onWritingModeToggle = { viewModel.setWritingMode(!state.writingMode) },
                    onShareFile = {
                        state.book?.let { b ->
                            val file = File(b.filePath)
                            if (file.exists()) {
                                val uri = try {
                                    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                                } catch (_: Exception) {
                                    Uri.fromFile(file)
                                }
                                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "application/*"
                                    putExtra(Intent.EXTRA_STREAM, uri)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(Intent.createChooser(shareIntent, "Compartir ${b.title}"))
                            }
                        }
                    },
                    onAddToCollections = { showCollectionsDialog = true },
                    onMoveToTrash = {
                        viewModel.moveToTrash()
                        onBack()
                    },
                    onOpenDocumentDetails = onOpenDocumentDetails,
                    isOled = isOled,
                    modifier = Modifier.onSizeChanged { size ->
                        if (size.height > 0) {
                            topBarHeightPx = size.height
                        }
                    }
                )
            }
        }

        // Floating Page Notes Badge indicator
        val currentPageQuotes = remember(state.quotes, state.currentPage) {
            state.quotes.filter { it.page == state.currentPage }
        }
        if (currentPageQuotes.isNotEmpty() && state.isControlsVisible && !isWindowed && !isPresenting) {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.94f),
                shadowElevation = 6.dp,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(top = 58.dp, end = 16.dp)
                    .clickable { showTocSheet = true }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.EditNote,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "${currentPageQuotes.size} nota${if (currentPageQuotes.size > 1) "s" else ""}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
        }

        if (state.writingMode && !isPresenting) {
            var barOffset by remember { mutableStateOf(Offset.Zero) }
            var panelSize by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .safeDrawingPadding()
                    .padding(
                        top = if (readingTopPadding > 0.dp) readingTopPadding + 8.dp else 12.dp,
                        bottom = if (readingBottomPadding > 0.dp) readingBottomPadding + 8.dp else 12.dp,
                        start = 12.dp,
                        end = 12.dp
                    )
            ) {
                val dx = ((constraints.maxWidth - panelSize.width) / 2).coerceAtLeast(0)
                val dy = (constraints.maxHeight - panelSize.height).coerceAtLeast(0)
                ReaderWritingPanel(
                    currentTool = state.currentDrawingTool,
                    currentColorHex = state.currentStrokeColorHex,
                    currentStrokeWidth = state.currentStrokeWidth,
                    canUndo = state.canUndo,
                    canRedo = state.canRedo,
                    canClear = state.canUndo,
                    onToolSelected = viewModel::setDrawingTool,
                    onColorSelected = viewModel::setDrawingColor,
                    onStrokeWidthSelected = viewModel::setDrawingStrokeWidth,
                    onUndo = { viewModel.undoLastStroke() },
                    onRedo = { viewModel.redoLastStroke() },
                    onClearPage = { viewModel.clearPageStrokes() },
                    onClose = { viewModel.setWritingMode(false) },
                    textStatus = activePageText?.status ?: "Preparando texto…",
                    modifier = Modifier.align(Alignment.TopCenter)
                        .offset { androidx.compose.ui.unit.IntOffset(barOffset.x.toInt().coerceIn(-dx, dx), barOffset.y.toInt().coerceIn(0, dy)) }
                        .onSizeChanged { panelSize = it }
                        .pointerInput(dx, dy) {
                            detectDragGesturesAfterLongPress { change, delta ->
                                change.consume()
                                barOffset = Offset((barOffset.x + delta.x).coerceIn(-dx.toFloat(), dx.toFloat()),
                                    (barOffset.y + delta.y).coerceIn(0f, dy.toFloat()))
                            }
                        }
                )
            }
        }
        // Bottom Bar Overlay (kept hidden when modular bubbles are active)
        AnimatedVisibility(
            visible = false,
            enter = fadeIn(animationSpec = tween(180)) + slideInVertically(animationSpec = tween(180), initialOffsetY = { it }),
            exit = fadeOut(animationSpec = tween(140)) + slideOutVertically(animationSpec = tween(140), targetOffsetY = { it }),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            ReaderBottomBar(
                currentPage = state.currentPage,
                totalPages = state.totalPages,
                currentTheme = effectiveTheme,
                fontSize = state.settings.fontSizeSp,
                brightness = state.settings.brightness,
                isPdf = isPdf,
                movementLocked = movementLocked,
                isOled = isOled,
                onPageChange = { if (!state.writingMode || !navigationIsStylus[0]) viewModel.goToPage(it) },
                onNextPage = { if (!state.writingMode || !navigationIsStylus[0]) viewModel.nextPage() },
                onPreviousPage = { if (!state.writingMode || !navigationIsStylus[0]) viewModel.previousPage() },
                onThemeChange = { viewModel.updateTheme(it) },
                onFontSizeChange = { viewModel.updateFontSize(it) },
                onBrightnessChange = { viewModel.updateBrightness(it) },
                onToggleOrientation = {
                    (context as? Activity)?.let { currentActivity ->
                        currentActivity.requestedOrientation = if (
                            currentActivity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
                        ) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                    }
                },
                onToggleMovementLock = { movementLocked = !movementLocked },
                estimatedMinutesRemaining = state.estimatedMinutesRemaining,
                readingAnchorPage = state.readingAnchorPage,
                chapters = state.outline,
                bookmarkPages = state.bookmarks.map { it.page },
                notePages = state.quotes.map { it.page },
                onReturnToAnchor = {
                    state.readingAnchorPage?.takeIf { !state.writingMode || !navigationIsStylus[0] }?.let {
                        viewModel.goToPage(it)
                        viewModel.resetReadingAnchor()
                    }
                },
                modifier = Modifier.onSizeChanged { size ->
                    if (size.height > 0) {
                        bottomBarHeightPx = size.height
                    }
                }
            )
        }


        // TTS Player floating bar (windowed & presentation modes only; normal reader uses the dockable NARRATION bubble)
        external?.let { export ->
            org.readera.openreadera.ui.reader.components.ElevenControls(
                export, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 80.dp),
                onPosition = { pos ->
                    externalWord = pos
                    if (pos != null && narrationSelection == null && pos.first != state.currentPage) viewModel.goToPage(pos.first)
                },
                dismiss = { external = null; externalWord = null }
            )
        }
        if (state.isTtsActive && (isWindowed || isPresenting || !readerLayout.stateFor(org.readera.openreadera.data.model.ReaderModuleId.NARRATION).enabled)) {
            TtsPlayerBar(
                isPlaying = state.isTtsPlaying,
                currentText = state.ttsText,
                sleepTimerMinutes = state.ttsSleepTimerMinutes,
                onSelectSleepTimer = { minutes -> viewModel.setTtsSleepTimer(minutes) },
                onTogglePlay = {
                    if (state.isTtsPlaying) viewModel.pauseTts() else viewModel.resumeTts()
                },
                onNext = { viewModel.nextTtsSentence() },
                onPrevious = { viewModel.previousTtsSentence() },
                onPrevWord = { viewModel.stepTtsWord(-1) },
                onNextWord = { viewModel.stepTtsWord(1) },
                onStop = { viewModel.stopTts() },
                isOled = isOled,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = if (isPresenting) 112.dp else if (state.isControlsVisible && !isWindowed) 108.dp else 24.dp)
            )
        }

        // Floating Zoom Control Pill (appears whenever zoomed in > 1.05x)
        AnimatedVisibility(
            visible = zoomScale > 1.05f,
            enter = fadeIn(animationSpec = tween(180)) + slideInVertically(animationSpec = tween(180), initialOffsetY = { it }),
            exit = fadeOut(animationSpec = tween(140)) + slideOutVertically(animationSpec = tween(140), targetOffsetY = { it }),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = if (state.isControlsVisible && !isWindowed) 185.dp else 28.dp)
        ) {
            ZoomControlPill(
                zoomScale = zoomScale,
                isOled = isOled,
                onZoomIn = { applyZoom(zoomScale + 0.25f) },
                onZoomOut = { applyZoom(zoomScale - 0.25f) },
                onResetZoom = { applyZoom(1.0f) }
            )
        }
        if (isPresenting) {
            val presentationPenColor = remember(state.currentStrokeColorHex) {
                try {
                    Color(android.graphics.Color.parseColor(state.currentStrokeColorHex))
                } catch (_: Exception) {
                    Color(0xFFFFD54F)
                }
            }
            val density = LocalDensity.current
            val presentationPenStrokeWidth = remember(state.currentStrokeWidth, density) {
                with(density) {
                    (state.currentStrokeWidth.takeIf { it in 1f..32f } ?: 4f).dp.toPx()
                }
            }

            PresentationAnnotationLayer(
                enabled = presentationPenEnabled && !presentationBlackout,
                strokes = presentationAnnotations[state.currentPage] ?: emptyList(),
                currentColor = presentationPenColor,
                strokeWidth = presentationPenStrokeWidth,
                onStrokeFinished = { stroke ->
                    val page = state.currentPage
                    val currentList = presentationAnnotations[page] ?: emptyList()
                    presentationAnnotations = presentationAnnotations + (page to (currentList + stroke))
                    presentationActivity++
                }
            )

            if (presentationBlackout) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black)
                )
            }

            PresentationLaserPointer(
                enabled = laserPointerEnabled,
                position = laserPointerPosition,
                onPositionChanged = { laserPointerPosition = it }
            )

            AnimatedVisibility(
                visible = presentationControlsVisible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 20.dp)
            ) {
                PresentationControlBar(
                    title = state.book?.title ?: "Documento",
                    currentPage = state.currentPage + 1,
                    totalPages = state.totalPages,
                    elapsedSeconds = presentationElapsedSeconds,
                    canGoPrevious = state.currentPage > 0,
                    canGoNext = state.currentPage < state.totalPages - 1,
                    isBlackout = presentationBlackout,
                    isLaserPointerEnabled = laserPointerEnabled,
                    isPenEnabled = presentationPenEnabled,
                    canClearAnnotations = !presentationAnnotations[state.currentPage].isNullOrEmpty(),
                    onExit = exitPresentation,
                    onPreviousPage = {
                        viewModel.previousPage()
                        presentationActivity++
                    },
                    onNextPage = {
                        viewModel.nextPage()
                        presentationActivity++
                    },
                    onToggleBlackout = {
                        presentationBlackout = !presentationBlackout
                        presentationActivity++
                    },
                    onToggleLaserPointer = {
                        val next = !laserPointerEnabled
                        laserPointerEnabled = next
                        if (next) {
                            presentationPenEnabled = false
                        }
                        laserPointerPosition = null
                        presentationControlsVisible = true
                        presentationActivity++
                    },
                    onTogglePen = {
                        val next = !presentationPenEnabled
                        presentationPenEnabled = next
                        if (next) {
                            laserPointerEnabled = false
                            laserPointerPosition = null
                        }
                        presentationControlsVisible = true
                        presentationActivity++
                    },
                    onClearAnnotations = {
                        presentationAnnotations = presentationAnnotations - state.currentPage
                        presentationActivity++
                    }
                )
            }
        }
    }

    BackHandler(enabled = studyOpen) { studyOpen = false }
    if (studyOpen && !isPresenting) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterEnd) {
            ReaderStudyPanel(
                currentBookId = state.book?.id ?: 0L,
                openTab = onOpenReader,
                saveInk = viewModel::saveComparisonInk,
                currentPage = state.currentPage,
                quotes = state.quotes,
                history = readingHistory.toList(),
                historyIndex = historyIndex,
                onHistory = { index ->
                    readingHistory.getOrNull(index)?.let { page ->
                        historyIndex = index
                        viewModel.goToPage(page)
                    }
                },
                onNavigate = { viewModel.goToPage(it) },
                onSaveNote = { viewModel.addQuote("", it, "#FFE082") },
                onReferences = { studyOpen = false; showTocSheet = true },
                onClose = { studyOpen = false },
                modifier = if (studyWide) Modifier.width(380.dp).fillMaxHeight() else Modifier.fillMaxSize()
            )
        }
    }

    // Modal Sheets & Dialogs
    if (showSettingsSheet) {
        ReadingSettingsSheet(
            settings = state.settings,
            isFixedLayout = isFixedDoc,
            documentFormat = state.book?.format.orEmpty(),
            zoomScale = zoomScale,
            onZoomChange = { applyZoom(it) },
            onDismiss = { showSettingsSheet = false },
            onThemeChange = { viewModel.updateTheme(it) },
            onViewModeChange = { viewModel.updateViewMode(it) },
            onFontSizeChange = { viewModel.updateFontSize(it) },
            onLineSpacingChange = { viewModel.updateLineSpacing(it) },
            onMarginChange = { viewModel.updateMargin(it) },
            onToggleFontBold = { viewModel.updateFontBold(it) },
            onFontFamilyChange = { viewModel.updateFontFamily(it) },
            onToggleBionicReading = { viewModel.toggleBionicReading() },
            onOpenGeneralSettings = {
                showSettingsSheet = false
                onOpenAppSettings()
            }
        )
    }

    if (showTocSheet) {
        TocBookmarksSheet(
            outline = state.outline,
            bookmarks = state.bookmarks,
            quotes = state.quotes,
            currentPage = state.currentPage,
            onDismiss = { showTocSheet = false },
            onNavigateToPage = { viewModel.goToPage(it) },
            onDeleteBookmark = { viewModel.deleteBookmark(it) },
            onDeleteQuote = { viewModel.deleteQuote(it) },
            onUpdateQuote = { viewModel.updateQuote(it) },
            onAddQuoteOnPage = { showAddQuoteDialog = true },
            onDeleteAllBookmarks = { viewModel.deleteAllBookmarks() },
            onDeleteAllQuotes = { viewModel.deleteAllQuotes() }
        )
    }

    if (showSearchSheet) {
        SearchSheet(
            searchResults = state.searchResults,
            isSearching = state.isSearching,
            onSearch = { viewModel.search(it) },
            onDismiss = { viewModel.search(""); showSearchSheet = false },
            onNavigateToPage = { page ->
                viewModel.goToPage(page)
                viewModel.search("")
                showSearchSheet = false
            }
        )
    }

    state.book?.let { currentBook ->
        if (showCollectionsDialog) {
            BookCollectionsDialog(
                bookTitle = currentBook.title,
                allCollections = allCollections,
                initialSelectedIds = currentCollections.map { it.id }.toSet(),
                onSave = viewModel::saveCollections,
                onCreateNewCollection = {
                    showCollectionsDialog = false
                    showCreateCollectionDialog = true
                },
                onDismiss = { showCollectionsDialog = false }
            )
        }
    }

    if (showCreateCollectionDialog) {
        CreateCollectionDialog(
            onConfirm = { name ->
                viewModel.createCollection(name)
                showCreateCollectionDialog = false
            },
            onDismiss = { showCreateCollectionDialog = false }
        )
    }

    if (showAddQuoteDialog) {
        val resolvedText = currentPageText?.layout?.text.orEmpty()
        if ((currentPageText == null || currentPageText.isLoading || resolvedText.isBlank()) && !quoteWithoutText) {
            AlertDialog(
                onDismissRequest = { showAddQuoteDialog = false },
                title = { Text("Texto de la página") },
                text = { Text(currentPageText?.status ?: "Preparando texto…") },
                confirmButton = {
                    if (currentPageText?.isLoading == false) {
                        TextButton(onClick = { quoteWithoutText = true }) { Text("Añadir nota manual") }
                    } else TextButton(onClick = { showAddQuoteDialog = false }) { Text("Cerrar") }
                },
                dismissButton = {
                    if (currentPageText?.isLoading == false) {
                        TextButton(onClick = { showAddQuoteDialog = false }) { Text("Cerrar") }
                    }
                }
            )
        } else {

        AddQuoteDialog(
            initialText = resolvedText.take(250).trim(),
            page = state.currentPage,
            onDismiss = { showAddQuoteDialog = false },
            onSaveQuote = { text, note, colorHex ->
                viewModel.addQuote(text, note, colorHex)
                showAddQuoteDialog = false
            }
        )
        }
    }

    if (showReviewDialog) {
        ReviewDialog(
            initialRating = state.book?.rating ?: 0f,
            initialReview = state.book?.review ?: "",
            onSave = { rating, review ->
                viewModel.updateReview(rating, review)
            },
            onDismiss = { showReviewDialog = false }
        )
    }

    if (showTextSelectorSheet) {
        val resolvedText = currentPageText?.layout?.text.orEmpty()
        InteractiveTextSelectorSheet(
            isVisible = showTextSelectorSheet,
            pageText = resolvedText,
            textStatus = currentPageText?.status ?: "Preparando texto…",
            page = state.currentPage,
            bookTitle = state.book?.title ?: "Documento",
            bookAuthor = state.book?.author ?: "Autor desconocido",
            onSaveQuote = { text, note, colorHex ->
                viewModel.addQuote(text, note, colorHex)
                showTextSelectorSheet = false
            },
            onPlayTts = { text ->
                narrationSelection = text; narrationDialog = true
            },
            onAskAssistant = { text ->
                showTextSelectorSheet = false
                assistantSelectionPage = state.currentPage
                assistantSelection = text.take(4_000)
                showAssistant = true
            },
            onDismiss = { showTextSelectorSheet = false }
        )
    }

    if (showSelectionNoteDialog && activeTextSelection != null) {
        val sel = activeTextSelection!!
        AddQuoteDialog(
            initialText = sel.text,
            page = sel.page,
            onDismiss = { showSelectionNoteDialog = false },
            onSaveQuote = { text, note, colorHex ->
                viewModel.addQuote(text, note, colorHex, page = sel.page)
                showSelectionNoteDialog = false
                activeTextSelection = null
            }
        )
    }

    if (showSelectionQuoteCardDialog && activeTextSelection != null) {
        val sel = activeTextSelection!!
        QuoteCardDialog(
            quoteText = sel.text,
            bookTitle = state.book?.title ?: "Documento",
            bookAuthor = state.book?.author ?: "Autor desconocido",
            page = sel.page,
            onDismiss = { showSelectionQuoteCardDialog = false }
        )
    }

    if (showSelectionDictDialog) {
        DictionaryTranslationDialog(
            term = selectionDictTerm,
            initialTab = selectionDictInitialTab,
            onPlayTts = { text -> narrationSelection = text; narrationDialog = true },
            onDismiss = { showSelectionDictDialog = false }
        )
    }

    if (showModulesSheet) {
        ReaderModulesSheet(
            isVisible = true,
            config = readerLayout,
            onSetEnabled = viewModel::setReaderModuleEnabled,
            onReadAloudVisible = viewModel::setReadAloudVisible,
            onMoveModule = { id, edge -> viewModel.moveReaderModule(id, edge) },
            onReset = viewModel::resetReaderLayout,
            onDismiss = { showModulesSheet = false }
        )
    }

    if (showTranslateDialog) {
        DocumentTranslationDialog(
            bookTitle = state.book?.title ?: "Documento",
            currentPage = state.currentPage,
            getCurrentPageText = { currentPageText?.layout?.text.orEmpty() },
            sourcePath = state.book?.filePath.orEmpty(),
            onBookGenerated = { file ->
                viewModel.scanGeneratedBook(file)
            },
            onDismiss = { showTranslateDialog = false }
        )
    }
    if (showPageManager) {
        val book = state.book
        if (book != null) {
            PdfPageManagerScreen(
                title = book.title,
                pageCount = pdfPageCount,
                isSaving = pdfSaving,
                error = pdfToolError,
                onSave = { plan ->
                    scope.launch {
                        pdfSaving = true
                        try {
                            val output = outputPdf("edited")
                            pdfEditor.applyPagePlan(
                                File(book.filePath), plan.pageOrder, plan.deletedPageIndices, plan.rotations, output
                            )
                            showPageManager = false
                            registerAndOpen(output)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            pdfToolError = error.message ?: "Plan de páginas no válido"
                        } finally { pdfSaving = false }
                    }
                },
                onExtract = { indices ->
                    scope.launch {
                        pdfSaving = true
                        try {
                            val output = outputPdf("extract")
                            pdfEditor.extractPages(File(book.filePath), indices, output)
                            showPageManager = false
                            registerAndOpen(output)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            pdfToolError = error.message ?: "No se pudieron extraer las páginas"
                        } finally { pdfSaving = false }
                    }
                },
                onDismiss = { if (!pdfSaving) { showPageManager = false; pdfToolError = null } }
            )
        } else showPageManager = false
    }
    if (showPdfSignature) {
        PdfSignatureDialog(
            pageCount = pdfPageCount,
            initialPage = state.currentPage.coerceIn(0, (pdfPageCount - 1).coerceAtLeast(0)),
            isSaving = pdfSaving,
            errorMessage = signatureError,
            onDismiss = {
                if (!pdfSaving) {
                    showPdfSignature = false
                    signatureError = null
                }
            },
            onSave = { signature: PdfVisualSignature ->
                val book = state.book
                if (book == null) {
                    signatureError = "Documento no disponible"
                } else scope.launch {
                    pdfSaving = true
                    signatureError = null
                    try {
                        val output = outputPdf("firma-visual")
                        pdfEditor.addVisualSignature(File(book.filePath), signature, output)
                        registerAndOpen(output)
                        showPdfSignature = false
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        signatureError = "No se pudo guardar la copia. Vuelve a dibujar la firma e inténtalo de nuevo."
                    } finally {
                        pdfSaving = false
                    }
                }
            }
        )
    }
    if (showAssistant && state.totalPages > 0) {
        AiAssistantSheet(
            controller = viewModel.assistant,
            onNavigateAction = navigate@{ target, _, page ->
                when (target) {
                    "gestionar_paginas" -> managePdfPages()
                    "crear_copia_ocr" -> createSearchableCopy()
                    "firmar_pdf" -> signPdf()
                    "presentacion" -> startPresentation()
                    "exportar_imagenes" -> exportImagesLauncher.launch("${state.book?.title}.zip")
                    "exportar_texto" -> exportTextLauncher.launch("${state.book?.title}.txt")
                    "pagina" -> {
                        if (page !in 0 until state.totalPages) return@navigate false
                        viewModel.goToPage(page)
                    }
                    "ajustes" -> onOpenAppSettings()
                    "ficha" -> onOpenDocumentDetails()
                    "indice" -> showTocSheet = true
                    "buscar" -> showSearchSheet = true
                    "estudio" -> studyOpen = true
                    "traduccion" -> showTranslateDialog = true
                    "resaltar" -> showTextSelectorSheet = true
                    "escritura", "cerrar_escritura" -> viewModel.setWritingMode(target == "escritura")
                    "colecciones" -> showCollectionsDialog = true
                    "resena" -> showReviewDialog = true
                    "ajustes_lector" -> showSettingsSheet = true
                    "leer_en_voz_alta" -> viewModel.startTts()
                    "pausar_voz" -> viewModel.pauseTts()
                    "reanudar_voz" -> viewModel.resumeTts()
                    "detener_voz" -> viewModel.stopTts()
                    else -> return@navigate false
                }
                showAssistant = false
                true
            },
            onOpenChat = onOpenChat,
            sourcePath = state.book?.filePath.orEmpty(),
            onCopy = viewModel::scanGeneratedBook,
            documentTitle = state.book?.title ?: "Documento",
            currentPage = state.currentPage,
            pageCount = state.totalPages,
            selectedText = assistantSelection,
            selectedPage = assistantSelectionPage,
            onSelectedTextUsed = { assistantSelection = null },
            onOpenPage = { page ->
                showAssistant = false
                viewModel.goToPage(page)
            },
            onSaveNote = { question, answer, page ->
                viewModel.addQuote(question.ifBlank { "Respuesta del asistente" }, answer, "#BAE6FD", page)
            },
            onOpenSettings = {
                showAssistant = false
                onOpenAppSettings()
            },
            onDismiss = {
                showAssistant = false
                assistantSelection = null
            }
        )
    }
    if (pdfSaving && !showPageManager && !showPdfSignature && pdfProgress == null) {
        AlertDialog(
            onDismissRequest = {},
            confirmButton = {},
            title = { Text("Procesando PDF…") },
            text = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator()
                    Text("La operación puede tardar en documentos grandes.")
                }
            }
        )
    }

    if (pdfProgress != null) {
        AlertDialog(
            onDismissRequest = {},
            confirmButton = {},
            title = { Text("Creando copia con OCR") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    LinearProgressIndicator(progress = { pdfProgress!!.first.toFloat() / pdfProgress!!.second.coerceAtLeast(1) })
                    Text("Página ${pdfProgress!!.first} de ${pdfProgress!!.second}")
                }
            }
        )
    }
}

@Composable
private fun WindowedReaderBar(
    title: String,
    currentPage: Int,
    totalPages: Int,
    onBack: () -> Unit,
    onPreviousPage: () -> Unit,
    onNextPage: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding(),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 3.dp,
        shadowElevation = 2.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) {
                Icon(Icons.Default.ArrowBack, contentDescription = "Volver")
            }
            Text(
                text = title,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "${currentPage + 1}/$totalPages",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            IconButton(
                onClick = onPreviousPage,
                enabled = currentPage > 0,
                modifier = Modifier.size(40.dp)
            ) {
                Icon(Icons.Default.KeyboardArrowLeft, contentDescription = "Página anterior")
            }
            IconButton(
                onClick = onNextPage,
                enabled = totalPages <= 0 || currentPage < totalPages - 1,
                modifier = Modifier.size(40.dp)
            ) {
                Icon(Icons.Default.KeyboardArrowRight, contentDescription = "Página siguiente")
            }
        }
    }
}

@Composable
fun ZoomControlPill(
    zoomScale: Float,
    isOled: Boolean = false,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    onResetZoom: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.extraLarge,
        color = if (isOled) Color(0xFF000000) else MaterialTheme.colorScheme.surfaceColorAtElevation(8.dp).copy(alpha = 0.94f),
        tonalElevation = if (isOled) 0.dp else 6.dp,
        shadowElevation = if (isOled) 0.dp else 8.dp,
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            if (isOled) Color(0xFF2E2E2E) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            IconButton(
                onClick = onZoomOut,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Remove,
                    contentDescription = "Reducir zoom",
                    tint = if (isOled) Color(0xFFEDEDED) else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(18.dp)
                )
            }

            Surface(
                onClick = onResetZoom,
                shape = MaterialTheme.shapes.medium,
                color = if (isOled) Color(0xFF161616) else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.8f),
                modifier = Modifier.height(28.dp)
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "${(zoomScale * 100).toInt()}%",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = if (isOled) Color(0xFFEEEEEE) else MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }

            IconButton(
                onClick = onZoomIn,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = "Aumentar zoom",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(18.dp)
                )
            }

            VerticalDivider(
                modifier = Modifier
                    .height(20.dp)
                    .padding(horizontal = 2.dp),
                color = MaterialTheme.colorScheme.outlineVariant
            )

            TextButton(
                onClick = onResetZoom,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                modifier = Modifier.height(32.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.RestartAlt,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "1x",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

/** Approximate system brightness (0..1), used as the starting point of the first adjustment. */
private fun systemBrightness(context: android.content.Context): Float =
    android.provider.Settings.System.getInt(
        context.contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS, 128
    ).div(255f).coerceIn(0.1f, 1f)
