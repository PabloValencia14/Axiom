package org.readera.openreadera.ui.reader.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.readera.openreadera.data.ai.AiQuestion
import org.readera.openreadera.ui.reader.AiAssistantController
import org.readera.openreadera.ui.reader.AiPrompt

private data class Action(val title: String, val icon: ImageVector, val detail: String, val run: () -> Unit)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AssistantActions(
    library: Boolean, pdf: Boolean, chatGpt: Boolean, page: Int, selection: String?,
    dismiss: () -> Unit, openLibrary: () -> Unit, draft: (String) -> Unit, ask: (AiPrompt) -> Unit
) {
    val number = page + 1
    val subject = if (selection == null) "la página $number" else "el fragmento seleccionado"
    fun send(title: String, icon: ImageVector, detail: String, prompt: String, whole: Boolean = false) =
        Action(title, icon, detail) { ask(AiPrompt(title, AiQuestion(prompt, whole))) }
    val featured = if (library) listOf(
        Action("Buscar", Icons.Outlined.Search, "") { draft("Busca en mi biblioteca: ") },
        send("Mi progreso", Icons.Outlined.DonutLarge, "", "Haz un gráfico HTML de mi progreso y destaca lecturas en curso."),
        send("Plan semanal", Icons.Outlined.DateRange, "", "Consulta mis pendientes y lecturas en curso y diseña un plan de siete días.")
    ) else listOf(
        send("Explicar", Icons.Outlined.Lightbulb, "", "Explica $subject con un ejemplo, define los términos difíciles y cita la fuente."),
        send("Diagrama", Icons.Outlined.AccountTree, "", "Explica $subject con un diagrama HTML y CSS adaptable, con una cita."),
        send("Practicar", Icons.Outlined.Quiz, "", "Hazme una pregunta sobre $subject. Espera mi respuesta antes de corregirme y citar el pasaje.")
    )
    val actions = buildList {
        if (chatGpt) {
            add(Action("Controlar Axiom", Icons.Outlined.Tune, "Cambia el tema, la letra o la vista con tu confirmación") {
                draft("Cambia los ajustes de lectura para ")
            })
            if (library) {
                add(Action("Gestionar libros", Icons.Outlined.LibraryBooks, "Favoritos, estados, colecciones y metadatos") {
                    draft("Busca en mi biblioteca y añade a favoritos ")
                })
                add(Action("Abrir una sección", Icons.Outlined.Explore, "Ve a estadísticas, notas, Drive o cualquier sección") {
                    draft("Abre la sección de ")
                })
            } else {
                add(Action("Tomar notas", Icons.Outlined.EditNote, "Guarda una nota vinculada a esta página") {
                    draft("Guarda como nota en la página $number: ")
                })
                add(Action("Ir a una página", Icons.Outlined.FindInPage, "Busca un pasaje y navega hasta él") {
                    draft("Busca en el documento y llévame a la página donde ")
                })
            }
        }
        if (library) {
            add(send("Continuar leyendo", Icons.Outlined.Bookmarks, "Lecturas abiertas y avance", "Consulta los libros en lectura. Recomienda cuál retomar según mi progreso."))
            add(send("Elegir mi próxima lectura", Icons.Outlined.AutoAwesome, "Según favoritos y pendientes", "Compara mis favoritos con mis pendientes y recomienda hasta tres próximas lecturas."))
            add(send("Organizar pendientes", Icons.Outlined.LibraryBooks, "Agrupa por temas y prioridad", "Agrupa los títulos pendientes por temas, explica el criterio y sugiere un orden."))
        } else if (selection != null) {
            add(send("Resumir", Icons.Outlined.ShortText, "Condensa el fragmento", "Resume el fragmento seleccionado en tres puntos."))
            add(send("Contextualizar", Icons.Outlined.FindInPage, "Relaciona el pasaje con el resto del texto", "Relaciona este fragmento con otros pasajes y cita sus páginas."))
            add(send("Traducir", Icons.Outlined.Translate, "Conserva el sentido del original", "Traduce el fragmento al español y aclara los términos técnicos."))
        } else {
            add(send("Resumen", Icons.Outlined.Subject, "Estructura y conclusiones", "Resume todas las secciones del documento y sus conclusiones, con citas.", true))
            add(send("Ideas clave", Icons.Outlined.TipsAndUpdates, "Conceptos ordenados por importancia", "Extrae las ideas clave del documento con referencias.", true))
            add(send("Preguntas de estudio", Icons.Outlined.School, "Ocho preguntas y sus respuestas", "Genera ocho preguntas con respuesta sobre todo el documento.", true))
            if (chatGpt) add(send("Mis anotaciones", Icons.Outlined.EditNote, "Notas, subrayados y dudas", "Consulta ver_anotaciones y relaciona mis notas con sus páginas."))
            if (pdf) add(Action("Editar PDF", Icons.Outlined.PictureAsPdf, "Texto, imagen, trazos o enlace en una copia") {
                draft("Propón una edición en la página $number para ")
            })
        }
        if (!library) add(Action("Mi biblioteca", Icons.Outlined.LocalLibrary, "Buscar, organizar y planificar lecturas", openLibrary))
    }
    val colors = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = dismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
        containerColor = colors.surfaceContainerLow,
        sheetMaxWidth = 540.dp
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 22.dp)) {
            Text(when {
                library -> "Mi biblioteca"
                selection != null -> "Fragmento seleccionado"
                else -> "Página $number"
            }, style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                featured.forEachIndexed { index, action ->
                    val tone = listOf(colors.primaryContainer, colors.secondaryContainer, colors.tertiaryContainer)[index]
                    Surface(onClick = { dismiss(); action.run() }, shape = MaterialTheme.shapes.extraLarge,
                        color = tone, modifier = Modifier.weight(1f)) {
                        Column(Modifier.padding(vertical = 16.dp, horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(action.icon, null, Modifier.size(28.dp))
                            Spacer(Modifier.height(9.dp))
                            Text(action.title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
            Text(if (library) "Lecturas" else if (selection == null) "Documento" else "Más acciones",
                Modifier.padding(top = 22.dp, bottom = 10.dp), style = MaterialTheme.typography.titleSmall, color = colors.primary)
            Surface(shape = MaterialTheme.shapes.extraLarge, color = colors.surface) {
                Column {
                    actions.forEachIndexed { index, action ->
                        if (index > 0) HorizontalDivider(Modifier.padding(start = 70.dp, end = 16.dp), color = colors.outlineVariant.copy(alpha = .55f))
                        Surface(onClick = { dismiss(); action.run() }, color = colors.surface) {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Surface(shape = CircleShape, color = colors.surfaceContainerHigh) {
                                    Icon(action.icon, null, Modifier.padding(10.dp).size(20.dp), tint = colors.primary)
                                }
                                Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                                    Text(action.title, style = MaterialTheme.typography.titleSmall)
                                    Text(action.detail, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                }
                                Icon(Icons.Outlined.ChevronRight, null, tint = colors.outline)
                            }
                        }
                    }
                }
            }
        }
    }
}

private val bookLink = Regex("""\[libro\s+(\d+)]""", RegexOption.IGNORE_CASE)

@Composable
internal fun LibraryLinks(text: String, controller: AiAssistantController, open: (Long) -> Unit, details: (Long) -> Unit) {
    val ids = remember(text) { bookLink.findAll(text).mapNotNull { it.groupValues[1].toLongOrNull() }.distinct().take(10).toList() }
    ids.forEach { id ->
        val book by produceState<org.readera.openreadera.data.model.Book?>(null, id) { value = controller.referencedBook(id) }
        book?.let { item ->
            FilledTonalButton(onClick = { open(id) }, modifier = Modifier.fillMaxWidth()) {
                Text(item.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Icons.Outlined.ChatBubbleOutline, "Abrir chat del libro")
            }
            TextButton(onClick = { details(id) }) { Text("Ver ficha y organizar") }
        }
    }
}
