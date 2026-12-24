package org.readera.openreadera.ui.reader.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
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
    onAddToHistory: () -> Unit,
    estimatedMinutesRemaining: Int = 0,
    isOled: Boolean = false,
    readingAnchorPage: Int? = null,
    onReturnToAnchor: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var showGoToPageDialog by remember { mutableStateOf(false) }
    var showBrightnessSlider by remember { mutableStateOf(false) }

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = if (isOled) Color(0xFF000000) else MaterialTheme.colorScheme.surface,
        tonalElevation = if (isOled) 0.dp else 8.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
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
                    val timeText = if (estimatedMinutesRemaining > 0) " • ~$estimatedMinutesRemaining min restantes" else ""

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = "${displayPage + 1} / $totalPages  ($percent%)$timeText",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.clickable { showGoToPageDialog = true }
                        )

                        if (readingAnchorPage != null && readingAnchorPage != currentPage && onReturnToAnchor != null) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Surface(
                                shape = RoundedCornerShape(12.dp),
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
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = "Volver a pág. ${readingAnchorPage + 1}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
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
                        modifier = Modifier.fillMaxWidth(),
                        track = { sliderState ->
                            val dotCount = (totalPages - 2).coerceIn(0, 100)
                            Box(
                                modifier = Modifier.fillMaxWidth(),
                                contentAlignment = Alignment.Center
                            ) {
                                SliderDefaults.Track(sliderState = sliderState)
                                if (dotCount > 0) {
                                    val activeColor = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.65f)
                                    val inactiveColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                                    Canvas(Modifier.matchParentSize()) {
                                        val range = sliderState.valueRange
                                        val progress = if (range.endInclusive > range.start) {
                                            ((sliderState.value - range.start) / (range.endInclusive - range.start))
                                                .coerceIn(0f, 1f)
                                        } else {
                                            0f
                                        }
                                        val radius = 1.5.dp.toPx()
                                        val edgeInset = 6.dp.toPx()
                                        val trackWidth = (size.width - edgeInset * 2f).coerceAtLeast(0f)
                                        val thumbX = size.width * progress
                                        val thumbGap = 10.dp.toPx()
                                        for (index in 1..dotCount) {
                                            val fraction = index.toFloat() / (dotCount + 1)
                                            val x = edgeInset + trackWidth * fraction
                                            if (kotlin.math.abs(x - thumbX) < thumbGap) continue
                                            drawCircle(
                                                color = if (fraction <= progress) activeColor else inactiveColor,
                                                radius = radius,
                                                center = Offset(x, size.height / 2f)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    )
                }

                IconButton(onClick = onNextPage, enabled = currentPage < totalPages - 1) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = "Página siguiente"
                    )
                }
            }

            // Bottom controls: Brillo, Ir a la página, Orientación, Historial, Bloquear movimiento (PDF) + Temas
            val isPhone = LocalConfiguration.current.screenWidthDp < 600

            if (isPhone) {
                // Mobile: Row 1 - Action Buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { showBrightnessSlider = !showBrightnessSlider }) {
                        Icon(Icons.Default.Brightness6, contentDescription = "Control de brillo")
                    }

                    IconButton(onClick = { showGoToPageDialog = true }) {
                        Icon(Icons.Default.Pin, contentDescription = "Ir a la página")
                    }

                    IconButton(onClick = onToggleOrientation) {
                        Icon(Icons.Default.ScreenRotation, contentDescription = "Orientación de pantalla")
                    }

                    IconButton(onClick = onAddToHistory) {
                        Icon(Icons.Default.History, contentDescription = "Añadir a Leyendo ahora")
                    }

                    if (isPdf) {
                        IconButton(onClick = onToggleMovementLock,
                            modifier = Modifier.semantics {
                                stateDescription = if (movementLocked) "Movimiento bloqueado" else "Movimiento desbloqueado"
                            }) {
                            Icon(
                                imageVector = if (movementLocked) Icons.Default.Lock else Icons.Default.LockOpen,
                                contentDescription = if (movementLocked) "Desbloquear movimiento" else "Bloquear movimiento",
                                tint = if (movementLocked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                // Mobile: Row 2 - Theme Pills
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ReaderThemeChoices(currentTheme, onThemeChange)
                }
            } else {
                // Tablet / Desktop: Single Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { showBrightnessSlider = !showBrightnessSlider }) {
                        Icon(Icons.Default.Brightness6, contentDescription = "Control de brillo")
                    }

                    TextButton(onClick = { showGoToPageDialog = true }) {
                        Icon(Icons.Default.Pin, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Ir a la página")
                    }

                    IconButton(onClick = onToggleOrientation) {
                        Icon(Icons.Default.ScreenRotation, contentDescription = "Orientación de pantalla")
                    }

                    IconButton(onClick = onAddToHistory) {
                        Icon(Icons.Default.History, contentDescription = "Añadir a Leyendo ahora")
                    }

                    if (isPdf) {
                        IconButton(onClick = onToggleMovementLock,
                            modifier = Modifier.semantics {
                                stateDescription = if (movementLocked) "Movimiento bloqueado" else "Movimiento desbloqueado"
                            }) {
                            Icon(
                                imageVector = if (movementLocked) Icons.Default.Lock else Icons.Default.LockOpen,
                                contentDescription = if (movementLocked) "Desbloquear movimiento" else "Bloquear movimiento",
                                tint = if (movementLocked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    ReaderThemeChoices(currentTheme, onThemeChange)
                }
            }
        }
    }

    // Ir a la página Dialog
    if (showGoToPageDialog) {
        var pageText by remember { mutableStateOf((currentPage + 1).toString()) }
        AlertDialog(
            onDismissRequest = { showGoToPageDialog = false },
            title = { Text("Ir a la página", fontWeight = FontWeight.Bold) },
            text = {
                Column {
                    Text("Ingrese un número de página (1 a $totalPages):")
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = pageText,
                        onValueChange = { pageText = it },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showGoToPageDialog = false }) {
                    Text("CANCELAR")
                }
            },
            confirmButton = {
                Button(onClick = {
                    val p = pageText.toIntOrNull()
                    if (p != null && p in 1..totalPages) {
                        onPageChange(p - 1)
                        showGoToPageDialog = false
                    }
                }) {
                    Text("IR")
                }
            }
        )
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
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(color)
                        .border(if (selected) 3.dp else 1.dp,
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
