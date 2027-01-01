package org.readera.openreadera.ui.reader.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import org.readera.openreadera.engine.OutlineItem
import org.readera.openreadera.tts.chapterLimits

private val ADVANCED_VOICES = listOf(
    "Serena" to "Serena",
    "Vivian" to "Vivian",
    "Aiden" to "Aiden",
    "Ryan" to "Ryan",
    "Dylan" to "Dylan",
    "Eric" to "Eric",
    "Sohee" to "Sohee",
    "Ono_Anna" to "Anna",
    "Uncle_Fu" to "Uncle Fu"
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NarrationDialog(
    page: Int,
    total: Int,
    outline: List<OutlineItem>,
    selection: Boolean,
    existing: org.readera.openreadera.tts.ExistingReading?,
    resumeExisting: (org.readera.openreadera.tts.ExistingReading) -> Unit,
    elevenStart: (Int) -> Unit,
    dismiss: () -> Unit,
    start: (Int, String?, String?, Float) -> Unit
) {
    val context = LocalContext.current
    val configured = remember { runCatching { context.assets.open("narrator.pem").close() }.isSuccess }
    val prefs = remember { context.getSharedPreferences("narration_ui", 0) }
    var eleven by remember { mutableStateOf(prefs.getBoolean("eleven", false)) }
    var reuse by remember(existing) { mutableStateOf(existing != null) }
    var direct by remember { mutableStateOf(true) }
    var voice by remember { mutableStateOf(prefs.getString("eleven_voice", "").orEmpty()) }
    var pitch by remember { mutableFloatStateOf(prefs.getFloat("eleven_pitch", 1f)) }
    val readerPrefs = (context.applicationContext as org.readera.openreadera.OpenReadEraApplication).preferences
    var rate by remember { mutableFloatStateOf(readerPrefs.ttsSpeechRate.value) }
    var choices by remember { mutableStateOf<List<android.speech.tts.Voice>?>(null) }
    LaunchedEffect(eleven, direct, reuse) {
        if (eleven && direct && !reuse) {
            choices = null
            choices = try {
                org.readera.openreadera.tts.ElevenSpeech(context).use { it.voices() }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { emptyList() }
            if (choices.orEmpty().none { it.name == voice }) voice = ""
        }
    }
    var advanced by remember { mutableStateOf(false) }
    var speaker by remember { mutableStateOf("Serena") }
    var end by remember(page) { mutableStateOf((page + 1).toString()) }
    val chapters = remember(outline, page, total) { chapterLimits(outline, total).filter { it.second >= page } }
    val firstChapterEnd = chapters.minOfOrNull { it.second }
    val parsedEnd = end.toIntOrNull()
    val valid = parsedEnd != null && parsedEnd in (page + 1)..total
    val pageCount = if (valid) parsedEnd!! - page else 0

    Dialog(
        onDismissRequest = dismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .widthIn(max = 520.dp)
                .heightIn(max = 680.dp),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            tonalElevation = 4.dp,
            shadowElevation = 12.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.50f))
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                // Header
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(44.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.VolumeUp,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Leer en voz alta",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (selection) "Texto seleccionado" else "Desde la página ${page + 1} de $total",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                LazyColumn(
                    modifier = Modifier.weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Section 1: Engine selection
                    item {
                            Text(
                                text = "Motor de voz",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                EngineOptionCard(
                                    title = "Local · Phonon",
                                    subtitle = "Sin conexión · Al instante",
                                    icon = Icons.Default.PhoneAndroid,
                                    selected = !advanced && !eleven,
                                    onClick = { advanced = false; eleven = false },
                                    modifier = Modifier.weight(1f)
                                )
                                if (configured) EngineOptionCard(
                                    title = "Portátil · Qwen3",
                                    subtitle = "Más expresiva · Tailscale",
                                    icon = Icons.Default.Computer,
                                    selected = advanced,
                                    onClick = { advanced = true; eleven = false },
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            Spacer(Modifier.height(8.dp))
                            EngineOptionCard(
                                title = "ElevenReader",
                                subtitle = "Narrar aquí con la voz de ElevenReader",
                                icon = Icons.Default.MenuBook,
                                selected = eleven,
                                onClick = { eleven = true; advanced = false },
                                modifier = Modifier.fillMaxWidth()
                            )
                            if (eleven && existing != null) {
                                FilterChip(reuse, { reuse = !reuse }, { Text("Continuar en ElevenReader · ${existing.title}") })
                                if (reuse) Text("Se usará el audio existente desde la posición guardada. Seguimiento aproximado. Desmarca para elegir otro tramo.",
                                    style = MaterialTheme.typography.bodySmall)
                            }
                            if (eleven && !reuse) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilterChip(direct, { direct = true }, { Text("En Axiom") })
                                    FilterChip(!direct, { direct = false }, { Text("Importar") })
                                }
                                if (direct) {
                                    Text(when {
                                        choices == null -> "Consultando voces…"
                                        choices.isNullOrEmpty() -> "Motor no disponible. Abre ElevenReader e inicia sesión o elige Importar."
                                        else -> "Se enviará el texto al motor de ElevenReader. La lectura continúa aquí."
                                    }, style = MaterialTheme.typography.bodySmall)
                                    if (!choices.isNullOrEmpty()) {
                                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            choices.orEmpty().forEachIndexed { index, item ->
                                                FilterChip(voice == item.name || (voice.isEmpty() && index == 0),
                                                    { voice = item.name }, { Text(if (choices?.size == 1) "Voz de ElevenReader" else "Voz ${index+1} · ${item.locale.displayLanguage}") })
                                            }
                                        }
                                        Text("Velocidad · %.2f×".format(rate), style = MaterialTheme.typography.labelLarge)
                                        Slider(value = rate, onValueChange = { rate = it }, valueRange = .5f..2f, steps = 29)
                                        Text("Tono · %.2f×".format(pitch), style = MaterialTheme.typography.labelLarge)
                                        Slider(value = pitch, onValueChange = { pitch = it }, valueRange = .75f..1.25f, steps = 9)
                                        Text("Axiom ajusta el audio. Para otras voces del catálogo, usa Importar.",
                                            style = MaterialTheme.typography.bodySmall)
                                    }
                                } else {
                                    Text("Se creará una copia en ElevenReader. Toca el documento allí para reproducirlo.",
                                        style = MaterialTheme.typography.bodySmall)
                                    ElevenAccessButton()
                                }
                            }
                            AnimatedVisibility(visible = advanced) {
                                Column(
                                    modifier = Modifier.padding(top = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "Voz del narrador",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        ADVANCED_VOICES.forEach { (id, label) ->
                                            val isSelected = speaker == id
                                            FilterChip(
                                                selected = isSelected,
                                                onClick = { speaker = id },
                                                label = { Text(label) },
                                                leadingIcon = if (isSelected) {
                                                    {
                                                        Icon(
                                                            imageVector = Icons.Default.Check,
                                                            contentDescription = null,
                                                            modifier = Modifier.size(16.dp)
                                                        )
                                                    }
                                                } else null
                                            )
                                        }
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Info,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Text(
                                                text = "Mantén el portátil encendido. La primera frase tarda ~1 min; al detener la lectura se libera la GPU.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }

                    if (!selection && !(eleven && reuse)) {
                    // Section 2: Reading range
                    item {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Hasta dónde leer",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                            if (valid) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.secondaryContainer
                                ) {
                                    Text(
                                        text = if (pageCount == 1) "1 página" else "$pageCount páginas",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            FilterChip(
                                selected = parsedEnd == page + 1,
                                onClick = { end = (page + 1).toString() },
                                label = { Text("Esta página") }
                            )
                            if (firstChapterEnd != null && firstChapterEnd > page) {
                                FilterChip(
                                    selected = parsedEnd == firstChapterEnd + 1,
                                    onClick = { end = (firstChapterEnd + 1).toString() },
                                    label = { Text("Fin de capítulo") }
                                )
                            }
                            FilterChip(
                                selected = parsedEnd == total,
                                onClick = { end = total.toString() },
                                label = { Text("Todo el libro") }
                            )
                        }

                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedTextField(
                            value = end,
                            onValueChange = { end = it.filter(Char::isDigit).take(8) },
                            singleLine = true,
                            isError = !valid,
                            label = { Text("Última página incluida") },
                            supportingText = {
                                Text(
                                    if (valid) "Se leerá de la página ${page + 1} a la $parsedEnd"
                                    else "Introduce un número entre ${page + 1} y $total"
                                )
                            },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    if (chapters.isNotEmpty()) {
                        item {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.MenuBook,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "O elige un capítulo final",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        items(chapters) { (title, last) ->
                            val isSelected = parsedEnd == last + 1
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                                else MaterialTheme.colorScheme.surfaceContainerHigh,
                                border = if (isSelected) BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)) else null,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { end = (last + 1).toString() }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = "Pág. ${last + 1}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    if (isSelected) {
                                        Icon(
                                            imageVector = Icons.Default.Check,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                }
                Spacer(modifier = Modifier.height(16.dp))

                // Footer actions
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = dismiss) {
                        Text("Cancelar")
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        enabled = valid && (!eleven || reuse || !direct || !choices.isNullOrEmpty()),
                        onClick = {
                            prefs.edit().putBoolean("eleven", eleven).apply()
                            if (eleven && reuse && existing != null) resumeExisting(existing)
                            else if (eleven && !direct) elevenStart(parsedEnd!! - 1)
                            else {
                                if (eleven) {
                                    prefs.edit().putString("eleven_voice", voice).putFloat("eleven_pitch", pitch).apply()
                                    readerPrefs.updateTtsSpeechRate(rate)
                                }
                                start(parsedEnd!! - 1, if (advanced) speaker else null, if (eleven) voice else null, pitch)
                            }
                        },
                        shape = RoundedCornerShape(20.dp),
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (eleven && reuse) "Continuar" else if (eleven && !direct) "Abrir" else "Empezar")
                    }
                }
            }
        }
    }
}

@Composable
private fun EngineOptionCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
        else MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
        ),
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
                if (selected) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2
            )
        }
    }
}
