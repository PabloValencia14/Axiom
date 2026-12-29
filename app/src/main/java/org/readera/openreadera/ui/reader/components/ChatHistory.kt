package org.readera.openreadera.ui.reader.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.readera.openreadera.ui.reader.AiAssistantController

@Composable
internal fun ChatHistory(controller: AiAssistantController, onOpen: (Long) -> Unit) {
    var open by remember { mutableStateOf(false) }
    IconButton(onClick = { open = true }) { Icon(Icons.Default.History, "Historial de chats") }
    if (!open) return
    var query by remember { mutableStateOf("") }
    val history by produceState<List<AiAssistantController.HistoryItem>?>(null, controller) {
        value = controller.history()
    }
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text("Historial de chats") },
        text = {
            Column {
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge,
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    placeholder = { Text("Documento o última pregunta") }
                )
                val results = history?.filter { it.title.contains(query, true) || it.preview.contains(query, true) }
                when {
                    results == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    results.isEmpty() -> Text(if (query.isBlank()) "Aún no hay conversaciones" else "Sin coincidencias", Modifier.padding(16.dp))
                    else -> LazyColumn(Modifier.heightIn(max = 400.dp)) {
                        items(results, key = { it.id }) { row ->
                            ListItem(
                                headlineContent = { Text(row.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                supportingContent = { Text(row.preview, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                                overlineContent = if (row.id == controller.bookId) ({ Text("Documento actual") }) else null,
                                colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                                modifier = Modifier.clickable {
                                    open = false
                                    if (row.id != controller.bookId) onOpen(row.id)
                                }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { open = false }) { Text("Cerrar") } }
    )
}
