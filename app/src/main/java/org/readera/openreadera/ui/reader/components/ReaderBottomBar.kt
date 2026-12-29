package org.readera.openreadera.ui.reader.components

import org.readera.openreadera.ui.stats.formatReadingDuration
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.BorderStroke
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlin.math.roundToInt
import org.readera.openreadera.data.model.ReaderColorTheme
import org.readera.openreadera.ui.theme.NightBackground
import org.readera.openreadera.ui.theme.OledBackground
import org.readera.openreadera.ui.theme.SepiaBackground

@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun ReaderBottomBar(
    currentPage: Int,
    totalPages: Int,
    currentTheme: ReaderColorTheme,
    fontSize: Int,
    brightness: Float,
    isPdf: Boolean,
    movementLocked: Boolean,
    onPageChange: (Int) -> Unit,
    onNextPage: () -> Unit,
    onPreviousPage: () -> Unit,
    onThemeChange: (ReaderColorTheme) -> Unit,
    onFontSizeChange: (Int) -> Unit,
    onBrightnessChange: (Float) -> Unit,
    onToggleOrientation: () -> Unit,
    onToggleMovementLock: () -> Unit,
    estimatedMinutesRemaining: Int = 0,
    isOled: Boolean = false,
    readingAnchorPage: Int? = null,
    onReturnToAnchor: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var pageInput by remember { mutableStateOf<String?>(null) }
    pageInput?.let { input ->
        val target = input.toIntOrNull()?.takeIf { it in 1..totalPages }
        AlertDialog(
            onDismissRequest = { pageInput = null },
            title = { Text("Ir a la página") },
            text = {
                OutlinedTextField(
                    value = input,
                    onValueChange = { if (it.length <= 9 && it.all(Char::isDigit)) pageInput = it },
                    singleLine = true,
                    label = { Text("Página (1–$totalPages)") },
                    isError = input.isNotEmpty() && target == null,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = androidx.compose.ui.text.input.KeyboardType.Number
                    )
                )
            },
            confirmButton = {
                TextButton(enabled = target != null, onClick = {
                    target?.let { onPageChange(it - 1) }
                    pageInput = null
                }) { Text("Ir") }
            },
            dismissButton = { TextButton(onClick = { pageInput = null }) { Text("Cancelar") } }
        )
    }
    var showBrightnessSlider by remember { mutableStateOf(false) }

    Surface(
        modifier = modifier.navigationBarsPadding().widthIn(max = 840.dp).fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 8.dp),
        shape = MaterialTheme.shapes.large,
        color = if (isOled) Color(0xFF000000) else MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = if (isOled) 0.dp else 2.dp,
        shadowElevation = if (isOled) 0.dp else 8.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            // Brightness slider popover
            if (showBrightnessSlider) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.BrightnessLow, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Slider(
                        value = brightness,
                        onValueChange = onBrightnessChange,
                        valueRange = 0.1f..1.0f,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Icon(Icons.Default.BrightnessHigh, contentDescription = null, modifier = Modifier.size(20.dp))
                    IconButton(onClick = { onBrightnessChange(-1f) }, enabled = brightness >= 0f) {
                        Icon(Icons.Default.BrightnessAuto, contentDescription = "Usar el brillo del sistema")
                    }
                }
            }


            HorizontalDivider(
                modifier = Modifier.padding(vertical = 4.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
            )

            // Page seek slider & navigation buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onPreviousPage, enabled = currentPage > 0) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Página anterior"
                    )
                }

                var isDragging by remember { mutableStateOf(false) }
                var dragValue by remember { mutableFloatStateOf(currentPage.toFloat()) }
                var lastDispatchedPage by remember { mutableIntStateOf(currentPage) }

                val dragPage by remember(totalPages) {
                    derivedStateOf { dragValue.roundToInt().coerceIn(0, maxOf(0, totalPages - 1)) }
                }

                LaunchedEffect(isDragging) {
                    if (isDragging) {
                        snapshotFlow { dragPage }
                            .distinctUntilChanged()
                            .conflate()
                            .collect { targetPage ->
                                if (targetPage != lastDispatchedPage) {
                                    delay(40)
                                    val latestPage = dragValue.roundToInt()
                                        .coerceIn(0, maxOf(0, totalPages - 1))
                                    if (latestPage != lastDispatchedPage) {
                                        lastDispatchedPage = latestPage
                                        onPageChange(latestPage)
                                    }
                                }
                            }
                    }
                }

                LaunchedEffect(currentPage) {
                    if (!isDragging) {
                        dragValue = currentPage.toFloat()
                        lastDispatchedPage = currentPage
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    val displayPage = if (isDragging) dragValue.roundToInt() else currentPage
                    val percent = if (totalPages > 0) ((displayPage + 1).toFloat() / totalPages * 100).toInt() else 0
                    val timeText = if (estimatedMinutesRemaining > 0) " • ~${formatReadingDuration(estimatedMinutesRemaining)} restantes" else ""

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Text(
                            modifier = Modifier.clickable(enabled = totalPages > 0, onClickLabel = "Ir a la página") {
                                pageInput = ""
                            }.minimumInteractiveComponentSize(),
                            text = "${displayPage + 1} / $totalPages  ($percent%)$timeText",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )

                        if (readingAnchorPage != null && readingAnchorPage != currentPage && onReturnToAnchor != null) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.clickable { onReturnToAnchor() }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.BookmarkBorder,
                                        contentDescription = null,
                                        modifier = Modifier.size(12.dp),
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = "Volver a pág. ${readingAnchorPage + 1}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                            }
                        }
                    }

                    Slider(
                        value = if (isDragging) dragValue else currentPage.toFloat(),
                        onValueChange = {
                            isDragging = true
                            dragValue = it
                        },
                        onValueChangeFinished = {
                            val finalPage = dragValue.roundToInt().coerceIn(0, maxOf(0, totalPages - 1))
                            isDragging = false
                            if (finalPage != lastDispatchedPage) {
                                lastDispatchedPage = finalPage
                                onPageChange(finalPage)
                            }
                        },
                        valueRange = 0f..maxOf(1, totalPages - 1).toFloat(),
                        steps = 0,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                IconButton(onClick = onNextPage, enabled = currentPage < totalPages - 1) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = "Página siguiente"
                    )
                }
            }

            // Bottom controls: Brillo, orientación y bloqueo de movimiento (PDF) + temas
            val isPhone = LocalConfiguration.current.screenWidthDp < 600

            if (isPhone) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ReaderActionGroup(
                        isOled = isOled,
                        isPdf = isPdf,
                        movementLocked = movementLocked,
                        onToggleBrightness = { showBrightnessSlider = !showBrightnessSlider },
                        onToggleOrientation = onToggleOrientation,
                        onToggleMovementLock = onToggleMovementLock
                    )
                }
                Spacer(Modifier.height(4.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    ReaderThemeGroup(currentTheme, onThemeChange, isOled)
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ReaderActionGroup(
                        isOled = isOled,
                        isPdf = isPdf,
                        movementLocked = movementLocked,
                        onToggleBrightness = { showBrightnessSlider = !showBrightnessSlider },
                        onToggleOrientation = onToggleOrientation,
                        onToggleMovementLock = onToggleMovementLock
                    )
                    Spacer(Modifier.width(8.dp))
                    ReaderThemeGroup(currentTheme, onThemeChange, isOled)
                }
            }
        }
    }


}

@Composable
private fun ReaderActionGroup(
    isOled: Boolean,
    isPdf: Boolean,
    movementLocked: Boolean,
    onToggleBrightness: () -> Unit,
    onToggleOrientation: () -> Unit,
    onToggleMovementLock: () -> Unit
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = if (isOled) Color.Black else MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = if (isOled) 0.dp else 1.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onToggleBrightness) {
                Icon(Icons.Default.Brightness6, contentDescription = "Control de brillo")
            }
            IconButton(onClick = onToggleOrientation) {
                Icon(Icons.Default.ScreenRotation, contentDescription = "Orientación de pantalla")
            }
            if (isPdf) IconButton(
                onClick = onToggleMovementLock,
                modifier = Modifier.semantics {
                    stateDescription = if (movementLocked) "Movimiento bloqueado" else "Movimiento desbloqueado"
                }
            ) {
                Icon(
                    imageVector = if (movementLocked) Icons.Default.Lock else Icons.Default.LockOpen,
                    contentDescription = if (movementLocked) "Desbloquear movimiento" else "Bloquear movimiento",
                    tint = if (movementLocked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
private fun ReaderThemeGroup(currentTheme: ReaderColorTheme, onThemeChange: (ReaderColorTheme) -> Unit, isOled: Boolean) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = if (isOled) Color.Black else MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = if (isOled) 0.dp else 1.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
    ) {
        ReaderThemeChoices(currentTheme, onThemeChange)
    }
}

@Composable
internal fun ReaderThemeChoices(currentTheme: ReaderColorTheme, onThemeChange: (ReaderColorTheme) -> Unit) {
    Row(
        modifier = Modifier.selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (theme in ReaderColorTheme.entries) {
            val selected = currentTheme == theme
            val selectedRing = animateDpAsState(if (selected) 3.dp else 1.dp, label = "reader_theme_ring")
            val swatchSize = animateDpAsState(if (selected) 32.dp else 28.dp, label = "reader_theme_size")
            val label = when (theme) {
                ReaderColorTheme.SYSTEM -> "Tema del sistema"
                ReaderColorTheme.DAY -> "Tema claro"
                ReaderColorTheme.SEPIA -> "Tema sepia"
                ReaderColorTheme.NIGHT -> "Tema nocturno"
                ReaderColorTheme.OLED -> "Tema OLED"
            }
            val color = when (theme) {
                ReaderColorTheme.SYSTEM -> MaterialTheme.colorScheme.surfaceVariant
                ReaderColorTheme.DAY -> Color.White
                ReaderColorTheme.SEPIA -> SepiaBackground
                ReaderColorTheme.NIGHT -> NightBackground
                ReaderColorTheme.OLED -> OledBackground
            }
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .selectable(selected = selected, role = Role.RadioButton, onClick = { onThemeChange(theme) })
                    .semantics { contentDescription = label },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(swatchSize.value)
                        .clip(CircleShape)
                        .background(color)
                        .border(selectedRing.value,
                            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                            CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    if (theme == ReaderColorTheme.SYSTEM) {
                        Icon(Icons.Default.BrightnessAuto, contentDescription = null, modifier = Modifier.size(18.dp))
                    } else if (selected) {
                        Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp),
                            tint = if (theme == ReaderColorTheme.DAY || theme == ReaderColorTheme.SEPIA)
                                Color.Black else Color.White)
                    }
                }
            }
        }
    }
}
