package org.readera.openreadera.ui.library

import org.readera.openreadera.ui.theme.AxiomTabs
import org.readera.openreadera.ui.theme.AxiomPreferenceGroup
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions.RESULT_FORMAT_PDF
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.readera.openreadera.data.model.Book
import org.readera.openreadera.data.model.BookStatus
import org.readera.openreadera.data.model.Quote
import org.readera.openreadera.ui.reader.components.AddQuoteDialog
import org.readera.openreadera.R
import org.readera.openreadera.ui.library.components.*
import org.readera.openreadera.ui.zlib.ZLibraryScreen
import org.readera.openreadera.ui.catalog.OpdsCatalogScreen
import org.readera.openreadera.ui.papers.AcademicPapersScreen
import org.readera.openreadera.ui.journal.ReadingJournalScreen
import org.readera.openreadera.ui.sync.DriveSyncScreen
import org.readera.openreadera.ui.stats.ReadingStatsScreen
import org.readera.openreadera.ui.manga.ComicsMangaScreen
import org.readera.openreadera.data.scanner.DocumentScanProcessor
import org.readera.openreadera.data.pdf.PdfDocumentEditor
import org.readera.openreadera.data.scanner.StorageScanner
import org.readera.openreadera.data.scanner.DocumentCategoryClassifier
import org.readera.openreadera.OpenReadEraApplication
import org.readera.openreadera.data.preferences.ReaderPreferences
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    viewModel: LibraryViewModel,
    onOpenBookDetails: (Long) -> Unit,
    onOpenReader: (Long) -> Unit = {},
    onOpenMatch: (Long, Int) -> Unit = { id, _ -> onOpenReader(id) },
    onOpenFile: (Uri) -> Unit = {},
    onOpenAssistant: () -> Unit = {},
    onOpenSettings: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val expandedNavigation = LocalConfiguration.current.screenWidthDp >= 840
    var showMoreHub by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val destination = if (showMoreHub) LibraryDestination.MORE else libraryDestination(state.currentSection)
    val inMoreSubpage = destination == LibraryDestination.MORE && !showMoreHub
    val hasDrilldown = state.selectedCollection != null ||
        state.selectedAuthor != null ||
        state.selectedSeries != null ||
        state.selectedFormat != null ||
        state.selectedFolder != null
    val leaveMoreHub = {
        showMoreHub = false
        if (libraryDestination(state.currentSection) == LibraryDestination.MORE) {
            viewModel.setSection(LibrarySection.READING_NOW)
        }
    }
    androidx.activity.compose.BackHandler(enabled = showMoreHub && drawerState.isClosed) { leaveMoreHub() }
    androidx.activity.compose.BackHandler(enabled = inMoreSubpage && drawerState.isClosed) { showMoreHub = true }
    androidx.activity.compose.BackHandler(enabled = !showMoreHub && !inMoreSubpage && hasDrilldown && drawerState.isClosed) { viewModel.clearDrilldown() }
    var showContentSearch by remember { mutableStateOf(false) }
    val selectDestination: (LibraryDestination) -> Unit = { target ->
        if (target == LibraryDestination.MORE) {
            showMoreHub = true
        } else {
            showMoreHub = false
            viewModel.setSection(target.sections.first())
        }
    }

    val preferences = remember(context) {
        (context.applicationContext as? OpenReadEraApplication)?.preferences ?: ReaderPreferences(context)
    }
    val isCompactMode by preferences.libraryCompactMode.collectAsStateWithLifecycle()
    // Dialog states
    var showSortDialog by remember { mutableStateOf(false) }
    var showFilterDialog by remember { mutableStateOf(false) }
    var showFeedbackDialog by remember { mutableStateOf(false) }
    var showClearListDialog by remember { mutableStateOf(false) }
    var showEmptyTrashDialog by remember { mutableStateOf(false) }
    var showCreateCollectionDialog by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    var bookToMoveToTrash by remember { mutableStateOf<Book?>(null) }

    // Handlers for reading now and trash
    val handleRemoveFromReadingNow: (Book) -> Unit = { book ->
        viewModel.removeFromReadingNow(book.id)
        scope.launch {
            val result = snackbarHostState.showSnackbar(
                message = "Se quitó \"${book.title}\" de Leyendo ahora (el progreso se conserva)",
                actionLabel = "Deshacer",
                duration = SnackbarDuration.Short
            )
            if (result == SnackbarResult.ActionPerformed) {
                viewModel.markAsReading(book.id)
            }
        }
    }

    val handleMoveToTrash: (Long) -> Unit = { bookId ->
        val b = state.allActiveBooks.find { it.id == bookId } ?: state.books.find { it.id == bookId }
        if (b != null) {
            bookToMoveToTrash = b
        } else {
            viewModel.moveToTrash(bookId)
        }
    }

    // Book action dialogs
    var bookForCollections by remember { mutableStateOf<Book?>(null) }
    var bookForEditMetadata by remember { mutableStateOf<Book?>(null) }
    var quoteToEdit by remember { mutableStateOf<Quote?>(null) }

    // SAF file picker for "Abrir un solo archivo"
    val openSingleFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onOpenFile(uri)
        }
    }

    val scanProcessor = remember(context) { DocumentScanProcessor(context) }
    val pdfEditor = remember(context) { PdfDocumentEditor(context) }
    var isProcessingIntake by remember { mutableStateOf(false) }
    var intakeStatusMessage by remember { mutableStateOf<String?>(null) }
    var intakeProgress by remember { mutableStateOf<Pair<Int, Int>?>(null) }

    val documentScannerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { activityResult ->
        if (activityResult.resultCode == Activity.RESULT_CANCELED) {
            return@rememberLauncherForActivityResult
        }
        if (activityResult.resultCode != Activity.RESULT_OK) {
            scope.launch {
                snackbarHostState.showSnackbar("No se pudo completar el escaneo del documento")
            }
            return@rememberLauncherForActivityResult
        }
        val scanResult = runCatching {
            GmsDocumentScanningResult.fromActivityResultIntent(activityResult.data)
        }.getOrNull()
        val scannedPdfUri = scanResult?.pdf?.uri
        if (scannedPdfUri == null) {
            scope.launch {
                snackbarHostState.showSnackbar("El escáner no devolvió ningún archivo PDF")
            }
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            isProcessingIntake = true
            intakeStatusMessage = "Importando documento escaneado..."
            intakeProgress = null
            var importedFile: File? = null
            var ocrDestination: File? = null
            try {
                val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val rawFile = scanProcessor.importScannedPdf(scannedPdfUri, "Escaneo_$timestamp")
                importedFile = rawFile
                val scansDir = rawFile.parentFile ?: File(context.filesDir, "scans")
                val targetOcrFile = uniqueScanOutputFile(scansDir, "${rawFile.nameWithoutExtension}_ocr.pdf")
                ocrDestination = targetOcrFile

                intakeStatusMessage = "Reconociendo texto (OCR)..."
                var ocrFailed = false
                val finalPdfFile = try {
                    val searchable = scanProcessor.makeSearchableCopy(
                        source = rawFile,
                        destination = targetOcrFile,
                        onProgress = { current, total ->
                            scope.launch {
                                if (isProcessingIntake) {
                                    intakeProgress = current to total
                                    intakeStatusMessage = "Reconociendo texto (OCR $current/$total)..."
                                }
                            }
                        }
                    )
                    if (searchable.isFile && searchable.length() > 0L && searchable.absolutePath != rawFile.absolutePath) {
                        rawFile.delete()
                    }
                    searchable
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    ocrFailed = true
                    if (targetOcrFile.exists()) {
                        targetOcrFile.delete()
                    }
                    rawFile
                }

                intakeProgress = null
                intakeStatusMessage = "Registrando documento en la biblioteca..."
                val registeredBook = StorageScanner.scanSingleFile(context, finalPdfFile)
                if (registeredBook != null) {
                    if (ocrFailed) {
                        scope.launch {
                            snackbarHostState.showSnackbar(
                                message = "Escaneo guardado sin texto buscable (no se pudo completar el OCR)",
                                duration = SnackbarDuration.Long
                            )
                        }
                    }
                    onOpenReader(registeredBook.id)
                } else {
                    snackbarHostState.showSnackbar("No se pudo registrar el documento escaneado en la biblioteca")
                }
            } catch (e: CancellationException) {
                ocrDestination?.takeIf { it.exists() }?.delete()
                throw e
            } catch (_: Exception) {
                ocrDestination?.takeIf { it.exists() }?.delete()
                importedFile?.takeIf { it.exists() }?.delete()
                snackbarHostState.showSnackbar("Error al importar el documento escaneado")
            } finally {
                isProcessingIntake = false
                intakeStatusMessage = null
                intakeProgress = null
            }
        }
    }

    val imagesToPdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isEmpty()) {
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            isProcessingIntake = true
            intakeProgress = null
            intakeStatusMessage = "Creando PDF desde ${uris.size} ${if (uris.size == 1) "imagen" else "imágenes"}..."
            var generatedPdf: File? = null
            try {
                val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val pdfFile = scanProcessor.imageUrisToPdf(uris, "Imagenes_$timestamp")
                generatedPdf = pdfFile
                intakeStatusMessage = "Registrando PDF en la biblioteca..."
                val registeredBook = StorageScanner.scanSingleFile(context, pdfFile)
                if (registeredBook != null) {
                    onOpenReader(registeredBook.id)
                } else {
                    snackbarHostState.showSnackbar("No se pudo registrar el PDF creado en la biblioteca")
                }
            } catch (e: CancellationException) {
                generatedPdf?.takeIf { it.exists() }?.delete()
                throw e
            } catch (_: Exception) {
                generatedPdf?.takeIf { it.exists() }?.delete()
                snackbarHostState.showSnackbar("No se pudo crear el PDF desde las imágenes seleccionadas")
            } finally {
                isProcessingIntake = false
                intakeStatusMessage = null
                intakeProgress = null
            }
        }
    }

    val mergePdfsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isEmpty()) {
            return@rememberLauncherForActivityResult
        }
        if (uris.size < 2) {
            scope.launch { snackbarHostState.showSnackbar("Selecciona al menos dos archivos PDF para combinarlos") }
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            isProcessingIntake = true
            intakeProgress = null
            intakeStatusMessage = "Importando ${uris.size} archivos PDF..."
            val importedFiles = ArrayList<File>(uris.size)
            var mergedPdf: File? = null
            var keepOutput = false
            try {
                val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                uris.forEachIndexed { index, uri ->
                    intakeStatusMessage = "Importando PDF ${index + 1} de ${uris.size}..."
                    importedFiles += scanProcessor.importScannedPdf(uri, "Combinacion_${timestamp}_${index + 1}")
                }
                val output = uniqueScanOutputFile(
                    File(context.filesDir, "pdf-tools"),
                    "Combinado_$timestamp.pdf"
                )
                mergedPdf = output
                intakeStatusMessage = "Combinando páginas..."
                pdfEditor.merge(importedFiles, output)
                intakeStatusMessage = "Registrando PDF combinado..."
                val registeredBook = StorageScanner.scanSingleFile(context, output)
                if (registeredBook != null) {
                    keepOutput = true
                    onOpenReader(registeredBook.id)
                } else {
                    snackbarHostState.showSnackbar("No se pudo registrar el PDF combinado en la biblioteca")
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                snackbarHostState.showSnackbar("No se pudieron combinar los archivos PDF seleccionados")
            } finally {
                importedFiles.forEach { it.delete() }
                if (!keepOutput) mergedPdf?.delete()
                isProcessingIntake = false
                intakeStatusMessage = null
                intakeProgress = null
            }
        }
    }
    val startMergePdfs: () -> Unit = {
        if (!isProcessingIntake) {
            runCatching { mergePdfsLauncher.launch(arrayOf("application/pdf")) }
                .onFailure {
                    scope.launch { snackbarHostState.showSnackbar("No se pudo abrir el selector de PDF") }
                }
        }
    }



    val startDocumentScan: () -> Unit = {
        if (!isProcessingIntake) {
            val activity = context.findActivity()
            if (activity == null) {
                scope.launch {
                    snackbarHostState.showSnackbar("No se pudo acceder a la actividad para iniciar el escáner")
                }
            } else {
                runCatching {
                    val options = GmsDocumentScannerOptions.Builder()
                        .setGalleryImportAllowed(true)
                        .setPageLimit(50)
                        .setResultFormats(RESULT_FORMAT_PDF)
                        .build()
                    GmsDocumentScanning.getClient(options)
                        .getStartScanIntent(activity)
                        .addOnSuccessListener { intentSender ->
                            runCatching {
                                documentScannerLauncher.launch(
                                    IntentSenderRequest.Builder(intentSender).build()
                                )
                            }.onFailure {
                                scope.launch {
                                    snackbarHostState.showSnackbar("No se pudo abrir el escáner de documentos")
                                }
                            }
                        }
                        .addOnFailureListener {
                            scope.launch {
                                snackbarHostState.showSnackbar("El escáner de documentos no está disponible en este dispositivo")
                            }
                        }
                }.onFailure {
                    scope.launch {
                        snackbarHostState.showSnackbar("No se pudo iniciar Google Play Services para escanear")
                    }
                }
            }
        }
    }

    val startImagesToPdf: () -> Unit = {
        if (!isProcessingIntake) {
            runCatching {
                imagesToPdfLauncher.launch(arrayOf("image/*"))
            }.onFailure {
                scope.launch {
                    snackbarHostState.showSnackbar("No se pudo abrir el selector de imágenes")
                }
            }
        }
    }

    // Classic Navigation Drawer
    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = !expandedNavigation,
        drawerContent = {
            ModalDrawerSheet(
                modifier = Modifier.width(320.dp),
                drawerContainerColor = MaterialTheme.colorScheme.surfaceContainer
            ) {
                Spacer(modifier = Modifier.height(16.dp))
                // Drawer Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        modifier = Modifier.size(40.dp),
                        shape = MaterialTheme.shapes.medium,
                        color = Color.White
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.axiom_launcher_mark),
                            contentDescription = null,
                            tint = Color.Unspecified,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(2.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(16.dp))
                    Text(
                        text = "Axiom",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                LazyColumn(modifier = Modifier.weight(1f)) {
                    LibraryDestination.entries.forEach { group ->
                        item {
                            Text(group.label, modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        }
                        items(group.sections) { section ->
                            DrawerNavEntry(section.title, librarySectionIcon(section), state.currentSection == section) {
                                showMoreHub = false
                                viewModel.setSection(section)
                                scope.launch { drawerState.close() }
                            }
                        }
                    }
                    item {
                        DrawerNavEntry("Ajustes", Icons.Default.Settings, false) {
                            scope.launch { drawerState.close() }
                            onOpenSettings()
                        }
                    }
                    item {
                        DrawerNavEntry("Comentarios sobre Axiom", Icons.Default.Feedback, false) {
                            scope.launch { drawerState.close() }
                            showFeedbackDialog = true
                        }
                    }
                }
            }
        }
    ) {
        Row(Modifier.fillMaxSize()) {
        if (expandedNavigation) {
            NavigationRail(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                Spacer(Modifier.height(16.dp))
                LibraryDestination.entries.forEach { target ->
                    NavigationRailItem(selected = destination == target,
                        onClick = { selectDestination(target) },
                        icon = { Icon(target.icon, target.label) }, label = { Text(target.label) })
                }
            }
        }
        Scaffold(
            modifier = Modifier.weight(1f),
            bottomBar = {
                if (!expandedNavigation) NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                    LibraryDestination.entries.forEach { target ->
                        NavigationBarItem(selected = destination == target,
                            onClick = { selectDestination(target) },
                            icon = { Icon(target.icon, target.label) }, label = { Text(target.label) })
                    }
                }
            },
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    TopAppBar(
                        title = {
                            if (showMoreHub) {
                                Text("Más")
                            } else if (state.selectedCollection != null) {
                                Column {
                                    Text("Colecciones", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(state.selectedCollection?.name ?: "", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                }
                            } else if (state.selectedAuthor != null) {
                                Column {
                                    Text("Autores", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(state.selectedAuthor?.displayName ?: "", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                }
                            } else if (state.selectedSeries != null) {
                                Column {
                                    Text("Series", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(state.selectedSeries?.name ?: "", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                }
                            } else if (state.selectedFormat != null) {
                                Column {
                                    Text("Formatos", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(state.selectedFormat?.format ?: "", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                }
                            } else if (state.selectedFolder != null) {
                                Column {
                                    Text("Carpetas", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(state.selectedFolder?.folderName ?: "", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                }
                            } else if (inMoreSubpage) {
                                Text(state.currentSection.title,
                                    style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            } else {
                                Text(if (destination == LibraryDestination.NOTES) "Citas y notas" else destination.label,
                                    style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        },
                        navigationIcon = {
                            if (inMoreSubpage) {
                                IconButton(onClick = { showMoreHub = true }) {
                                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver a Más")
                                }
                            } else if (showMoreHub) {
                                IconButton(onClick = leaveMoreHub) {
                                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Atrás")
                                }
                            } else if (hasDrilldown) {
                                IconButton(onClick = { viewModel.clearDrilldown() }) {
                                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Atrás")
                                }
                            } else if (!expandedNavigation) {
                                IconButton(onClick = { scope.launch { drawerState.open() } }) {
                                    Icon(Icons.Default.Menu, contentDescription = "Menú lateral")
                                }
                            }
                        },
                        actions = actions@{
                            if (showMoreHub) return@actions
                            if (destination == LibraryDestination.HOME || destination == LibraryDestination.LIBRARY) {
                                IconButton(onClick = onOpenAssistant) {
                                    Icon(Icons.Outlined.AutoAwesome, "Asistente de biblioteca")
                                }
                            }
                            val isBookListSection = state.selectedCollection != null ||
                                state.selectedAuthor != null ||
                                state.selectedSeries != null ||
                                state.selectedFormat != null ||
                                state.selectedFolder != null ||
                                state.currentSection in setOf(
                                    LibrarySection.READING_NOW,
                                    LibrarySection.ALL_DOCUMENTS,
                                    LibrarySection.FAVORITES,
                                    LibrarySection.TO_READ,
                                    LibrarySection.HAVE_READ,
                                    LibrarySection.DOWNLOADS
                                )

                            // Papelera vacía action on top
                            if (state.currentSection == LibrarySection.TRASH && state.trashBooks.isNotEmpty()) {
                                TextButton(onClick = { showEmptyTrashDialog = true }) {
                                    Text("Vaciar papelera", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
                                }
                            }

                            // View mode toggle: Grid vs Compact list
                            if (isBookListSection && expandedNavigation) {
                                IconButton(
                                    onClick = { preferences.updateLibraryCompactMode(!isCompactMode) }
                                ) {
                                    Icon(
                                        imageVector = if (isCompactMode) Icons.Default.GridView else Icons.AutoMirrored.Filled.ViewList,
                                        contentDescription = if (isCompactMode) "Cambiar a cuadrícula" else "Cambiar a lista compacta",
                                        tint = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }

                            // Search button
                            if (destination == LibraryDestination.HOME || destination == LibraryDestination.LIBRARY) {
                                val searchPlaceholder = when {
                                    state.selectedAuthor != null -> "Buscar libros del autor"
                                    state.selectedSeries != null -> "Buscar libros de la serie"
                                    state.selectedCollection != null -> "Buscar libros de la colección"
                                    state.selectedFormat != null -> "Buscar libros del formato"
                                    state.selectedFolder != null -> "Buscar libros de la carpeta"
                                    state.currentSection == LibrarySection.AUTHORS -> "Buscar autores"
                                    state.currentSection == LibrarySection.SERIES -> "Buscar series"
                                    state.currentSection == LibrarySection.COLLECTIONS -> "Buscar colecciones"
                                    state.currentSection == LibrarySection.FORMATS -> "Buscar formatos"
                                    state.currentSection == LibrarySection.FOLDERS -> "Buscar carpetas"
                                    state.currentSection == LibrarySection.QUOTES -> "Buscar citas y notas"
                                    state.currentSection == LibrarySection.FAVORITES -> "Buscar en favoritos"
                                    state.currentSection == LibrarySection.TO_READ -> "Buscar en para leer"
                                    state.currentSection == LibrarySection.HAVE_READ -> "Buscar en leídos"
                                    state.currentSection == LibrarySection.READING_NOW -> "Buscar en leyendo ahora"
                                    state.currentSection == LibrarySection.TRASH -> "Buscar en papelera"
                                    else -> "Buscar libros y documentos"
                                }
                                if (expandedNavigation) IconButton(onClick = { showContentSearch = true }) {
                                    Icon(Icons.Default.FindInPage, contentDescription = "Buscar en el contenido de todos los documentos")
                                }
                                IconButton(onClick = { viewModel.setSearchOpen(!state.isSearchOpen) }) {
                                    Icon(Icons.Default.Search, contentDescription = searchPlaceholder)
                                }
                            }

                            // Section 3-dots overflow menu
                            var showMenu by remember { mutableStateOf(false) }
                            IconButton(onClick = { showMenu = true }) {
                                Icon(Icons.Default.MoreVert, contentDescription = "Más opciones")
                            }

                            DropdownMenu(
                                expanded = showMenu,
                                onDismissRequest = { showMenu = false }
                            ) {
                                if (!expandedNavigation && (destination == LibraryDestination.HOME || destination == LibraryDestination.LIBRARY)) {
                                    DropdownMenuItem(
                                        text = { Text("Buscar en el contenido") },
                                        leadingIcon = { Icon(Icons.Default.FindInPage, null) },
                                        onClick = { showMenu = false; showContentSearch = true }
                                    )
                                }
                                if (isBookListSection && !expandedNavigation) {
                                    DropdownMenuItem(
                                        text = { Text(if (isCompactMode) "Vista en cuadrícula" else "Vista compacta") },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = if (isCompactMode) Icons.Default.GridView else Icons.AutoMirrored.Filled.ViewList,
                                                contentDescription = null
                                            )
                                        },
                                        onClick = {
                                            showMenu = false
                                            preferences.updateLibraryCompactMode(!isCompactMode)
                                        }
                                    )
                                }
                                when (state.currentSection) {
                                    LibrarySection.READING_NOW, LibrarySection.FAVORITES, LibrarySection.TO_READ, LibrarySection.HAVE_READ -> {
                                        DropdownMenuItem(
                                            text = { Text("Abrir un solo archivo") },
                                            onClick = {
                                                showMenu = false
                                                openSingleFileLauncher.launch(arrayOf("*/*"))
                                            }
                                        )
                                        DocumentIntakeMenuItems(
                                            enabled = !isProcessingIntake,
                                            onScanDocument = {
                                                showMenu = false
                                                startDocumentScan()
                                            },
                                            onImagesToPdf = {
                                                showMenu = false
                                                startImagesToPdf()
                                            },
                                            onMergePdfs = {
                                                showMenu = false
                                                startMergePdfs()
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Limpiar la lista") },
                                            onClick = {
                                                showMenu = false
                                                showClearListDialog = true
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Ordenar por") },
                                            onClick = {
                                                showMenu = false
                                                showSortDialog = true
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Filtrar") },
                                            onClick = {
                                                showMenu = false
                                                showFilterDialog = true
                                            }
                                        )
                                    }
                                    LibrarySection.ALL_DOCUMENTS -> {
                                        DropdownMenuItem(
                                            text = { Text("Abrir un solo archivo") },
                                            onClick = {
                                                showMenu = false
                                                openSingleFileLauncher.launch(arrayOf("*/*"))
                                            }
                                        )
                                        DocumentIntakeMenuItems(
                                            enabled = !isProcessingIntake,
                                            onScanDocument = {
                                                showMenu = false
                                                startDocumentScan()
                                            },
                                            onImagesToPdf = {
                                                showMenu = false
                                                startImagesToPdf()
                                            },
                                            onMergePdfs = {
                                                showMenu = false
                                                startMergePdfs()
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Ordenar por") },
                                            onClick = {
                                                showMenu = false
                                                showSortDialog = true
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Filtrar") },
                                            onClick = {
                                                showMenu = false
                                                showFilterDialog = true
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Recuperar todas las portadas") },
                                            onClick = {
                                                showMenu = false
                                                viewModel.triggerScan()
                                            }
                                        )
                                    }
                                    LibrarySection.AUTHORS, LibrarySection.SERIES -> {
                                        DropdownMenuItem(
                                            text = { Text("Comenzar búsqueda") },
                                            onClick = {
                                                showMenu = false
                                                viewModel.setSearchOpen(true)
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Abrir un solo archivo") },
                                            onClick = {
                                                showMenu = false
                                                openSingleFileLauncher.launch(arrayOf("*/*"))
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Ordenar por") },
                                            onClick = {
                                                showMenu = false
                                                showSortDialog = true
                                            }
                                        )
                                    }
                                    LibrarySection.COLLECTIONS -> {
                                        DropdownMenuItem(
                                            text = { Text("Abrir un solo archivo") },
                                            onClick = {
                                                showMenu = false
                                                openSingleFileLauncher.launch(arrayOf("*/*"))
                                            }
                                        )
                                    }
                                    LibrarySection.FORMATS -> {
                                        DropdownMenuItem(
                                            text = { Text("Comenzar búsqueda") },
                                            onClick = {
                                                showMenu = false
                                                viewModel.setSearchOpen(true)
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Abrir un solo archivo") },
                                            onClick = {
                                                showMenu = false
                                                openSingleFileLauncher.launch(arrayOf("*/*"))
                                            }
                                        )
                                    }
                                    LibrarySection.FOLDERS -> {
                                        DropdownMenuItem(
                                            text = { Text("Abrir un solo archivo") },
                                            onClick = {
                                                showMenu = false
                                                openSingleFileLauncher.launch(arrayOf("*/*"))
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Ordenar por") },
                                            onClick = {
                                                showMenu = false
                                                showSortDialog = true
                                            }
                                        )
                                    }
                                    LibrarySection.DOWNLOADS -> {
                                        DropdownMenuItem(
                                            text = { Text("Abrir un solo archivo") },
                                            onClick = {
                                                showMenu = false
                                                openSingleFileLauncher.launch(arrayOf("*/*"))
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Ordenar por") },
                                            onClick = {
                                                showMenu = false
                                                showSortDialog = true
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Filtrar") },
                                            onClick = {
                                                showMenu = false
                                                showFilterDialog = true
                                            }
                                        )
                                    }
                                    LibrarySection.TRASH -> {
                                        DropdownMenuItem(
                                            text = { Text("Abrir un solo archivo") },
                                            onClick = {
                                                showMenu = false
                                                openSingleFileLauncher.launch(arrayOf("*/*"))
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Ordenar por") },
                                            onClick = {
                                                showMenu = false
                                                showSortDialog = true
                                            }
                                        )
                                    }
                                    else -> {
                                        DropdownMenuItem(
                                            text = { Text("Abrir un solo archivo") },
                                            onClick = {
                                                showMenu = false
                                                openSingleFileLauncher.launch(arrayOf("*/*"))
                                            }
                                        )
                                        DocumentIntakeMenuItems(
                                            enabled = !isProcessingIntake,
                                            onScanDocument = {
                                                showMenu = false
                                                startDocumentScan()
                                            },
                                            onImagesToPdf = {
                                                showMenu = false
                                                startImagesToPdf()
                                            },
                                            onMergePdfs = {
                                                showMenu = false
                                                startMergePdfs()
                                            }
                                        )
                                    }
                                }
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
                    )
                    if (!showMoreHub && !state.isSearchOpen && destination.sections.size > 1 &&
                        state.selectedAuthor == null && state.selectedSeries == null && state.selectedFolder == null &&
                        state.selectedCollection == null && state.selectedFormat == null) {
                        AxiomTabs(
                            labels = destination.sections.map { if (it == LibrarySection.ALL_DOCUMENTS) "Todos" else it.title },
                            selected = destination.sections.indexOf(state.currentSection),
                            onSelect = { viewModel.setSection(destination.sections[it]) },
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                        )
                    }
                    // Contextual Search View with History
                    AnimatedVisibility(visible = !showMoreHub && (destination == LibraryDestination.HOME || destination == LibraryDestination.LIBRARY) && state.isSearchOpen && state.currentSection != LibrarySection.ZLIBRARY) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                val searchPlaceholder = when {
                                    state.selectedAuthor != null -> "Buscar libros del autor"
                                    state.selectedSeries != null -> "Buscar libros de la serie"
                                    state.selectedCollection != null -> "Buscar libros de la colección"
                                    state.selectedFormat != null -> "Buscar libros del formato"
                                    state.selectedFolder != null -> "Buscar libros de la carpeta"
                                    state.currentSection == LibrarySection.AUTHORS -> "Buscar autores"
                                    state.currentSection == LibrarySection.SERIES -> "Buscar series"
                                    state.currentSection == LibrarySection.COLLECTIONS -> "Buscar colecciones"
                                    state.currentSection == LibrarySection.FORMATS -> "Buscar formatos"
                                    state.currentSection == LibrarySection.FOLDERS -> "Buscar carpetas"
                                    state.currentSection == LibrarySection.QUOTES -> "Buscar citas y notas"
                                    state.currentSection == LibrarySection.FAVORITES -> "Buscar en favoritos"
                                    state.currentSection == LibrarySection.TO_READ -> "Buscar en para leer"
                                    state.currentSection == LibrarySection.HAVE_READ -> "Buscar en leídos"
                                    state.currentSection == LibrarySection.READING_NOW -> "Buscar en leyendo ahora"
                                    state.currentSection == LibrarySection.TRASH -> "Buscar en papelera"
                                    else -> "Buscar libros y documentos"
                                }
                                OutlinedTextField(
                                    value = state.searchQuery,
                                    onValueChange = { viewModel.setSearchQuery(it) },
                                    placeholder = { Text(searchPlaceholder) },
                                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = searchPlaceholder) },
                                    trailingIcon = {
                                        if (state.searchQuery.isNotEmpty()) {
                                            IconButton(onClick = { viewModel.setSearchQuery("") }) {
                                                Icon(Icons.Default.Close, contentDescription = "Limpiar búsqueda")
                                            }
                                        }
                                    },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = MaterialTheme.shapes.medium
                                )

                                // Search History
                                if (state.searchQuery.isEmpty() && state.searchHistory.isNotEmpty()) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        text = "Búsquedas recientes",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    LazyColumn(modifier = Modifier.heightIn(max = 140.dp)) {
                                        items(state.searchHistory) { queryItem ->
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clickable { viewModel.submitSearch(queryItem.query) }
                                                    .padding(vertical = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(Icons.Default.History, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.outline)
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Text(queryItem.query, style = MaterialTheme.typography.bodyMedium)
                                            }
                                        }
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End
                                    ) {
                                        TextButton(onClick = { viewModel.clearSearchHistory() }) {
                                            Text("Limpiar historial", fontSize = 12.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    AnimatedVisibility(visible = isProcessingIntake) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.2.dp,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                    Text(
                                        text = intakeStatusMessage ?: "Procesando documento...",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.weight(1f)
                                    )
                                    intakeProgress?.let { (current, total) ->
                                        if (total > 0) {
                                            Text(
                                                text = "$current/$total",
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                }
                                val progressPair = intakeProgress
                                if (progressPair != null && progressPair.second > 0) {
                                    LinearProgressIndicator(
                                        progress = {
                                            (progressPair.first.toFloat() / progressPair.second.toFloat())
                                                .coerceIn(0f, 1f)
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                } else {
                                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                }
                            }
                        }
                    }
                    AnimatedVisibility(
                        visible = state.isScanning,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut()
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = if (state.scanCount > 0) {
                                        "Buscando libros en el dispositivo... (${state.scanCount} encontrados)"
                                    } else {
                                        "Buscando libros y documentos en el almacenamiento..."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }
        ) { padding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                when {
                    showMoreHub -> MoreHubScreen(
                        onOpenSection = { section ->
                            showMoreHub = false
                            viewModel.setSection(section)
                        },
                        onOpenSettings = onOpenSettings
                    )
                    // Drilldown: Selected Collection
                    state.selectedCollection != null -> {
                        BookGridView(
                            books = state.books,
                            showBackTile = true,
                            onBackTileClick = { viewModel.clearDrilldown() },
                            onOpenBookDetails = onOpenBookDetails,
                            onOpenReader = onOpenReader,
                            onToggleFavorite = { viewModel.toggleFavorite(it) },
                            onToggleToRead = { viewModel.toggleToRead(it) },
                            onToggleHaveRead = { viewModel.toggleHaveRead(it) },
                            onOpenCollections = { bookForCollections = it },
                            onMoveToTrash = handleMoveToTrash,
                            onEdit = { bookForEditMetadata = it },
                            onRemoveFromReadingNow = handleRemoveFromReadingNow,
                            isCompact = isCompactMode
                        )
                    }
                    // Drilldown: Selected Author
                    state.selectedAuthor != null -> {
                        BookGridView(
                            books = state.books,
                            showBackTile = false,
                            onBackTileClick = {},
                            onOpenBookDetails = onOpenBookDetails,
                            onOpenReader = onOpenReader,
                            onToggleFavorite = { viewModel.toggleFavorite(it) },
                            onToggleToRead = { viewModel.toggleToRead(it) },
                            onToggleHaveRead = { viewModel.toggleHaveRead(it) },
                            onOpenCollections = { bookForCollections = it },
                            onMoveToTrash = handleMoveToTrash,
                            onEdit = { bookForEditMetadata = it },
                            onRemoveFromReadingNow = handleRemoveFromReadingNow,
                            isCompact = isCompactMode
                        )
                    }
                    // Drilldown: Selected Series
                    state.selectedSeries != null -> {
                        BookGridView(
                            books = state.books,
                            showBackTile = false,
                            onBackTileClick = {},
                            onOpenBookDetails = onOpenBookDetails,
                            onOpenReader = onOpenReader,
                            onToggleFavorite = { viewModel.toggleFavorite(it) },
                            onToggleToRead = { viewModel.toggleToRead(it) },
                            onToggleHaveRead = { viewModel.toggleHaveRead(it) },
                            onOpenCollections = { bookForCollections = it },
                            onMoveToTrash = handleMoveToTrash,
                            onEdit = { bookForEditMetadata = it },
                            onRemoveFromReadingNow = handleRemoveFromReadingNow,
                            isCompact = isCompactMode
                        )
                    }
                    // Drilldown: Selected Format
                    state.selectedFormat != null -> {
                        val selectedFormat = checkNotNull(state.selectedFormat)
                        val isIndexedOnly = DocumentFormatCapabilities.isIndexedOnly(selectedFormat.format)
                        Column(modifier = Modifier.fillMaxSize()) {
                            if (isIndexedOnly) {
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Info,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Text(
                                            text = "Aviso de formato: Los archivos en ${selectedFormat.format} están indexados para organización en la biblioteca, pero Axiom no incluye motor de lectura en esta versión.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                            BookGridView(
                                books = state.books,
                                showBackTile = false,
                                onBackTileClick = {},
                                onOpenBookDetails = onOpenBookDetails,
                                onOpenReader = onOpenReader,
                                onToggleFavorite = { viewModel.toggleFavorite(it) },
                                onToggleToRead = { viewModel.toggleToRead(it) },
                                onToggleHaveRead = { viewModel.toggleHaveRead(it) },
                                onOpenCollections = { bookForCollections = it },
                                onMoveToTrash = handleMoveToTrash,
                                onEdit = { bookForEditMetadata = it },
                                onRemoveFromReadingNow = handleRemoveFromReadingNow,
                                isCompact = isCompactMode
                            )
                        }
                    }
                    // Drilldown: Selected Folder
                    state.selectedFolder != null -> {
                        BookGridView(
                            books = state.books,
                            showBackTile = false,
                            onBackTileClick = {},
                            onOpenBookDetails = onOpenBookDetails,
                            onOpenReader = onOpenReader,
                            onToggleFavorite = { viewModel.toggleFavorite(it) },
                            onToggleToRead = { viewModel.toggleToRead(it) },
                            onToggleHaveRead = { viewModel.toggleHaveRead(it) },
                            onOpenCollections = { bookForCollections = it },
                            onMoveToTrash = handleMoveToTrash,
                            onEdit = { bookForEditMetadata = it },
                            onRemoveFromReadingNow = handleRemoveFromReadingNow,
                            isCompact = isCompactMode
                        )
                    }
                    // Authors Section: 3-column compact cells
                    state.currentSection == LibrarySection.AUTHORS -> {
                        AuthorsView(
                            authors = state.authors,
                            onSelectAuthor = { viewModel.selectAuthor(it) }
                        )
                    }
                    // Series Section: 3-column compact cells
                    state.currentSection == LibrarySection.SERIES -> {
                        if (state.series.isEmpty()) {
                            EmptyStateView(
                                icon = Icons.Outlined.AutoStories,
                                title = "Sin series detectadas",
                                message = "Las series de libros encontradas en el almacenamiento del dispositivo se agruparán automáticamente aquí."
                            )
                        } else {
                            SeriesView(
                                series = state.series,
                                onSelectSeries = { viewModel.selectSeries(it) }
                            )
                        }
                    }
                    // Collections Section: 3-column compact cells
                    state.currentSection == LibrarySection.COLLECTIONS -> {
                        CollectionsView(
                            collections = state.collections,
                            onSelectCollection = { viewModel.selectCollection(it) },
                            onCreateNewCollection = { showCreateCollectionDialog = true }
                        )
                    }
                    // Formats Section: 3-column matrix of formats
                    state.currentSection == LibrarySection.FORMATS -> {
                        FormatsView(
                            formats = state.formats,
                            totalFiles = state.allActiveBooks.size,
                            onSelectFormat = { viewModel.selectFormat(it) }
                        )
                    }
                    // Folders Section: Storage explorer
                    state.currentSection == LibrarySection.FOLDERS -> {
                        FoldersView(
                            folders = state.folders,
                            onSelectFolder = { viewModel.selectFolder(it) }
                        )
                    }
                    // Quotes & Notes Section: All annotations across the library
                    state.currentSection == LibrarySection.QUOTES -> {
                        val allQuotesList by viewModel.allQuotes.collectAsStateWithLifecycle(initialValue = emptyList())
                        QuotesLibraryView(
                            quotes = allQuotesList,
                            books = state.allActiveBooks.ifEmpty { state.books },
                            searchQuery = state.searchQuery,
                            onOpenQuote = { quote ->
                                viewModel.openQuoteInReader(quote, onOpenReader)
                            },
                            onDeleteQuote = { quote ->
                                viewModel.deleteQuote(quote)
                            },
                            onEditQuote = { quote ->
                                quoteToEdit = quote
                            }
                        )
                    }
                    // Downloads Section: Downloaded books or permission/Z-Lib gateway
                    state.currentSection == LibrarySection.DOWNLOADS -> {
                        if (state.books.isEmpty()) {
                            DownloadsPermissionView(
                                onOpenPermissionSettings = {
                                    val intent = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                                    try {
                                        context.startActivity(intent)
                                    } catch (_: Exception) {
                                        val fallback = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                            data = Uri.fromParts("package", context.packageName, null)
                                        }
                                        context.startActivity(fallback)
                                    }
                                },
                                onOpenZLibrary = {
                                    viewModel.setSection(LibrarySection.ZLIBRARY)
                                }
                            )
                        } else {
                            BookGridView(
                                books = state.books,
                                showBackTile = false,
                                onBackTileClick = {},
                                onOpenBookDetails = onOpenBookDetails,
                                onOpenReader = onOpenReader,
                                onToggleFavorite = { viewModel.toggleFavorite(it) },
                                onToggleToRead = { viewModel.toggleToRead(it) },
                                onToggleHaveRead = { viewModel.toggleHaveRead(it) },
                                onOpenCollections = { bookForCollections = it },
                                onMoveToTrash = { viewModel.moveToTrash(it) },
                                onEdit = { bookForEditMetadata = it },
                                isCompact = isCompactMode
                            )
                        }
                    }
                    // Z-Library Section: Download books directly
                    state.currentSection == LibrarySection.ZLIBRARY -> {
                        ZLibraryScreen(
                            onOpenBook = { filePath ->
                                scope.launch {
                                    val book = viewModel.getOrScanBookByPath(filePath)
                                    if (book != null) {
                                        onOpenReader(book.id)
                                    }
                                }
                            }
                        )
                    }
                    // OPDS Catalogs Section: Browse personal OPDS feeds
                    state.currentSection == LibrarySection.OPDS_CATALOGS -> {
                        OpdsCatalogScreen(
                            onOpenBook = { filePath ->
                                scope.launch {
                                    val book = viewModel.getOrScanBookByPath(filePath)
                                    if (book != null) {
                                        onOpenReader(book.id)
                                    }
                                }
                            }
                        )
                    }
                    // Academic Papers Section: Search and download papers from arXiv
                    state.currentSection == LibrarySection.ACADEMIC_PAPERS -> {
                        AcademicPapersScreen(
                            onOpenPaper = { filePath ->
                                scope.launch {
                                    val book = viewModel.getOrScanBookByPath(filePath)
                                    if (book != null) {
                                        onOpenReader(book.id)
                                    }
                                }
                            }
                        )
                    }
                    // Reading Journal Section: Letterboxd-style reading diary
                    state.currentSection == LibrarySection.JOURNAL -> {
                        ReadingJournalScreen(
                            books = state.allActiveBooks.ifEmpty { state.books },
                            onOpenBook = { book -> onOpenBookDetails(book.id) },
                            onUpdateReview = { book, rating, review, tags ->
                                viewModel.updateReview(book.id, rating, review, tags)
                            }
                        )
                    }
                    // Comics and Manga Section
                    state.currentSection == LibrarySection.COMICS_MANGA -> {
                        ComicsMangaScreen(
                            onOpenCbz = { filePath ->
                                scope.launch {
                                    android.util.Log.i("ComicsManga", "onOpenCbz requested for: $filePath")
                                    val book = viewModel.getOrScanBookByPath(filePath)
                                        ?: StorageScanner.scanSingleFile(context, File(filePath))
                                    if (book != null) {
                                        android.util.Log.i("ComicsManga", "Opening reader with book ID ${book.id}")
                                        onOpenReader(book.id)
                                    } else {
                                        android.util.Log.e("ComicsManga", "Failed to scan or find book for $filePath")
                                    }
                                }
                            }
                        )
                    }
                    // Reading Stats Section: Dedicated page accessible from drawer
                    state.currentSection == LibrarySection.READING_STATS -> {
                        ReadingStatsScreen()
                    }
                    // Drive Sync Section: Google Drive sync
                    state.currentSection == LibrarySection.DRIVE_SYNC -> {
                        DriveSyncScreen(
                            books = state.allActiveBooks.ifEmpty { state.books },
                            onOpenBook = { book -> onOpenBookDetails(book.id) }
                        )
                    }
                    // Trash Section: Logical trash
                    state.currentSection == LibrarySection.TRASH -> {
                        if (state.trashBooks.isEmpty()) {
                            EmptyStateView(
                                icon = Icons.Outlined.DeleteOutline,
                                title = "La Papelera está vacía",
                                message = "Los libros y documentos que envíes a la Papelera se conservarán aquí antes de su eliminación definitiva."
                            )
                        } else {
                            TrashGridView(
                                books = state.trashBooks,
                                onRestore = { viewModel.restoreFromTrash(it) }
                            )
                        }
                    }
                    // Standard book list sections: Leyendo ahora, Libros y documentos, Favoritos, Para leer, Leídos
                    else -> {
                        if (state.books.isEmpty()) {
                            if (state.searchQuery.isNotBlank()) {
                                EmptyStateView(
                                    icon = Icons.Outlined.SearchOff,
                                    title = "Sin resultados",
                                    message = "No se encontraron libros ni documentos que coincidan con \"${state.searchQuery}\".",
                                    actionLabel = "Limpiar búsqueda",
                                    onAction = { viewModel.setSearchQuery("") }
                                )
                            } else {
                                when (state.currentSection) {
                                    LibrarySection.FAVORITES -> EmptyStateView(
                                        icon = Icons.Outlined.Star,
                                        title = "Sin favoritos aún",
                                        message = "Los libros y documentos que marque con una estrella como Favoritos aparecerán aquí."
                                    )
                                    LibrarySection.TO_READ -> EmptyStateView(
                                        icon = Icons.Outlined.BookmarkBorder,
                                        title = "Lista de lectura vacía",
                                        message = "Los libros y documentos que agregue a 'Para leer' estarán guardados aquí."
                                    )
                                    LibrarySection.HAVE_READ -> EmptyStateView(
                                        icon = Icons.Outlined.CheckCircleOutline,
                                        title = "Sin libros leídos",
                                        message = "Los libros y documentos que marque como leídos aparecerán aquí con su registro."
                                    )
                                    LibrarySection.READING_NOW -> EmptyStateView(
                                        icon = Icons.AutoMirrored.Filled.MenuBook,
                                        title = "No estás leyendo ningún libro",
                                        message = "Los libros y documentos que comience a leer aparecerán aquí para retomar su lectura rápidamente.",
                                        actionLabel = "Ver todos los documentos",
                                        onAction = { viewModel.setSection(LibrarySection.ALL_DOCUMENTS) }
                                    )
                                    else -> EmptyStateView(
                                        icon = Icons.Outlined.FolderOpen,
                                        title = "No se encontraron libros",
                                        message = "No se encontraron documentos compatibles en el almacenamiento local. Puedes iniciar una búsqueda o importar archivos.",
                                        actionLabel = "Examinar archivos",
                                        onAction = { viewModel.triggerScan() }
                                    )
                                }
                            }
                        } else {
                            BookGridView(
                                books = state.books,
                                showBackTile = false,
                                onBackTileClick = {},
                                onOpenBookDetails = onOpenBookDetails,
                                onOpenReader = onOpenReader,
                                onToggleFavorite = { viewModel.toggleFavorite(it) },
                                onToggleToRead = { viewModel.toggleToRead(it) },
                                onToggleHaveRead = { viewModel.toggleHaveRead(it) },
                                onOpenCollections = { bookForCollections = it },
                                onMoveToTrash = handleMoveToTrash,
                                onEdit = { bookForEditMetadata = it },
                                onRemoveFromReadingNow = handleRemoveFromReadingNow,
                                isCompact = isCompactMode,
                                featuredBook = if (state.currentSection == LibrarySection.READING_NOW) {
                                    state.books.firstOrNull { DocumentFormatCapabilities.isReadable(it.format) }
                                } else null
                            )
                    }
                    }
                }
            }
        }
    }

    }

    if (showContentSearch) {
        LibraryContentSearchDialog(state.allActiveBooks, onOpenMatch) { showContentSearch = false }
    }
    // Dialogs
    if (showSortDialog) {
        SortDialog(
            currentSort = state.sortCriterion,
            onSelectSort = { viewModel.setSortCriterion(it) },
            onDismiss = { showSortDialog = false }
        )
    }

    if (showFilterDialog) {
        FilterDialog(
            initialCriteria = state.filterCriteria,
            totalResults = state.books.size,
            onApply = { viewModel.setFilterCriteria(it) },
            onDismiss = { showFilterDialog = false }
        )
    }

    if (showFeedbackDialog) {
        SendFeedbackDialog(onDismiss = { showFeedbackDialog = false })
    }

    if (showClearListDialog) {
        ConfirmationDialog(
            title = "Limpiar la lista",
            message = "¿Está seguro de que desea limpiar la lista de '${state.currentSection.title}'? Esta acción solo restablece la lista lógica, no se eliminarán archivos físicos.",
            confirmText = "Limpiar",
            onConfirm = { viewModel.clearCurrentSection() },
            onDismiss = { showClearListDialog = false }
        )
    }

    if (showEmptyTrashDialog) {
        ConfirmationDialog(
            title = "Vaciar Papelera",
            message = "¿Está seguro de que desea vaciar la Papelera? Se eliminarán las entradas lógicas.",
            confirmText = "Vaciar",
            isDestructive = true,
            onConfirm = { viewModel.emptyTrash() },
            onDismiss = { showEmptyTrashDialog = false }
        )
    }

    if (showCreateCollectionDialog) {
        CreateCollectionDialog(
            onConfirm = { name -> viewModel.createCollection(name) },
            onDismiss = { showCreateCollectionDialog = false }
        )
    }

    bookToMoveToTrash?.let { targetBook ->
        AlertDialog(
            onDismissRequest = { bookToMoveToTrash = null },
            title = { Text("¿Enviar a la Papelera?") },
            text = { Text("¿Desea enviar \"${targetBook.title}\" a la Papelera? Podrá restaurarlo en cualquier momento desde la sección Papelera.") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.moveToTrash(targetBook.id)
                        bookToMoveToTrash = null
                        scope.launch {
                            val res = snackbarHostState.showSnackbar(
                                message = "\"${targetBook.title}\" enviado a la Papelera",
                                actionLabel = "Deshacer",
                                duration = SnackbarDuration.Short
                            )
                            if (res == SnackbarResult.ActionPerformed) {
                                viewModel.restoreFromTrash(targetBook.id)
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Enviar a la Papelera")
                }
            },
            dismissButton = {
                TextButton(onClick = { bookToMoveToTrash = null }) {
                    Text("Cancelar")
                }
            }
        )
    }

    bookForCollections?.let { b ->
        var currentBookCollectionIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
        LaunchedEffect(b.id) {
            val colls = viewModel.getCollectionsForBook(b.id)
            currentBookCollectionIds = colls.map { it.id }.toSet()
        }
        BookCollectionsDialog(
            bookTitle = b.title,
            allCollections = state.collections,
            initialSelectedIds = currentBookCollectionIds,
            onSave = { selectedIds ->
                viewModel.setBookCollections(b.id, selectedIds)
                bookForCollections = null
            },
            onCreateNewCollection = {
                showCreateCollectionDialog = true
            },
            onDismiss = { bookForCollections = null }
        )
    }

    bookForEditMetadata?.let { b ->
        MetadataEditorDialog(
            book = b,
            onSave = { title, author, series, annotation, language ->
                scope.launch {
                    // Update in repo
                    bookForEditMetadata = null
                }
            },
            onDismiss = { bookForEditMetadata = null }
        )
    }

    quoteToEdit?.let { q ->
        AddQuoteDialog(
            initialText = q.text,
            page = q.page,
            quoteToEdit = q,
            onDismiss = { quoteToEdit = null },
            onSaveQuote = { updatedText, updatedNote, updatedColor ->
                viewModel.updateQuote(q.copy(text = updatedText, note = updatedNote, colorHex = updatedColor))
                quoteToEdit = null
            }
        )
    }
}

@Composable
private fun DrawerNavEntry(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit
) {
    NavigationDrawerItem(
        label = {
            Text(
                label,
                fontSize = 14.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        icon = {
            Icon(
                icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        selected = selected,
        onClick = onClick,
        colors = NavigationDrawerItemDefaults.colors(
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            selectedIconColor = MaterialTheme.colorScheme.primary,
            selectedTextColor = MaterialTheme.colorScheme.onPrimaryContainer,
            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
        ),
        modifier = Modifier
            .padding(horizontal = 12.dp, vertical = 2.dp)
            .heightIn(min = 48.dp)
    )
}

@Composable
private fun BookGridView(
    books: List<Book>,
    showBackTile: Boolean,
    onBackTileClick: () -> Unit,
    onOpenBookDetails: (Long) -> Unit,
    onOpenReader: (Long) -> Unit = {},
    onToggleFavorite: (Long) -> Unit,
    onToggleToRead: (Long) -> Unit,
    onToggleHaveRead: (Long) -> Unit,
    onOpenCollections: (Book) -> Unit,
    onMoveToTrash: (Long) -> Unit,
    onEdit: (Book) -> Unit,
    onRemoveFromReadingNow: ((Book) -> Unit)? = null,
    isCompact: Boolean = false,
    featuredBook: Book? = null
) {
    val configuration = LocalConfiguration.current
    val screenWidth = configuration.screenWidthDp
    val isTablet = screenWidth >= 600
    val isWide = screenWidth >= 840

    val columns = if (isCompact) {
        if (isTablet) GridCells.Adaptive(minSize = 360.dp) else GridCells.Fixed(1)
    } else {
        GridCells.Adaptive(minSize = if (isTablet) 160.dp else 132.dp)
    }
    val horizontalPadding = when {
        isWide -> 24.dp
        isTablet -> 16.dp
        else -> 12.dp
    }
    val contentPadding = if (isCompact) {
        PaddingValues(horizontal = horizontalPadding, vertical = 8.dp)
    } else {
        PaddingValues(horizontal = horizontalPadding, vertical = 12.dp)
    }
    val verticalSpacing = if (isCompact) 8.dp else 16.dp

    LazyVerticalGrid(
        columns = columns,
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(if (isWide) 20.dp else 12.dp),
        verticalArrangement = Arrangement.spacedBy(verticalSpacing),
        modifier = Modifier.fillMaxSize()
    ) {
        if (featuredBook != null) {
            item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                ReadingNowHero(book = featuredBook, onOpen = { onOpenReader(featuredBook.id) })
            }
        }
        if (showBackTile) {
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (isCompact) 56.dp else 100.dp)
                        .clip(MaterialTheme.shapes.small)
                        .clickable { onBackTileClick() },
                    shape = MaterialTheme.shapes.small,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Volver",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
        items(books, key = { it.id }) { book ->
            LibraryBookCard(
                book = book,
                onClick = { onOpenBookDetails(book.id) },
                onOpenReader = { onOpenReader(book.id) },
                onToggleFavorite = { onToggleFavorite(book.id) },
                onToggleToRead = { onToggleToRead(book.id) },
                onToggleHaveRead = { onToggleHaveRead(book.id) },
                onOpenCollections = { onOpenCollections(book) },
                onMoveToTrash = { onMoveToTrash(book.id) },
                onEdit = { onEdit(book) },
                onRemoveFromReadingNow = if (onRemoveFromReadingNow != null) { { onRemoveFromReadingNow(book) } } else null,
                isCompact = isCompact,
                onOpenBookDetails = { onOpenBookDetails(book.id) }
            )
        }
    }
}

@Composable
private fun BookActions(
    book: Book,
    onToggleFavorite: () -> Unit,
    onToggleToRead: () -> Unit,
    onToggleHaveRead: () -> Unit,
    onOpenCollections: () -> Unit,
    onMoveToTrash: () -> Unit,
    onEdit: () -> Unit,
    onRemoveFromReadingNow: (() -> Unit)? = null,
    onOpenBookDetails: () -> Unit = {},
    menuOnly: Boolean = false
) {
    val context = LocalContext.current
    var showMenu by remember { mutableStateOf(false) }

    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = if (menuOnly) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Row(
            modifier = Modifier.padding(horizontal = if (menuOnly) 0.dp else 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
        // Favorito: acción inmediata, siempre visible (área táctil >=48dp)
        if (!menuOnly) IconButton(
            onClick = onToggleFavorite,
            modifier = Modifier.size(48.dp)
        ) {
            Icon(
                imageVector = if (book.isFavorite) Icons.Default.Star else Icons.Outlined.StarBorder,
                contentDescription = if (book.isFavorite) "Quitar de Favoritos" else "Agregar a Favoritos",
                tint = if (book.isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp)
            )
        }

        // Desbordamiento: menú con etiquetas en español para todas las demás acciones (>=48dp)
        Box {
            IconButton(
                onClick = { showMenu = true },
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.MoreVert,
                    contentDescription = "Más opciones de ${book.title}",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp)
                )
            }

            DropdownMenu(
                expanded = showMenu,
                onDismissRequest = { showMenu = false }
            ) {
                DropdownMenuItem(
                    text = { Text("Detalles del documento") },
                    leadingIcon = { Icon(Icons.Outlined.Info, contentDescription = null) },
                    onClick = { showMenu = false; onOpenBookDetails() }
                )

                // 1. Para leer
                if (menuOnly) DropdownMenuItem(
                    text = { Text(if (book.isFavorite) "Quitar de favoritos" else "Añadir a favoritos") },
                    onClick = { showMenu = false; onToggleFavorite() }
                )
                DropdownMenuItem(
                    text = { Text(if (book.isToRead) "Quitar de Para leer" else "Para leer") },
                    leadingIcon = {
                        Icon(
                            imageVector = if (book.isToRead) Icons.Default.Bookmark else Icons.Outlined.BookmarkBorder,
                            contentDescription = null,
                            tint = if (book.isToRead) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    onClick = {
                        showMenu = false
                        onToggleToRead()
                    }
                )

                // 2. Leídos
                DropdownMenuItem(
                    text = { Text(if (book.isHaveRead) "Marcar como no leído" else "Leídos") },
                    leadingIcon = {
                        Icon(
                            imageVector = if (book.isHaveRead) Icons.Default.CheckCircle else Icons.Outlined.CheckCircleOutline,
                            contentDescription = null,
                            tint = if (book.isHaveRead) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    onClick = {
                        showMenu = false
                        onToggleHaveRead()
                    }
                )

                // 3. Colecciones
                DropdownMenuItem(
                    text = { Text("Colecciones") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.FolderSpecial,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    onClick = {
                        showMenu = false
                        onOpenCollections()
                    }
                )

                // 4. Compartir
                DropdownMenuItem(
                    text = { Text("Compartir") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Share,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    onClick = {
                        showMenu = false
                        val file = File(book.filePath)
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
                            context.startActivity(Intent.createChooser(shareIntent, "Compartir ${book.title}"))
                        }
                    }
                )

                // 5. Quitar de Leyendo ahora (si aplica)
                if (book.status == BookStatus.READING && onRemoveFromReadingNow != null) {
                    DropdownMenuItem(
                        text = { Text("Quitar de Leyendo ahora") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.BookmarkRemove,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        },
                        onClick = {
                            showMenu = false
                            onRemoveFromReadingNow()
                        }
                    )
                }

                // 6. Editar información
                DropdownMenuItem(
                    text = { Text("Editar información") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    onClick = {
                        showMenu = false
                        onEdit()
                    }
                )

                HorizontalDivider()

                // 7. Enviar a la Papelera (destructivo, conserva confirmación)
                DropdownMenuItem(
                    text = { Text("Enviar a la Papelera", color = MaterialTheme.colorScheme.error) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.DeleteOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error
                        )
                    },
                    onClick = {
                        showMenu = false
                        onMoveToTrash()
                    }
                )
            }
        }
        }
    }
}

@Composable
private fun LibraryBookCard(
    book: Book,
    onClick: () -> Unit,
    onOpenReader: () -> Unit = {},
    onToggleFavorite: () -> Unit,
    onToggleToRead: () -> Unit,
    onToggleHaveRead: () -> Unit,
    onOpenCollections: () -> Unit,
    onMoveToTrash: () -> Unit,
    onEdit: () -> Unit,
    onRemoveFromReadingNow: (() -> Unit)? = null,
    isCompact: Boolean = false,
    onOpenBookDetails: () -> Unit = onClick
) {

    val isReadable = DocumentFormatCapabilities.isReadable(book.format)

    if (isCompact) {
        // Modo Lista Compacta: fila horizontal densa, portada 44x64dp, sin desbordamientos
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.small)
                .clickable { onClick() },
            shape = MaterialTheme.shapes.small,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Portada pequeña (44x64dp)
                Box(
                    modifier = Modifier
                        .width(44.dp)
                        .height(64.dp)
                        .clip(MaterialTheme.shapes.small)
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                        .clickable { onOpenReader() },
                    contentAlignment = Alignment.Center
                ) {
                    if (!book.coverPath.isNullOrBlank() && File(book.coverPath).exists()) {
                        AsyncImage(
                            model = File(book.coverPath),
                            contentDescription = book.title,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = Icons.Default.Book,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.outline,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = book.format.uppercase(),
                                 style = MaterialTheme.typography.labelSmall,
                                fontSize = 9.sp,
                                 fontWeight = FontWeight.Bold,
                                 color = MaterialTheme.colorScheme.primary
                             )
                         }
                     }
                 }

                Spacer(modifier = Modifier.width(10.dp))

                // Metadatos compactos: Título, Autor, Formato/tamaño, Progreso
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(vertical = 2.dp),
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = book.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = normalizedLibraryAuthor(book.author),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            color = if (isReadable) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                            shape = MaterialTheme.shapes.extraSmall,
                            border = if (!isReadable) BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant) else null
                        ) {
                            Text(
                                text = DocumentFormatCapabilities.badgeText(book.format),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (isReadable) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                        }
                        Text(
                            text = android.text.format.Formatter.formatShortFileSize(LocalContext.current, book.fileSize),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        DocumentCategoryButton(book)
                    }
                    if (book.progressPercent > 0f) {
                        Spacer(modifier = Modifier.height(4.dp))
                        LinearProgressIndicator(
                            progress = { (book.progressPercent / 100f).coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(RoundedCornerShape(1.5.dp))
                        )
                    }
                }

                // Acciones reutilizadas (Favorito + Más opciones)
                BookActions(
                    book = book,
                    onToggleFavorite = onToggleFavorite,
                    onToggleToRead = onToggleToRead,
                    onToggleHaveRead = onToggleHaveRead,
                    onOpenCollections = onOpenCollections,
                    onMoveToTrash = onMoveToTrash,
                    onEdit = onEdit,
                    onRemoveFromReadingNow = onRemoveFromReadingNow,
                    onOpenBookDetails = onOpenBookDetails
                )
            }
        }
    } else {
        Column(Modifier.fillMaxWidth()) {
            val shape = MaterialTheme.shapes.small
            val palette = MaterialTheme.colorScheme
            val tone = listOf(palette.primaryContainer, palette.secondaryContainer, palette.tertiaryContainer)
                .get(book.title.hashCode().mod(3))
            Box(Modifier.fillMaxWidth().aspectRatio(.70f).clip(shape).background(tone)
                .clickable { if (isReadable) onOpenReader() else onClick() }) {
                Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.Center) {
                    Text(book.format.uppercase(), style = MaterialTheme.typography.labelSmall,
                        color = palette.onSurfaceVariant)
                    HorizontalDivider(Modifier.padding(top = 8.dp).fillMaxWidth(.32f),
                        thickness = 2.dp, color = palette.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    Text(book.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                        maxLines = 4, overflow = TextOverflow.Ellipsis)
                    if (book.author.isNotBlank() && !book.author.contains("desconocido", ignoreCase = true)) {
                        Text(book.author, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                book.coverPath?.takeIf { it.isNotBlank() }?.let { cover ->
                    AsyncImage(model = File(cover), contentDescription = "Abrir ${book.title}",
                        modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }
                Row(Modifier.align(Alignment.TopStart).padding(6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (book.isHaveRead) Surface(
                        color = palette.surfaceContainerHigh.copy(alpha = 0.94f),
                        contentColor = palette.onSurface,
                        shape = MaterialTheme.shapes.extraSmall
                    ) {
                        Text("Leído", Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium)
                    }
                    if (book.isFavorite) Surface(color = Color.Black.copy(alpha = .74f), shape = CircleShape) {
                        Icon(Icons.Default.Star, "Favorito", Modifier.size(22.dp).padding(3.dp), tint = Color.White)
                    }
                }
                if (book.progressPercent > 0) {
                    LinearProgressIndicator(progress = { (book.progressPercent / 100f).coerceIn(0f,1f) },
                        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(5.dp),
                        color = palette.primary, trackColor = Color.Black.copy(alpha = .42f))
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(book.title, modifier = Modifier.weight(1f).clickable(onClick = onClick).heightIn(min = 48.dp).padding(top = 6.dp),
                    style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
                    minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                BookActions(book, onToggleFavorite, onToggleToRead, onToggleHaveRead, onOpenCollections,
                    onMoveToTrash, onEdit, onRemoveFromReadingNow, onOpenBookDetails, menuOnly = true)
            }
        }
    }
}

@Composable
private fun AuthorsView(
    authors: List<AuthorItem>,
    onSelectAuthor: (AuthorItem) -> Unit
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 160.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        items(authors) { author ->
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelectAuthor(author) },
                shape = MaterialTheme.shapes.small,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "${author.displayName} — ${author.bookCount}",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun SeriesView(
    series: List<SeriesItem>,
    onSelectSeries: (SeriesItem) -> Unit
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 160.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        items(series) { s ->
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelectSeries(s) },
                shape = MaterialTheme.shapes.small,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "${s.name} — ${s.bookCount}",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }
}

@Composable
private fun CollectionsView(
    collections: List<org.readera.openreadera.data.db.CollectionWithCount>,
    onSelectCollection: (org.readera.openreadera.data.db.CollectionWithCount) -> Unit,
    onCreateNewCollection: () -> Unit
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 160.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        items(collections) { coll ->
            val displayName = when (coll.name) {
                "Novela-grafica" -> "Novela gráfica"
                "Ciencia-ficcion" -> "Ciencia ficción"
                else -> coll.name
            }
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelectCollection(coll) },
                shape = MaterialTheme.shapes.small,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "$displayName — ${coll.bookCount}",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onCreateNewCollection() },
                shape = MaterialTheme.shapes.small,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Crear nueva colección",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun FormatsView(
    formats: List<FormatItem>,
    totalFiles: Int,
    onSelectFormat: (FormatItem) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            shape = MaterialTheme.shapes.medium
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Formatos en la biblioteca",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Total de archivos detectados: $totalFiles. Los formatos con lector integrado se abren directamente; los formatos indexados se catalogan para organización en biblioteca.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 160.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            items(formats) { fmt ->
                val isReadable = DocumentFormatCapabilities.isReadable(fmt.format)
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.medium)
                        .clickable(enabled = fmt.bookCount > 0) { onSelectFormat(fmt) },
                    shape = MaterialTheme.shapes.medium,
                    colors = CardDefaults.cardColors(
                        containerColor = if (fmt.bookCount > 0) MaterialTheme.colorScheme.surfaceContainerLow else MaterialTheme.colorScheme.surfaceContainerLowest
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (fmt.bookCount > 0) 0.8f else 0.4f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = fmt.format,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = if (fmt.bookCount > 0) FontWeight.Bold else FontWeight.Normal,
                                color = if (fmt.bookCount > 0) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline
                            )
                            Surface(
                                shape = CircleShape,
                                color = if (fmt.bookCount > 0) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh
                            ) {
                                Text(
                                    text = "${fmt.bookCount}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (fmt.bookCount > 0) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.outline,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Surface(
                            shape = MaterialTheme.shapes.extraSmall,
                            color = if (isReadable) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f) else MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Text(
                                text = if (isReadable) "Lector integrado" else "Solo indexado",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                color = if (isReadable) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FoldersView(
    folders: List<FolderItem>,
    onSelectFolder: (FolderItem) -> Unit
) {
    val isPhone = LocalConfiguration.current.screenWidthDp < 600
    Column(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("Carpetas", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text("Pantalla de Inicio", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
            Text("Almacenamiento: /storage/emulated/0", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                "Las carpetas compatibles se detectan automáticamente al actualizar la biblioteca.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 240.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            items(folders) { folder ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectFolder(folder) },
                    shape = MaterialTheme.shapes.small,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = folder.folderName,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${folder.bookCount} documentos",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DownloadsPermissionView(
    onOpenPermissionSettings: () -> Unit,
    onOpenZLibrary: (() -> Unit)? = null
) {
    val isPhone = LocalConfiguration.current.screenWidthDp < 600
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = Icons.Default.CloudDownload,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(64.dp)
            )
            Spacer(modifier = Modifier.height(24.dp))
            if (isPhone) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Button(
                        onClick = onOpenPermissionSettings,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Configuración de archivos", fontWeight = FontWeight.Bold)
                    }
                    if (onOpenZLibrary != null) {
                        FilledTonalButton(
                            onClick = onOpenZLibrary,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Buscar en Z-Library", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Button(onClick = onOpenPermissionSettings) {
                        Text("Configuración de archivos", fontWeight = FontWeight.Bold)
                    }
                    if (onOpenZLibrary != null) {
                        FilledTonalButton(onClick = onOpenZLibrary) {
                            Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Buscar en Z-Library", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TrashGridView(
    books: List<Book>,
    onRestore: (Long) -> Unit
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 270.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        items(books, key = { it.id }) { book ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = book.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = normalizedLibraryAuthor(book.author),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Button(
                        onClick = { onRestore(book.id) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Default.Restore, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Restaurar")
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyStateView(
    icon: ImageVector = Icons.AutoMirrored.Filled.MenuBook,
    title: String? = null,
    message: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp, vertical = 32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.widthIn(max = 440.dp)
        ) {
            Surface(
                modifier = Modifier.size(64.dp),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(32.dp)
                    )
                }
            }
            if (title != null) {
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            if (actionLabel != null && onAction != null) {
                Spacer(modifier = Modifier.height(20.dp))
                FilledTonalButton(
                    onClick = onAction,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(actionLabel, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun QuotesLibraryView(
    quotes: List<Quote>,
    books: List<Book>,
    searchQuery: String,
    onOpenQuote: (Quote) -> Unit,
    onDeleteQuote: (Quote) -> Unit,
    onEditQuote: (Quote) -> Unit
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    var filterWithNotesOnly by remember { mutableStateOf(false) }
    var selectedColorFilter by remember { mutableStateOf<String?>(null) }

    val booksById = remember(books) { books.associateBy { it.id } }

    val filteredQuotes = remember(quotes, searchQuery, filterWithNotesOnly, selectedColorFilter, booksById) {
        quotes.filter { q ->
            val book = booksById[q.bookId]
            val matchesSearch = if (searchQuery.isBlank()) true else {
                val qLower = searchQuery.trim().lowercase()
                q.text.lowercase().contains(qLower) ||
                q.note.lowercase().contains(qLower) ||
                (book?.title?.lowercase()?.contains(qLower) == true) ||
                (book?.author?.lowercase()?.contains(qLower) == true)
            }
            val matchesNotesOnly = if (filterWithNotesOnly) q.note.isNotBlank() else true
            val matchesColor = if (selectedColorFilter != null) {
                q.colorHex.equals(selectedColorFilter, ignoreCase = true)
            } else true

            matchesSearch && matchesNotesOnly && matchesColor
        }
    }

    if (quotes.isEmpty()) {
        EmptyStateView(
            icon = Icons.Outlined.FormatQuote,
            title = "Sin citas ni notas aún",
            message = "Al leer cualquier libro o documento, pulsa el botón de citas o mantén pulsado el texto para guardar tus reflexiones y fragmentos destacados aquí."
        )
    } else {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = !filterWithNotesOnly && selectedColorFilter == null,
                    onClick = {
                        filterWithNotesOnly = false
                        selectedColorFilter = null
                    },
                    label = { Text("Todas (${quotes.size})") }
                )
                FilterChip(
                    selected = filterWithNotesOnly,
                    onClick = { filterWithNotesOnly = !filterWithNotesOnly },
                    label = { Text("Solo notas") },
                    leadingIcon = {
                        Icon(Icons.Default.EditNote, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                )
            }

            if (filteredQuotes.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "No se encontraron citas con los filtros aplicados.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                LazyVerticalStaggeredGrid(
                    columns = StaggeredGridCells.Adaptive(minSize = 300.dp),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalItemSpacing = 12.dp
                ) {
                    items(filteredQuotes, key = { it.id }) { quote ->
                        val book = booksById[quote.bookId]
                        QuoteLibraryCard(
                            quote = quote,
                            book = book,
                            onOpen = { onOpenQuote(quote) },
                            onEdit = { onEditQuote(quote) },
                            onDelete = { onDeleteQuote(quote) },
                            onCopy = {
                                val shareText = "“${quote.text}”" + (if (quote.note.isNotBlank()) "\n\nNota: ${quote.note}" else "") + (book?.let { "\n— ${it.title}, pág. ${quote.page + 1}" } ?: "")
                                clipboardManager.setText(AnnotatedString(shareText))
                                android.widget.Toast.makeText(context, "Cita copiada al portapapeles", android.widget.Toast.LENGTH_SHORT).show()
                            },
                            onShare = {
                                val shareText = "“${quote.text}”" + (if (quote.note.isNotBlank()) "\n\nNota: ${quote.note}" else "") + (book?.let { "\n— ${it.title}, pág. ${quote.page + 1}" } ?: "")
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, shareText)
                                }
                                context.startActivity(Intent.createChooser(intent, "Compartir cita"))
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QuoteLibraryCard(
    quote: Quote,
    book: Book?,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit
) {
    val quoteColor = remember(quote.colorHex) {
        try {
            Color(android.graphics.Color.parseColor(quote.colorHex))
        } catch (_: Exception) {
            Color(0xFFFFE082)
        }
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onOpen() },
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
        ) {
            // Color accent bar on the left
            Box(
                modifier = Modifier
                    .width(6.dp)
                    .fillMaxHeight()
                    .background(quoteColor)
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(14.dp)
            ) {
                // Book Title & Page chip
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.Book,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = book?.title ?: "Libro #${quote.bookId}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Surface(
                        shape = MaterialTheme.shapes.extraSmall,
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        modifier = Modifier.padding(start = 8.dp)
                    ) {
                        Text(
                            text = "Pág. ${quote.page + 1}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }

                if (book?.author?.isNotBlank() == true && normalizedLibraryAuthor(book.author) != "Autor desconocido") {
                    Text(
                        text = normalizedLibraryAuthor(book.author),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Highlighted quote text
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = quoteColor.copy(alpha = 0.15f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "“${quote.text}”",
                        style = MaterialTheme.typography.bodyMedium,
                        fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(10.dp)
                    )
                }

                // Personal Note (if any)
                if (quote.note.isNotBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                Icons.Default.EditNote,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = quote.note,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Bottom actions row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val dateFormatted = remember(quote.createdAt) {
                        java.text.SimpleDateFormat("dd/MM/yyyy HH:mm", java.util.Locale.getDefault())
                            .format(java.util.Date(quote.createdAt))
                    }
                    Text(
                        text = dateFormatted,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline
                    )

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onCopy, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Default.ContentCopy, contentDescription = "Copiar", modifier = Modifier.size(16.dp))
                        }
                        IconButton(onClick = onShare, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Default.Share, contentDescription = "Compartir", modifier = Modifier.size(16.dp))
                        }
                        IconButton(onClick = onEdit, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Default.Edit, contentDescription = "Editar", modifier = Modifier.size(16.dp))
                        }
                        IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = "Eliminar", modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DocumentIntakeMenuItems(
    enabled: Boolean,
    onScanDocument: () -> Unit,
    onImagesToPdf: () -> Unit,
    onMergePdfs: () -> Unit
) {
    DropdownMenuItem(
        text = { Text("Escanear documento") },
        leadingIcon = {
            Icon(
                imageVector = Icons.Default.DocumentScanner,
                contentDescription = null
            )
        },
        enabled = enabled,
        onClick = onScanDocument
    )
    DropdownMenuItem(
        text = { Text("Crear PDF desde imágenes") },
        leadingIcon = {
            Icon(
                imageVector = Icons.Default.PhotoLibrary,
                contentDescription = null
            )
        },
        enabled = enabled,
        onClick = onImagesToPdf
    )
    DropdownMenuItem(
        text = { Text("Combinar PDFs") },
        enabled = enabled,
        onClick = onMergePdfs
    )
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun uniqueScanOutputFile(directory: File, fileName: String): File {
    if (!directory.isDirectory) {
        directory.mkdirs()
    }
    val baseName = fileName.substringBeforeLast('.', fileName).ifBlank { "scan" }
    val extension = fileName.substringAfterLast('.', "pdf").ifBlank { "pdf" }
    var candidate = File(directory, "$baseName.$extension")
    var suffix = 2
    while (candidate.exists()) {
        candidate = File(directory, "$baseName-$suffix.$extension")
        suffix++
    }
    return candidate
}


private fun normalizedLibraryAuthor(author: String): String =
    if (author.isBlank() || author.equals("Desconocido", ignoreCase = true) || author.equals("Autor desconocido", ignoreCase = true)) {
        "Autor desconocido"
    } else author

@Composable
private fun MoreHubScreen(
    onOpenSection: (LibrarySection) -> Unit,
    onOpenSettings: () -> Unit
) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            contentPadding = PaddingValues(vertical = 12.dp),
            modifier = Modifier.widthIn(max = 760.dp).fillMaxSize()
        ) {
            item {
                AxiomPreferenceGroup("Lectura") {
                    MoreEntry("Diario de lectura", Icons.Default.MenuBook) {
                        onOpenSection(LibrarySection.JOURNAL)
                    }
                    MoreEntry("Estadísticas", Icons.Default.BarChart) {
                        onOpenSection(LibrarySection.READING_STATS)
                    }
                }
            }
            item {
                AxiomPreferenceGroup("Biblioteca") {
                    MoreEntry("Google Drive", Icons.Default.CloudSync) {
                        onOpenSection(LibrarySection.DRIVE_SYNC)
                    }
                    MoreEntry("Papelera", Icons.Default.DeleteOutline) {
                        onOpenSection(LibrarySection.TRASH)
                    }
                }
            }
            item {
                AxiomPreferenceGroup("Aplicación") {
                    MoreEntry("Ajustes", Icons.Default.Settings, onOpenSettings)
                }
            }
        }
    }
}

@Composable
private fun MoreEntry(
    title: String, icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit
) {
    ListItem(
        modifier = Modifier.clip(MaterialTheme.shapes.extraSmall).clickable(onClick = onClick),
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        headlineContent = { Text(title, style = MaterialTheme.typography.titleMedium) },
        leadingContent = { Icon(icon, null, tint = MaterialTheme.colorScheme.primary) },
        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null) }
    )
}

@Composable
private fun ReadingNowHero(book: Book, onOpen: () -> Unit) {
    Card(
        onClick = onOpen,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(20.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val coverFile = book.coverPath?.takeIf { it.isNotBlank() }?.let(::File)
            if (coverFile?.isFile == true) {
                AsyncImage(model = coverFile, contentDescription = "Portada de ${book.title}",
                    modifier = Modifier.width(72.dp).height(104.dp).clip(MaterialTheme.shapes.small),
                    contentScale = ContentScale.Crop)
            } else {
                Surface(modifier = Modifier.size(width = 72.dp, height = 104.dp), shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.secondaryContainer) {
                    Icon(Icons.Default.AutoStories, contentDescription = null, modifier = Modifier.padding(22.dp),
                        tint = MaterialTheme.colorScheme.onSecondaryContainer)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Retomar lectura", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer)
                Text(book.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onPrimaryContainer)
                Text(normalizedLibraryAuthor(book.author), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer)
                LinearProgressIndicator(progress = { (book.progressPercent / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp), color = MaterialTheme.colorScheme.primary)
                Text("${book.progressPercent.toInt()} %", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer)
        }
    }
}


private fun librarySectionIcon(section: LibrarySection) = when (section) {
    LibrarySection.READING_NOW -> Icons.AutoMirrored.Filled.MenuBook
    LibrarySection.ALL_DOCUMENTS -> Icons.Default.LibraryBooks
    LibrarySection.FAVORITES -> Icons.Default.Star
    LibrarySection.TO_READ -> Icons.Default.Bookmark
    LibrarySection.HAVE_READ -> Icons.Default.CheckCircle
    LibrarySection.AUTHORS -> Icons.Default.Person
    LibrarySection.SERIES -> Icons.Default.AutoStories
    LibrarySection.COLLECTIONS -> Icons.Default.FolderSpecial
    LibrarySection.FORMATS -> Icons.Default.Description
    LibrarySection.FOLDERS -> Icons.Default.Folder
    LibrarySection.QUOTES -> Icons.Default.FormatQuote
    LibrarySection.DOWNLOADS -> Icons.Default.Download
    LibrarySection.ZLIBRARY -> Icons.Default.CloudDownload
    LibrarySection.OPDS_CATALOGS -> Icons.Default.RssFeed
    LibrarySection.ACADEMIC_PAPERS -> Icons.Default.School
    LibrarySection.COMICS_MANGA -> Icons.Default.PhotoLibrary
    LibrarySection.JOURNAL -> Icons.Default.RateReview
    LibrarySection.READING_STATS -> Icons.Default.BarChart
    LibrarySection.DRIVE_SYNC -> Icons.Default.CloudSync
    LibrarySection.TRASH -> Icons.Default.DeleteOutline
}
