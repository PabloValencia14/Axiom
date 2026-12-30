package org.readera.openreadera.ui.reader.components

import org.readera.openreadera.ui.stats.formatReadingDuration
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.BorderStroke
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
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
import org.readera.openreadera.engine.OutlineItem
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
    chapters: List<OutlineItem> = emptyList(),
    bookmarkPages: List<Int> = emptyList(),
    notePages: List<Int> = emptyList(),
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

                val barSurfaceColor = if (isOled) Color(0xFF000000) else MaterialTheme.colorScheme.surfaceContainerLow
                val resolvedChapters = remember(chapters, totalPages) {
                    flattenOutlineForScrubber(chapters, totalPages)
                }
                val resolvedBookmarks = remember(bookmarkPages, totalPages) {
                    bookmarkPages.filter { it in 0 until totalPages }.distinct().sorted()
                }
                val resolvedNotes = remember(notePages, totalPages) {
                    notePages.filter { it in 0 until totalPages }.distinct().sorted()
                }

                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    val displayPage = if (isDragging) dragValue.roundToInt() else currentPage
                    val percent = if (totalPages > 0) ((displayPage + 1).toFloat() / totalPages * 100).toInt() else 0
                    val timeText = if (estimatedMinutesRemaining > 0) " • ~${formatReadingDuration(estimatedMinutesRemaining)} restantes" else ""
                    val currentChapter = remember(resolvedChapters, displayPage) {
                        resolvedChapters.lastOrNull { it.page <= displayPage }
                    }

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

                    ExpressiveChapterScrubber(
                        value = if (isDragging) dragValue else currentPage.toFloat(),
                        totalPages = totalPages,
                        isDragging = isDragging,
                        chapters = resolvedChapters,
                        bookmarkPages = resolvedBookmarks,
                        notePages = resolvedNotes,
                        currentChapterTitle = currentChapter?.title,
                        surfaceColor = barSurfaceColor,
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
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (resolvedChapters.isNotEmpty() || resolvedBookmarks.isNotEmpty() || resolvedNotes.isNotEmpty()) {
                        Spacer(Modifier.height(2.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (resolvedChapters.isNotEmpty()) {
                                ScrubberLegendItem(color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f), isTick = true, label = "Capítulos")
                            }
                            if (resolvedBookmarks.isNotEmpty()) {
                                ScrubberLegendItem(color = Color(0xFFFBBF24), isTick = false, label = "Marcador")
                            }
                            if (resolvedNotes.isNotEmpty()) {
                                ScrubberLegendItem(color = Color(0xFF38BDF8), isTick = false, label = "Nota")
                            }
                        }
                    }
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

private fun flattenOutlineForScrubber(items: List<OutlineItem>, totalPages: Int): List<OutlineItem> {
    if (items.isEmpty() || totalPages <= 1) return emptyList()
    val source = if (items.size <= 2 && items.any { it.children.isNotEmpty() }) {
        items.flatMap { listOf(it) + it.children }
    } else {
        items
    }
    return source
        .filter { it.page in 0 until totalPages }
        .sortedBy { it.page }
        .distinctBy { it.page }
}

@Composable
private fun ScrubberLegendItem(color: Color, isTick: Boolean, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (isTick) {
            Box(
                modifier = Modifier
                    .size(width = 2.dp, height = 9.dp)
                    .background(color, CircleShape)
            )
        } else {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .background(color, CircleShape)
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 10.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ExpressiveChapterScrubber(
    value: Float,
    totalPages: Int,
    isDragging: Boolean,
    chapters: List<OutlineItem>,
    bookmarkPages: List<Int>,
    notePages: List<Int>,
    currentChapterTitle: String?,
    surfaceColor: Color,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    val maxPage = maxOf(1, totalPages - 1)
    val fraction = (value / maxPage.toFloat()).coerceIn(0f, 1f)
    val displayPage = value.roundToInt().coerceIn(0, maxOf(0, totalPages - 1))
    val percent = if (totalPages > 0) ((displayPage + 1).toFloat() / totalPages * 100).toInt() else 0

    val primaryColor = MaterialTheme.colorScheme.primary
    val inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val tickColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
    val bookmarkColor = Color(0xFFFBBF24)
    val noteColor = Color(0xFF38BDF8)
    val thumbColor = if (isDragging) MaterialTheme.colorScheme.onSurface else primaryColor
    val endDotColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)

    val thumbWidth by animateDpAsState(
        targetValue = if (isDragging) 4.dp else 5.dp,
        animationSpec = tween(120),
        label = "scrubber_thumb_width"
    )
    val thumbHeight by animateDpAsState(
        targetValue = if (isDragging) 28.dp else 24.dp,
        animationSpec = tween(120),
        label = "scrubber_thumb_height"
    )

    val haptic = LocalHapticFeedback.current
    val chapterPages = remember(chapters) { chapters.map { it.page }.toSet() }
    var lastHapticChapter by remember { mutableIntStateOf(-1) }
    LaunchedEffect(isDragging, displayPage) {
        if (isDragging && displayPage in chapterPages && displayPage != lastHapticChapter) {
            lastHapticChapter = displayPage
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        } else if (!isDragging) {
            lastHapticChapter = -1
        }
    }

    val latestOnValueChange by rememberUpdatedState(onValueChange)
    val latestOnValueChangeFinished by rememberUpdatedState(onValueChangeFinished)
    val density = LocalDensity.current

    BoxWithConstraints(
        modifier = modifier
            .height(34.dp)
            .semantics {
                contentDescription = "Progreso de lectura: página ${displayPage + 1} de $totalPages"
                stateDescription = "$percent%"
            }
            .pointerInput(maxPage, totalPages) {
                if (totalPages <= 1) return@pointerInput
                detectTapGestures { offset ->
                    val target = (offset.x / size.width.toFloat()).coerceIn(0f, 1f) * maxPage
                    latestOnValueChange(target)
                    latestOnValueChangeFinished()
                }
            }
            .pointerInput(maxPage, totalPages) {
                if (totalPages <= 1) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        val target = (offset.x / size.width.toFloat()).coerceIn(0f, 1f) * maxPage
                        latestOnValueChange(target)
                    },
                    onDragEnd = { latestOnValueChangeFinished() },
                    onDragCancel = { latestOnValueChangeFinished() }
                ) { change, _ ->
                    change.consume()
                    val target = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f) * maxPage
                    latestOnValueChange(target)
                }
            },
        contentAlignment = Alignment.Center
    ) {
        val widthPx = with(density) { maxWidth.toPx() }
        val thumbX = widthPx * fraction

        // Floating preview bubble shown while dragging (Style 1)
        AnimatedVisibility(
            visible = isDragging && totalPages > 1,
            enter = fadeIn(tween(100)) + scaleIn(tween(120), initialScale = 0.85f),
            exit = fadeOut(tween(140)) + scaleOut(tween(120), targetScale = 0.9f),
            modifier = Modifier
                .align(Alignment.TopStart)
                .offset {
                    val approxBubbleHalfPx = with(density) { 82.dp.roundToPx() }
                    val minX = 0
                    val maxX = maxOf(0, widthPx.roundToInt() - approxBubbleHalfPx * 2)
                    val bubbleX = (thumbX.roundToInt() - approxBubbleHalfPx).coerceIn(minX, maxX)
                    IntOffset(bubbleX, with(density) { (-54).dp.roundToPx() })
                }
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                tonalElevation = 6.dp,
                shadowElevation = 8.dp,
                border = BorderStroke(1.dp, primaryColor.copy(alpha = 0.45f)),
                modifier = Modifier.widthIn(min = 112.dp, max = 210.dp)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "Pág. ${displayPage + 1} · $percent%",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1
                    )
                    if (!currentChapterTitle.isNullOrBlank()) {
                        Text(
                            text = currentChapterTitle,
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 10.sp,
                            color = primaryColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        Canvas(modifier = Modifier.fillMaxSize()) {
            val trackHeightPx = 10.dp.toPx()
            val trackCorner = CornerRadius(trackHeightPx / 2f, trackHeightPx / 2f)
            val centerY = size.height / 2f + 3.dp.toPx()
            val trackTop = centerY - trackHeightPx / 2f
            val gapPx = 5.dp.toPx()
            val thumbWPx = thumbWidth.toPx()
            val thumbHPx = thumbHeight.toPx()
            val activeEnd = (size.width * fraction - thumbWPx / 2f - gapPx).coerceAtLeast(0f)
            val inactiveStart = (size.width * fraction + thumbWPx / 2f + gapPx).coerceAtMost(size.width)

            // Active track segment
            if (activeEnd > 0f) {
                drawRoundRect(
                    color = primaryColor,
                    topLeft = Offset(0f, trackTop),
                    size = Size(activeEnd, trackHeightPx),
                    cornerRadius = trackCorner
                )
            }

            // Inactive track segment
            if (inactiveStart < size.width) {
                drawRoundRect(
                    color = inactiveTrackColor,
                    topLeft = Offset(inactiveStart, trackTop),
                    size = Size(size.width - inactiveStart, trackHeightPx),
                    cornerRadius = trackCorner
                )
                // Expressive end-stop dot
                if (fraction < 0.98f) {
                    drawCircle(
                        color = endDotColor,
                        radius = 2.dp.toPx(),
                        center = Offset(size.width - 5.dp.toPx(), centerY)
                    )
                }
            }

            // Chapter ticks (Option 2)
            val tickWidthPx = 2.dp.toPx()
            val tickHeightPx = 16.dp.toPx()
            chapters.forEach { chapter ->
                val f = (chapter.page.toFloat() / maxPage.toFloat()).coerceIn(0f, 1f)
                val x = size.width * f
                if (kotlin.math.abs(x - size.width * fraction) > thumbWPx + gapPx) {
                    drawRoundRect(
                        color = tickColor,
                        topLeft = Offset(x - tickWidthPx / 2f, centerY - tickHeightPx / 2f),
                        size = Size(tickWidthPx, tickHeightPx),
                        cornerRadius = CornerRadius(tickWidthPx / 2f, tickWidthPx / 2f)
                    )
                }
            }

            // Bookmark & Note marker dots above the track (Option 2)
            val dotRadius = 3.dp.toPx()
            val dotY = trackTop - 5.dp.toPx()
            bookmarkPages.forEach { page ->
                val x = (size.width * (page.toFloat() / maxPage.toFloat())).coerceIn(dotRadius, size.width - dotRadius)
                drawCircle(color = surfaceColor, radius = dotRadius + 1.5.dp.toPx(), center = Offset(x, dotY))
                drawCircle(color = bookmarkColor, radius = dotRadius, center = Offset(x, dotY))
            }
            notePages.forEach { page ->
                val x = (size.width * (page.toFloat() / maxPage.toFloat())).coerceIn(dotRadius, size.width - dotRadius)
                drawCircle(color = surfaceColor, radius = dotRadius + 1.5.dp.toPx(), center = Offset(x, dotY))
                drawCircle(color = noteColor, radius = dotRadius, center = Offset(x, dotY))
            }

            // Expressive vertical pill thumb
            val thumbCenterX = (size.width * fraction).coerceIn(thumbWPx / 2f, size.width - thumbWPx / 2f)
            if (isDragging) {
                drawRoundRect(
                    color = primaryColor.copy(alpha = 0.22f),
                    topLeft = Offset(thumbCenterX - thumbWPx / 2f - 4.dp.toPx(), centerY - thumbHPx / 2f - 3.dp.toPx()),
                    size = Size(thumbWPx + 8.dp.toPx(), thumbHPx + 6.dp.toPx()),
                    cornerRadius = CornerRadius(thumbWPx + 4.dp.toPx(), thumbWPx + 4.dp.toPx())
                )
            }
            drawRoundRect(
                color = thumbColor,
                topLeft = Offset(thumbCenterX - thumbWPx / 2f, centerY - thumbHPx / 2f),
                size = Size(thumbWPx, thumbHPx),
                cornerRadius = CornerRadius(thumbWPx / 2f, thumbWPx / 2f)
            )
            if (isDragging) {
                drawRoundRect(
                    color = primaryColor,
                    topLeft = Offset(thumbCenterX - thumbWPx / 2f, centerY - thumbHPx / 2f),
                    size = Size(thumbWPx, thumbHPx),
                    cornerRadius = CornerRadius(thumbWPx / 2f, thumbWPx / 2f),
                    style = Stroke(width = 1.dp.toPx())
                )
            }
        }
    }
}
