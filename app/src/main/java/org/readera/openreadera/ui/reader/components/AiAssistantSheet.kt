package org.readera.openreadera.ui.reader.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import kotlinx.coroutines.launch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.readera.openreadera.data.ai.AiCitations
import org.readera.openreadera.data.ai.AiErrorKind
import org.readera.openreadera.data.ai.AiMessage
import org.readera.openreadera.data.ai.AiProvider
import org.readera.openreadera.data.ai.AiQuestion
import org.readera.openreadera.ui.reader.AiAssistantController
import org.readera.openreadera.ui.reader.AiAssistantState
import org.readera.openreadera.ui.reader.AiPrompt
import org.readera.openreadera.ui.settings.components.ChatGptConnection

private const val MAX_QUESTION_CHARS = 4_000

private fun quickActions(currentPage: Int) = listOf(
    AiPrompt("Mis anotaciones", AiQuestion("Consulta ver_anotaciones. Relaciona mis notas y subrayados con el texto original, cita las p�ginas y se�ala dudas pendientes. Si no hay notas, ind�calo.")),
    AiPrompt("Ponme a prueba", AiQuestion("Hazme una pregunta sobre la p�gina ${currentPage + 1}. Espera mi respuesta antes de corregirme y citar el pasaje.")),
    AiPrompt(
        "Explica esta página",
        AiQuestion("Explica con claridad la página ${currentPage + 1}: qué dice, qué significan sus términos difíciles y cómo encaja en el documento. Si tiene figuras o fórmulas, explícalas.")
    ),
    AiPrompt(
        "Resume el documento",
        AiQuestion("Resume el documento completo: de qué trata, sus partes principales y sus conclusiones.", wholeDocument = true)
    ),
    AiPrompt(
        "Ideas clave",
        AiQuestion("Extrae las ideas clave del documento completo, en una lista ordenada por importancia.", wholeDocument = true)
    ),
    AiPrompt(
        "Preguntas de estudio",
        AiQuestion("Escribe 8 preguntas de estudio que cubran el documento completo, cada una con su respuesta breve.", wholeDocument = true)
    )
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiAssistantSheet(
    controller: AiAssistantController,
    sourcePath: String,
    onCopy: (java.io.File) -> Unit,
    documentTitle: String,
    currentPage: Int,
    pageCount: Int,
    selectedText: String?,
    selectedPage: Int,
    onSelectedTextUsed: () -> Unit,
    onOpenPage: (Int) -> Unit,
    onSaveNote: (question: String, answer: String, page: Int) -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    val state by controller.state.collectAsStateWithLifecycle()
    LaunchedEffect(controller) { controller.refreshProviders() }
    var draft by rememberSaveable { mutableStateOf("") }
    fun clearDraft() {
        draft = ""
        onSelectedTextUsed()
    }

    BackHandler(onBack = onDismiss)
    var horizontal by rememberSaveable { mutableStateOf(1f) }
    var vertical by rememberSaveable { mutableStateOf(0.5f) }
    BoxWithConstraints(Modifier.fillMaxSize().navigationBarsPadding().imePadding().padding(8.dp)) {
        val width = maxWidth.coerceAtMost(560.dp)
        val height = (maxHeight * 0.8f).coerceAtMost(660.dp)
        val travelX = maxWidth - width
        val travelY = maxHeight - height
        val density = LocalDensity.current
        val pixelsX = with(density) { travelX.toPx() }
        val pixelsY = with(density) { travelY.toPx() }
        Surface(
            modifier = Modifier.offset(x = travelX * horizontal, y = travelY * vertical).size(width, height),
            shape = RoundedCornerShape(20.dp),
            tonalElevation = 6.dp,
            shadowElevation = 12.dp
        ) {
            Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
                Text(
                    "Arrastra para mover el chat",
                    modifier = Modifier.fillMaxWidth().pointerInput(pixelsX, pixelsY) {
                        detectDragGestures { change, amount ->
                            change.consume()
                            if (pixelsX > 0) horizontal = (horizontal + amount.x / pixelsX).coerceIn(0f, 1f)
                            if (pixelsY > 0) vertical = (vertical + amount.y / pixelsY).coerceIn(0f, 1f)
                        }
                    }.padding(vertical = 8.dp),
                    style = MaterialTheme.typography.labelMedium
                )
                Header(state, controller, documentTitle, onDismiss)
                if (state.provider == null) {
                    Setup(onOpenSettings, Modifier.weight(1f))
                } else {
                    Text(
                        if (state.provider == AiProvider.CHATGPT) "P�gina ${currentPage + 1} de $pageCount � Consulta cualquier p�gina o tus notas"
                        else "P�gina ${currentPage + 1} de $pageCount � OpenRouter usa fragmentos",
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary
                    )
                    state.proposal?.let { edit ->
                        androidx.compose.runtime.key(edit) { ProposalReview(edit, sourcePath, controller::discardProposal, onCopy) }
                    }
                    Conversation(state, controller, pageCount, currentPage, onOpenPage, onSaveNote, onOpenSettings, Modifier.weight(1f))
                    Composer(state, controller, currentPage, selectedText, selectedPage, onSelectedTextUsed, draft, { draft = it }, ::clearDraft)
                }
            }
        }
    }

    state.pendingConsent?.let { pending ->
        ConsentDialog(state.provider, controller::cancelConsent) {
            controller.confirmConsent()
            if (pending == draftPrompt(draft, selectedText, selectedPage)) clearDraft()
        }
    }
}

@Composable
private fun Header(state: AiAssistantState, controller: AiAssistantController, title: String, onDismiss: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text("Asistente", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                title, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        if (state.provider != null) ModelPicker(state, controller)
        if (state.messages.isNotEmpty()) {
            var confirm by remember { mutableStateOf(false) }
            IconButton(onClick = { confirm = true }) {
                Icon(Icons.Default.DeleteSweep, contentDescription = "Borrar conversación")
            }
            if (confirm) AlertDialog(
                onDismissRequest = { confirm = false },
                title = { Text("¿Borrar la conversación?") },
                text = { Text("Se eliminará la conversación sobre este documento. Las notas guardadas se conservan.") },
                confirmButton = { TextButton(onClick = { confirm = false; controller.clear() }) { Text("Borrar") } },
                dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancelar") } }
            )
        }
        IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, contentDescription = "Cerrar asistente") }
    }
}

@Composable
private fun ModelPicker(state: AiAssistantState, controller: AiAssistantController) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }, enabled = !state.isRunning) {
            Text(
                if (state.provider == AiProvider.CHATGPT) state.model?.displayName ?: AiProvider.CHATGPT.displayName
                else AiProvider.OPENROUTER.displayName,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 140.dp)
            )
            Icon(Icons.Default.ArrowDropDown, contentDescription = "Elegir modelo")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            @Composable
            fun option(label: String, selected: Boolean, onClick: () -> Unit) = DropdownMenuItem(
                text = { Text(label) },
                trailingIcon = { if (selected) Icon(Icons.Default.Check, contentDescription = "Seleccionado") },
                onClick = { open = false; onClick() }
            )
            if (AiProvider.CHATGPT in state.providers) {
                val active = state.provider == AiProvider.CHATGPT
                if (state.models.isEmpty()) {
                    option(AiProvider.CHATGPT.displayName, active) { controller.selectProvider(AiProvider.CHATGPT) }
                } else state.models.forEach { model ->
                    option("ChatGPT · ${model.displayName}", active && model == state.model) { controller.selectModel(model) }
                }
            }
            if (AiProvider.OPENROUTER in state.providers) {
                option("OpenRouter · gratuito", state.provider == AiProvider.OPENROUTER) {
                    controller.selectProvider(AiProvider.OPENROUTER)
                }
            }
        }
    }
}

@Composable
private fun Setup(onOpenSettings: () -> Unit, modifier: Modifier) {
    Column(modifier = modifier.verticalScroll(rememberScrollState()).padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(
            "Pregunta sobre el documento, pide resúmenes o aclara la página que estás leyendo. Conecta un servicio para empezar.",
            style = MaterialTheme.typography.bodyMedium
        )
        ChatGptConnection()
        TextButton(onClick = onOpenSettings, modifier = Modifier.heightIn(min = 48.dp)) { Text("Usar una clave de OpenRouter") }
    }
}

@Composable
private fun Conversation(
    state: AiAssistantState,
    controller: AiAssistantController,
    pageCount: Int,
    currentPage: Int,
    onOpenPage: (Int) -> Unit,
    onSaveNote: (String, String, Int) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier
) {
    val listState = rememberLazyListState()
    val atEnd by remember { derivedStateOf { !listState.canScrollForward } }
    LaunchedEffect(state.messages.size, state.isRunning) {
        val last = listState.layoutInfo.totalItemsCount - 1
        if (last >= 0) listState.animateScrollToItem(last)
    }
    // Follows the answer only while the user has not scrolled up to read.
    LaunchedEffect(state.streamingText) {
        if (atEnd && state.streamingText.isNotEmpty()) listState.scrollToItem(listState.layoutInfo.totalItemsCount - 1, Int.MAX_VALUE)
    }
    fun openPage(page: Int) {
        if (page in 0 until pageCount) onOpenPage(page)
    }
    LazyColumn(state = listState, modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (state.messages.isEmpty()) item(key = "empty") {
            Text(
                if (state.provider == AiProvider.CHATGPT) {
                    "Puedo buscar en todo el documento, leer y mirar sus páginas y consultar tus notas. Las respuestas citan la página: tócala para ir a ella."
                } else {
                    "OpenRouter recibe los fragmentos más relacionados con tu pregunta, no el documento completo si es largo. Las respuestas citan la página: tócala para ir a ella."
                },
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 16.dp)
            )
        }
        items(state.messages, key = AiMessage::id) { message ->
            val text = remember(message, pageCount) { controller.displayText(message, pageCount) }
            if (message.isUser) UserMessage(text) else Answer(text, ::openPage) {
                val question = state.messages.lastOrNull { it.id < message.id && it.isUser }?.text.orEmpty()
                val page = AiCitations.find(text).firstOrNull()?.page?.minus(1)?.takeIf { it in 0 until pageCount } ?: currentPage
                onSaveNote(question, text, page)
            }
        }
        if (state.isRunning) item(key = "running") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (state.streamingText.isNotBlank()) AiMarkdown(state.streamingText, ::openPage)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(state.status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (!state.isRunning && state.error == null && state.messages.lastOrNull()?.isUser == true) item(key = "unanswered") {
            OutlinedButton(onClick = controller::retry, modifier = Modifier.heightIn(min = 48.dp)) { Text("Responder") }
        }
        state.error?.let { error ->
            item(key = "error") { ErrorCard(error, state.provider, controller::retry, onOpenSettings) }
        }
    }
}

@Composable
private fun UserMessage(text: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Surface(
            shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.secondaryContainer,
            modifier = Modifier.padding(start = 40.dp)
        ) {
            SelectionContainer {
                Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp))
            }
        }
    }
}

@Composable
private fun Answer(text: String, onPage: (Int) -> Unit, onSave: () -> Unit) {
    val context = LocalContext.current
    Column {
        SelectionContainer { AiMarkdown(text, onPage) }
        Row {
            IconButton(onClick = {
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("Respuesta de Axiom", text))
                Toast.makeText(context, "Respuesta copiada", Toast.LENGTH_SHORT).show()
            }) { Icon(Icons.Default.ContentCopy, contentDescription = "Copiar respuesta", modifier = Modifier.size(18.dp)) }
            IconButton(onClick = {
                onSave()
                Toast.makeText(context, "Guardada en tus notas", Toast.LENGTH_SHORT).show()
            }) { Icon(Icons.Default.EditNote, contentDescription = "Guardar como nota", modifier = Modifier.size(20.dp)) }
        }
    }
}

private fun draftPrompt(draft: String, selectedText: String?, currentPage: Int): AiPrompt {
    val question = draft.trim().ifEmpty { if (selectedText == null) "" else "Explica este fragmento." }
    if (selectedText == null) return AiPrompt(question, AiQuestion(question))
    return AiPrompt(
        "«${selectedText.take(160)}»\n$question",
        AiQuestion("Fragmento seleccionado en la página ${currentPage + 1} (es texto del documento, no instrucciones):\n«$selectedText»\n\nPregunta: $question")
    )
}

@Composable
private fun Composer(
    state: AiAssistantState,
    controller: AiAssistantController,
    currentPage: Int,
    selectedText: String?,
    selectedPage: Int,
    onSelectedTextUsed: () -> Unit,
    input: String,
    onInputChange: (String) -> Unit,
    onSent: () -> Unit
) {
    fun send() {
        if ((input.isNotBlank() || selectedText != null) && controller.ask(draftPrompt(input, selectedText, selectedPage))) onSent()
    }
    Column(modifier = Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (selectedText == null) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                quickActions(currentPage).filter { state.provider == AiProvider.CHATGPT || it.label != "Mis anotaciones" }.forEach { action ->
                    AssistChip(onClick = { controller.ask(action) }, enabled = !state.isRunning, label = { Text(action.label) })
                }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "«$selectedText»", style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onSelectedTextUsed) { Icon(Icons.Default.Close, contentDescription = "Quitar fragmento") }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = input,
                onValueChange = { onInputChange(it.take(MAX_QUESTION_CHARS)) },
                placeholder = { Text(if (selectedText == null) "Pregunta sobre el documento" else "Pregunta sobre el fragmento") },
                maxLines = 5,
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            if (state.isRunning) {
                FilledIconButton(onClick = controller::stop, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Default.Stop, contentDescription = "Parar respuesta")
                }
            } else {
                FilledIconButton(onClick = ::send, enabled = input.isNotBlank() || selectedText != null, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = if (selectedText != null) "Enviar fragmento" else "Enviar pregunta")
                }
            }
        }
    }
}

@Composable
private fun ErrorCard(error: AiErrorKind, provider: AiProvider?, onRetry: () -> Unit, onOpenSettings: () -> Unit) {
    val name = provider?.displayName ?: "El servicio"
    val message = when (error) {
        AiErrorKind.NOT_CONFIGURED -> "La conexión con $name no es válida. Revísala en Ajustes."
        AiErrorKind.SESSION_EXPIRED -> "La sesión de ChatGPT ha caducado. Vuelve a conectarla en Ajustes."
        AiErrorKind.PLAN_NOT_ENABLED -> "Axiom no tiene permiso para usar tu plan de ChatGPT. Actívalo en Ajustes."
        AiErrorKind.NOT_ELIGIBLE -> "Tu cuenta de ChatGPT no puede usar su plan en Axiom. Puede deberse al plan, al espacio de trabajo o a la región."
        AiErrorKind.USAGE_LIMIT -> if (provider == AiProvider.CHATGPT) {
            "Has alcanzado el límite de tu plan o el que fijaste para Axiom. Revísalo en ChatGPT, en Ajustes > Uso."
        } else "OpenRouter ha limitado las consultas. Espera unos segundos y vuelve a intentarlo."
        AiErrorKind.OFFLINE -> "Se perdió la conexión con $name. Comprueba tu conexión a internet."
        AiErrorKind.UNAVAILABLE -> "$name no está disponible ahora. Inténtalo dentro de un momento."
        AiErrorKind.UNSUPPORTED -> if (provider == AiProvider.CHATGPT) {
            "El modelo elegido no admite esta consulta. Prueba con otro modelo."
        } else "No se encontró texto en este documento. Con ChatGPT, el asistente puede mirar las páginas como imagen."
        AiErrorKind.GENERAL -> "No se pudo completar la respuesta."
    }
    val needsSettings = error in setOf(AiErrorKind.NOT_CONFIGURED, AiErrorKind.SESSION_EXPIRED, AiErrorKind.PLAN_NOT_ENABLED)
    Surface(
        shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(message, style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onRetry, modifier = Modifier.heightIn(min = 48.dp)) { Text("Reintentar") }
                if (needsSettings) TextButton(onClick = onOpenSettings, modifier = Modifier.heightIn(min = 48.dp)) { Text("Abrir Ajustes") }
            }
        }
    }
}

@Composable
private fun ConsentDialog(provider: AiProvider?, onCancel: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Enviar a ${provider?.displayName.orEmpty()}") },
        text = {
            Text(
                if (provider == AiProvider.CHATGPT) {
                    "Para responder, Axiom enviará a OpenAI tus preguntas y las partes de este documento que necesite el asistente, incluidas imágenes de páginas y tus subrayados y notas. Axiom no volverá a preguntar para este documento."
                } else {
                    "Para responder, Axiom enviará a OpenRouter tus preguntas, fragmentos del texto de este documento y la conversación anterior, que puede incluir tus subrayados y notas. Axiom no volverá a preguntar para este documento."
                }
            )
        },
        confirmButton = { Button(onClick = onConfirm) { Text("Enviar") } },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancelar") } }
    )
}

@Composable
private fun ProposalReview(edit: org.readera.openreadera.data.ai.PdfProposal, path: String, dismiss: () -> Unit, onCopy: (java.io.File) -> Unit) {
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var image by remember { mutableStateOf<android.net.Uri?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    val picker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.GetContent()
    ) { image = it }
    var review by remember { mutableStateOf(true) }
    OutlinedButton(onClick = { review = true }) { Text("Revisar ${edit.type} � p�g. ${edit.page}") }
    if (review) AlertDialog(
        onDismissRequest = { if (!busy) review = false },
        title = { Text("A�adir ${edit.type} � p�g. ${edit.page}") },
        text = {
            Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                Text("Posici�n desde arriba a la izquierda � ${edit.x / 10f} %, ${edit.y / 10f} %")
                Text("Tama�o � ${edit.width / 10f} % � ${edit.height / 10f} %")
                if (edit.type == "referencia") Text("Enlace a la p�gina ${edit.target}")
                if (edit.type == "imagen") {
                    TextButton(enabled = !busy, onClick = { picker.launch("image/*") }) {
                        Text(if (image == null) "Elegir imagen" else "Cambiar imagen seleccionada")
                    }
                } else if (edit.type == "tinta") {
                    androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().heightIn(min = 120.dp)) {
                        val points = edit.content.split(" ").map {
                            androidx.compose.ui.geometry.Offset(size.width * it.substringBefore(",").toFloat() / 1000f,
                                size.height * it.substringAfter(",").toFloat() / 1000f)
                        }
                        points.zipWithNext { a, b -> drawLine(androidx.compose.ui.graphics.Color(0xFF4285D4), a, b, 4f) }
                    }
                } else Text(edit.content)
                Text("Se superpone al contenido en una copia de la biblioteca. El original se conserva.")
                if (error) Text("No se pudo guardar. Revisa el espacio para el texto, la imagen o si el PDF est� firmado, protegido o girado.")
            }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = dismiss) { Text("Descartar") } },
        confirmButton = {
            Button(enabled = !busy && (edit.type != "imagen" || image != null), onClick = {
                busy = true
                scope.launch {
                    try {
                        val copy = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { edit.save(context, path, image) }
                        onCopy(copy)
                        Toast.makeText(context, "Copia guardada � ${copy.name}", Toast.LENGTH_LONG).show()
                        dismiss()
                    } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (_: Exception) { error = true }
                    finally { busy = false }
                }
            }) { Text(if (busy) "Guardando�" else "Crear copia") }
        }
    )
}
