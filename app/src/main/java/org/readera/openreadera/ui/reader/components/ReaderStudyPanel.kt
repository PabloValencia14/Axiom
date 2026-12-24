package org.readera.openreadera.ui.reader.components

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import org.readera.openreadera.data.model.DrawingStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import org.readera.openreadera.OpenReadEraApplication
import org.readera.openreadera.data.model.Book
import org.readera.openreadera.data.model.Quote
import org.readera.openreadera.engine.RenderOptions

@Composable
fun ReaderStudyPanel(
    openTab: (Long) -> Unit, saveInk: (Long, DrawingStroke, Boolean) -> Unit,
    currentBookId: Long, currentPage: Int, quotes: List<Quote>, history: List<Int>,
    historyIndex: Int, onHistory: (Int) -> Unit,
    onNavigate: (Int) -> Unit, onSaveNote: (String) -> Unit,
    onReferences: () -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier
) {
    val application = LocalContext.current.applicationContext as OpenReadEraApplication
    val prefs = remember { application.getSharedPreferences("study_tabs", 0) }
    var pinned by remember { mutableStateOf(prefs.getString("books", "").orEmpty().split(",").mapNotNull { it.toLongOrNull() }) }
    fun setTabs(ids: List<Long>) {
        pinned = ids.distinct()
        prefs.edit().putString("books", pinned.joinToString(",")).apply()
    }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val draftKey = "draft_${currentBookId}_$currentPage"
    var note by rememberSaveable(draftKey) { mutableStateOf(prefs.getString(draftKey, "").orEmpty()) }
    DisposableEffect(draftKey) {
        onDispose {
            val edit = prefs.edit()
            if (note.isBlank()) edit.remove(draftKey) else edit.putString(draftKey, note)
            edit.apply()
        }
    }
    var books by remember { mutableStateOf<List<Book>>(emptyList()) }
    var selectedId by rememberSaveable(currentBookId) { mutableStateOf(prefs.getLong("secondary_$currentBookId", -1L).takeIf { it > 0 }) }
    LaunchedEffect(selectedId) { selectedId?.let { prefs.edit().putLong("secondary_$currentBookId", it).apply() } }
    var page by rememberSaveable(selectedId) { mutableIntStateOf(prefs.getInt("page_$selectedId", 0)) }
    LaunchedEffect(selectedId, page) { if (selectedId != null) prefs.edit().putInt("page_$selectedId", page).apply() }
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var count by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    LaunchedEffect(currentBookId) {
        try {
            books = withContext(Dispatchers.IO) { application.repository.getAllBooksList() }
                .filter { it.id != currentBookId && !it.isTrash }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { error = "No se pudo cargar la biblioteca" }
    }
    val selected = books.find { it.id == selectedId }
    LaunchedEffect(selected?.filePath, page, tab) {
        if (tab != 1) { bitmap = null; return@LaunchedEffect }
        bitmap = null
        error = null
        val book = selected ?: return@LaunchedEffect
        loading = true
        try {
            val result = withContext(Dispatchers.IO) {
                application.engineManager.getEngineForDocument(book.filePath).use { engine ->
                    check(engine.open(book.filePath)) { "No se pudo abrir el documento. Puede requerir contraseña." }
                    val pages = engine.getPageCount()
                    check(pages > 0) { "El documento no contiene páginas." }
                    val index = page.coerceIn(0, pages - 1)
                    val size = engine.getPageSize(index)
                    val height = (900f * size.height / size.width.coerceAtLeast(1f)).toInt().coerceIn(1, 1800)
                    val image = Bitmap.createBitmap(900, height, Bitmap.Config.ARGB_8888)
                    try {
                        check(engine.renderPage(index, image, RenderOptions())) { "No se pudo mostrar la página." }
                        image to pages
                    } catch (failure: Throwable) { image.recycle(); throw failure }
                }
            }
            if (page !in 0 until result.second) {
                result.first.recycle()
                page = page.coerceIn(0, result.second - 1)
                return@LaunchedEffect
            }
            bitmap = result.first
            count = result.second
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { error = failure.message ?: "No se pudo abrir el documento" }
        finally { loading = false }
    }
    Surface(modifier, tonalElevation = 4.dp, shadowElevation = 8.dp) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Estudio", style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = onClose) { Text("Cerrar") }
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = currentBookId in pinned, onClick = {
                    setTabs(if (currentBookId in pinned) pinned - currentBookId else pinned + currentBookId)
                }, label = { Text(if (currentBookId in pinned) "Desfijar actual" else "Fijar actual") })
                pinned.forEach { id ->
                    books.find { it.id == id }?.let { book ->
                        InputChip(selected = selectedId == id, onClick = { openTab(id) },
                            label = { Text(book.title, Modifier.widthIn(max = 170.dp), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) })
                    }
                }
            }
            Row(Modifier.fillMaxWidth()) {
                listOf("Notas", "Documento", "Historial").forEachIndexed { index, title ->
                    TextButton(onClick = { tab = index }, modifier = Modifier.weight(1f)) {
                        Text(title, color = if (tab == index) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            when (tab) {
                0 -> Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Página ${currentPage + 1}", style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Apunte de esta página") }, modifier = Modifier.fillMaxWidth(), minLines = 4)
                    Button(enabled = note.isNotBlank(), onClick = { onSaveNote(note.trim()); note = "" }) { Text("Guardar apunte") }
                    TextButton(onClick = onReferences) { Text("Índice, marcadores y referencias") }
                    quotes.filter { it.deletedAt == 0L }.forEach { quote ->
                        OutlinedCard(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp)) {
                                TextButton(onClick = { onNavigate(quote.page) }) { Text("Página ${quote.page + 1}") }
                                if (quote.text.isNotBlank()) Text(quote.text)
                                if (quote.note.isNotBlank()) Text(quote.note)
                            }
                        }
                    }
                }
                1 -> {
                    var choosing by remember { mutableStateOf(false) }
                    Box {
                        OutlinedButton(onClick = { choosing = true }, modifier = Modifier.fillMaxWidth()) {
                            Text(selected?.title ?: "Elegir documento", Modifier.weight(1f), maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            Text(" ▾")
                        }
                        DropdownMenu(expanded = choosing, onDismissRequest = { choosing = false },
                            modifier = Modifier.widthIn(max = 340.dp).heightIn(max = 360.dp)) {
                            books.sortedBy { it.title.lowercase() }.forEach { book ->
                                DropdownMenuItem(text = { Text(book.title, maxLines = 2,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                                    onClick = {
                                        selectedId = book.id
                                        choosing = false
                                        if (book.id !in pinned) setTabs(pinned + book.id)
                                    })
                            }
                        }
                    }
                    if (books.isEmpty()) Text("Añade otro documento a la biblioteca para compararlo aquí.")
                    if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    bitmap?.let { image -> selected?.let { book ->
                        key(book.id, page) {
                            val strokes by remember { application.repository.getStrokesForPage(book.id, page) }.collectAsStateWithLifecycle(emptyList())
                            var zoom by remember { mutableFloatStateOf(1f) }
                            var pan by remember { mutableStateOf(Offset.Zero) }
                            var size by remember { mutableStateOf(IntSize.Zero) }
                            var tool by remember { mutableStateOf<DrawingTool?>(null) }
                            val transform = rememberTransformableState { factor, delta, _ ->
                                zoom = (zoom * factor).coerceIn(1f, 5f)
                                val x = size.width * (zoom - 1) / 2
                                val y = size.height * (zoom - 1) / 2
                                pan = Offset((pan.x + delta.x).coerceIn(-x, x), (pan.y + delta.y).coerceIn(-y, y))
                            }
                            Row(Modifier.horizontalScroll(rememberScrollState())) {
                                TextButton(onClick = { tool = null }) { Text("Mover") }
                                FilterChip(selected = tool == DrawingTool.PEN, onClick = { tool = DrawingTool.PEN }, label = { Text("Lápiz") })
                                FilterChip(selected = tool == DrawingTool.ERASER, onClick = { tool = DrawingTool.ERASER }, label = { Text("Borrar") })
                                TextButton(onClick = { zoom = 1f; pan = Offset.Zero }) { Text("Ajustar") }
                            }
                            Box(Modifier.weight(1f).fillMaxWidth().clipToBounds().onSizeChanged { size = it }
                                .transformable(transform, enabled = tool == null)) {
                                Box(Modifier.fillMaxSize().graphicsLayer {
                                    scaleX = zoom; scaleY = zoom; translationX = pan.x; translationY = pan.y
                                }) {
                                    Image(image.asImageBitmap(), "Página ${page + 1} de ${book.title}", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                                    StylusInkingLayer(modifier = Modifier.matchParentSize(), page = page, savedStrokes = strokes,
                                        pageAspectRatio = image.width.toFloat() / image.height, inputScale = zoom,
                                        currentTool = tool ?: DrawingTool.PEN, writingMode = tool != null,
                                        currentColorHex = "#D32F2F", currentStrokeWidth = 3f,
                                        onStrokeFinished = { saveInk(book.id, it, false) }, onDeleteStroke = { saveInk(book.id, it, true) })
                                }
                            }
                        }
                    } }
                    if (selected != null) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton(enabled = !loading && page > 0, onClick = { page-- }) { Text("Anterior") }
                        Text("${page + 1} / $count")
                        TextButton(enabled = !loading && page + 1 < count, onClick = { page++ }) { Text("Siguiente") }
                    }
                }
                2 -> Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    Row {
                        TextButton(enabled = historyIndex > 0, onClick = { onHistory(historyIndex - 1) }) { Text("Atrás") }
                        TextButton(enabled = historyIndex in 0 until history.lastIndex, onClick = { onHistory(historyIndex + 1) }) { Text("Adelante") }
                    }
                    Text("Posiciones visitadas en esta sesión")
                    history.asReversed().distinct().forEach { position -> TextButton(onClick = { onNavigate(position) }) { Text("Página ${position + 1}") } }
                }
            }
        }
    }
}
