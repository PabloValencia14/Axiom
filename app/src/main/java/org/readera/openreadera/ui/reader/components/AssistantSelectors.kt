package org.readera.openreadera.ui.reader.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.res.vectorResource
import org.readera.openreadera.R
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.readera.openreadera.data.ai.AiProvider
import org.readera.openreadera.data.ai.ChatGptModel
import org.readera.openreadera.ui.reader.AiAssistantController
import org.readera.openreadera.ui.reader.AiAssistantState

private const val FREE_ROUTER = "openrouter/free"

private data class ModelRow(val model: ChatGptModel?) {
    val id = model?.slug ?: FREE_ROUTER
    val name = model?.displayName ?: "OpenRouter · Gratis"
    val provider = if (model == null) AiProvider.OPENROUTER else AiProvider.CHATGPT
}

private val AiProvider.symbol: ImageVector
    @Composable get() = if (this == AiProvider.CHATGPT) ImageVector.vectorResource(R.drawable.ic_chatgpt) else Icons.Default.AltRoute

@Composable
internal fun AssistantSelectors(state: AiAssistantState, controller: AiAssistantController, modifier: Modifier) {
    val provider = state.provider ?: return
    val model = state.model.takeIf { provider == AiProvider.CHATGPT }
    val effort = model?.let { it.effort ?: it.defaultEffort }
    var showModels by remember { mutableStateOf(false) }
    var showEffort by remember(model?.slug) { mutableStateOf(false) }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f, fill = false)) {
            SelectorButton(model?.displayName ?: provider.displayName, provider.symbol, "Elegir modelo", !state.isRunning) {
                showModels = true
            }
            if (showModels) ModelMenu(state, controller) { showModels = false }
        }
        if (model != null) {
            Box {
                SelectorButton(
                    effortLabel(effort), if (model.fast) Icons.Default.Bolt else Icons.Default.Speed,
                    "Elegir esfuerzo", !state.isRunning
                ) { showEffort = true }
                if (showEffort) EffortMenu(model, controller) { showEffort = false }
            }
        }
    }
}

@Composable
private fun SelectorButton(label: String, icon: ImageVector, description: String, enabled: Boolean, click: () -> Unit) {
    TextButton(onClick = click, enabled = enabled, contentPadding = PaddingValues(horizontal = 8.dp)) {
        Icon(icon, contentDescription = description, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(5.dp))
        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        Icon(Icons.Default.ArrowDropDown, contentDescription = null, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun ModelMenu(state: AiAssistantState, controller: AiAssistantController, close: () -> Unit) {
    val rows = remember(state.models, state.providers) {
        buildList {
            state.models.forEach { add(ModelRow(it)) }
            if (AiProvider.OPENROUTER in state.providers) add(ModelRow(null))
        }
    }
    val current = if (state.provider == AiProvider.OPENROUTER) FREE_ROUTER else state.model?.slug
    var category by remember { mutableStateOf(state.provider.takeUnless { current in state.favorites }) }
    var query by remember { mutableStateOf("") }
    val filtered = rows.filter { row ->
        val matches = if (category == null) row.id in state.favorites else row.provider == category
        matches && (row.name.contains(query.trim(), true) || row.id.contains(query.trim(), true))
    }
    fun choose(row: ModelRow) {
        if (row.model == null) controller.selectProvider(AiProvider.OPENROUTER)
        else controller.selectModel(row.model)
        close()
    }
    val colors = MaterialTheme.colorScheme
    val focus = remember { FocusRequester() }
    val keyboard = LocalConfiguration.current.keyboard == android.content.res.Configuration.KEYBOARD_QWERTY
    val scroll = rememberScrollState()
    LaunchedEffect(query, category) { scroll.scrollTo(0) }
    DropdownMenu(
        expanded = true, onDismissRequest = close,
        shape = MaterialTheme.shapes.large,
        containerColor = colors.surfaceContainer,
        modifier = Modifier.width(368.dp).onPreviewKeyEvent { event ->
            val number = event.nativeKeyEvent.keyCode - android.view.KeyEvent.KEYCODE_1
            if (event.type == KeyEventType.KeyDown && event.isCtrlPressed && number in 0..8 && number in filtered.indices) {
                choose(filtered[number])
                true
            } else false
        }
    ) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            Column(Modifier.width(50.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                CategoryButton(Icons.Default.Star, "Favoritos", category == null) { category = null }
                HorizontalDivider(Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
                state.providers.forEach { provider ->
                    CategoryButton(provider.symbol, provider.displayName, category == provider) { category = provider }
                }
            }
            VerticalDivider()
            Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                Row(Modifier.height(46.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Search, null, Modifier.size(20.dp), tint = colors.onSurfaceVariant)
                    BasicTextField(
                        value = query, onValueChange = { query = it.take(100) },
                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp).focusRequester(focus),
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface),
                        cursorBrush = SolidColor(colors.primary),
                        decorationBox = { input ->
                            if (query.isEmpty()) Text("Buscar modelos…", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                            input()
                        }
                    )
                    if (keyboard) LaunchedEffect(Unit) { focus.requestFocus() }
                    if (query.isNotEmpty()) IconButton(onClick = { query = "" }) {
                        Icon(Icons.Default.Close, "Borrar búsqueda", Modifier.size(18.dp))
                    }
                }
                HorizontalDivider()
                Column(Modifier.fillMaxWidth().height(286.dp).verticalScroll(scroll).padding(vertical = 5.dp)) {
                    filtered.forEachIndexed { index, row ->
                        val active = current == row.id
                        val favorite = row.id in state.favorites
                        val background = if (active) colors.secondaryContainer else colors.surfaceContainer
                        Row(
                            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).background(background)
                                .semantics { selected = active }.clickable(role = Role.RadioButton) { choose(row) }
                                .padding(start = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(row.provider.symbol, null, Modifier.size(17.dp))
                            Text(row.name, modifier = Modifier.weight(1f).padding(horizontal = 7.dp),
                                style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (active) Icon(Icons.Default.Check, "Seleccionado", Modifier.size(17.dp), tint = colors.primary)
                            IconButton(onClick = { controller.toggleFavorite(row.id) }) {
                                Icon(
                                    if (favorite) Icons.Default.Star else Icons.Default.StarBorder,
                                    if (favorite) "Quitar ${row.name} de favoritos" else "Añadir ${row.name} a favoritos",
                                    Modifier.size(18.dp), tint = if (favorite) colors.primary else colors.outline
                                )
                            }
                            if (keyboard && index < 9) {
                                Text("Ctrl+${index + 1}", style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.background(colors.surfaceContainerHighest, MaterialTheme.shapes.extraSmall).padding(4.dp))
                            }
                        }
                    }
                    if (filtered.isEmpty()) {
                        val empty = when {
                            query.isNotBlank() -> "Sin coincidencias"
                            category == null -> "Marca un modelo con la estrella para guardarlo aquí."
                            else -> "Catálogo sin cargar"
                        }
                        Text(empty, Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium)
                        if (category == AiProvider.CHATGPT && state.models.isEmpty()) {
                            TextButton(onClick = controller::refreshProviders) { Text("Volver a cargar") }
                        }
                    }
                }
            }
        }
        HorizontalDivider()
        Text("${category?.displayName ?: "Favoritos"} · ${filtered.size} ${if (filtered.size == 1) "modelo" else "modelos"}",
            Modifier.padding(start = 14.dp, top = 9.dp, bottom = 2.dp),
            color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun CategoryButton(icon: ImageVector, label: String, active: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    IconButton(onClick = onClick, modifier = Modifier.semantics { selected = active }) {
        Box(Modifier.size(36.dp).background(if (active) colors.secondaryContainer else colors.surfaceContainer, CircleShape),
            contentAlignment = Alignment.Center) {
            Icon(icon, label, Modifier.size(21.dp), tint = if (active) colors.onSecondaryContainer else colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun EffortMenu(model: ChatGptModel, controller: AiAssistantController, close: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val level = model.effort ?: model.defaultEffort
    DropdownMenu(
        expanded = true, onDismissRequest = close, modifier = Modifier.width(276.dp),
        shape = MaterialTheme.shapes.large, containerColor = colors.surfaceContainer
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Razonamiento", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant)
                if (model.efforts.isNotEmpty()) {
                    IconButton(onClick = { controller.setReasoning(null, model.fast) }, enabled = model.effort != null) {
                        Icon(Icons.Default.RestartAlt, "Restablecer esfuerzo", Modifier.size(19.dp))
                    }
                }
            }
            Text(effortLabel(level), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.CenterHorizontally))
            if (model.efforts.isNotEmpty()) {
                ReasoningSlider(model.efforts, level ?: model.efforts.first(), model.defaultEffort, model.fast) {
                    controller.setReasoning(it, model.fast)
                }
            } else {
                Text("El modelo gestiona el esfuerzo automáticamente.", style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant, modifier = Modifier.padding(vertical = 8.dp))
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Text("Nivel de servicio", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
            ServiceRow("Estándar", "Predeterminado", !model.fast) { controller.setReasoning(model.effort, false) }
            if (model.fastTier != null) {
                ServiceRow("Rápido", "Consume más cuota", model.fast) { controller.setReasoning(model.effort, true) }
            }
        }
    }
}

@Composable
private fun ServiceRow(title: String, detail: String, active: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(selected = active, onClick = onClick, shape = MaterialTheme.shapes.small,
        color = if (active) colors.secondaryContainer else colors.surfaceContainer) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyMedium)
                Text(detail, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            }
            if (active) Icon(Icons.Default.Check, "Seleccionado", Modifier.size(18.dp))
        }
    }
}
