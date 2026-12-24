package org.readera.openreadera.ui.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.readera.openreadera.data.model.Book
import org.readera.openreadera.engine.EngineManager
import kotlin.coroutines.coroutineContext

private data class ContentMatch(val book: Book, val page: Int, val excerpt: String)

@Composable
internal fun LibraryContentSearchDialog(books: List<Book>, onOpenReader: (Long, Int) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var matches by remember { mutableStateOf(emptyList<ContentMatch>()) }
    var searching by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Busca en el texto de los documentos locales. Los escaneos necesitan OCR previo.") }
    var searchJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    DisposableEffect(Unit) { onDispose { searchJob?.cancel() } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Buscar en documentos") },
        text = {
            Column(Modifier.fillMaxWidth()) {
                OutlinedTextField(query, { query = it }, singleLine = true, label = { Text("Texto que buscar") }, enabled = !searching)
                Spacer(Modifier.height(8.dp))
                Text(status, style = MaterialTheme.typography.bodySmall)
                if (searching) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
                LazyColumn(Modifier.heightIn(max = 400.dp)) {
                    items(matches) { match ->
                        ListItem(
                            headlineContent = { Text(match.book.title) },
                            supportingContent = { Text("Página ${match.page + 1} · ${match.excerpt}") },
                            modifier = Modifier.clickable { onDismiss(); onOpenReader(match.book.id, match.page) }
                        )
                    }
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cerrar") } },
        confirmButton = {
            TextButton(enabled = searching || query.trim().length >= 2, onClick = {
                if (searching) {
                    searchJob?.cancel()
                    searching = false
                    status = "Búsqueda cancelada"
                } else {
                    val needle = query.trim()
                    matches = emptyList()
                    searching = true
                    searchJob = scope.launch {
                        val skipped = mutableListOf<String>()
                        try {
                            val found = withContext(Dispatchers.IO) {
                                val results = mutableListOf<ContentMatch>()
                                val manager = EngineManager(context)
                                for (book in books) {
                                    coroutineContext.ensureActive()
                                    if (results.size >= 100) break
                                    try {
                                        manager.getEngineForDocument(book.filePath).use { engine ->
                                            if (!engine.open(book.filePath)) { skipped += book.title; return@use }
                                            for (page in 0 until engine.getPageCount()) {
                                                coroutineContext.ensureActive()
                                                val text = engine.getPageText(page)
                                                val index = text.indexOf(needle, ignoreCase = true)
                                                if (index >= 0) {
                                                    results += ContentMatch(book, page, text.substring((index - 45).coerceAtLeast(0), (index + needle.length + 100).coerceAtMost(text.length)).replace('\n', ' '))
                                                    break
                                                }
                                            }
                                        }
                                    } catch (cancelled: CancellationException) { throw cancelled }
                                    catch (_: Exception) { skipped += book.title }
                                }
                                results
                            }
                            matches = found
                            status = "${found.size} documentos encontrados" + (if (found.size >= 100) " (límite de 100)" else "") + (if (skipped.isNotEmpty()) "\nSin consultar (${skipped.size}) · " + skipped.take(3).joinToString(", ") + (if (skipped.size > 3) "…" else "") else "")
                        } finally { if (coroutineContext[kotlinx.coroutines.Job]?.isActive == true) searching = false }
                    }
                }
            }) { Text(if (searching) "Cancelar" else "Buscar") }
        }
    )
}
