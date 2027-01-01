package org.readera.openreadera.ui.reader.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import org.readera.openreadera.data.model.DockEdge
import org.readera.openreadera.data.model.DockSnapMath
import org.readera.openreadera.data.model.ReaderColorTheme
import org.readera.openreadera.data.model.ReaderLayoutConfig
import org.readera.openreadera.data.model.ReaderModuleId
import org.readera.openreadera.engine.OutlineItem
import org.readera.openreadera.ui.theme.NightBackground
import org.readera.openreadera.ui.theme.OledBackground
import org.readera.openreadera.ui.theme.SepiaBackground
import kotlin.math.roundToInt

/** Callbacks shared across all modular reader bubbles. */
data class ModularReaderCallbacks(
    val onBack: () -> Unit,
    val onOpenAssistant: () -> Unit,
    val onOpenSearch: () -> Unit,
    val onOpenSettings: () -> Unit,
    val onToggleBookmark: () -> Unit,
    val onOpenToc: () -> Unit,
    val onReadAloud: (() -> Unit)?,
    val onOpenModulesSheet: () -> Unit,
    val onOpenMore: () -> Unit,
    val onPageChange: (Int) -> Unit,
    val onPreviousPage: () -> Unit,
    val onNextPage: () -> Unit,
    val onThemeChange: (ReaderColorTheme) -> Unit,
    val onToggleOrientation: () -> Unit,
    val onToggleMovementLock: () -> Unit,
    val onToggleWritingMode: () -> Unit,
    val onMoveModule: (ReaderModuleId, DockEdge, Float) -> Unit,
    val onOpenStudy: () -> Unit,
    val onTtsTogglePlay: () -> Unit = {},
    val onTtsNext: () -> Unit = {},
    val onTtsPrevious: () -> Unit = {},
    val onTtsPrevWord: () -> Unit = {},
    val onTtsNextWord: () -> Unit = {},
    val onTtsStop: () -> Unit = {},
    val onTtsSleepTimer: (Int?) -> Unit = {}
)

private data class ActiveBubbleDrag(
    val moduleId: ReaderModuleId,
    val originEdge: DockEdge,
    val originOffset: Float,
    val targetEdge: DockEdge,
    val targetOffset: Float,
    val pointerPos: Offset,
    val dragOffset: Offset,
    val bubbleSize: IntSize
)

private fun edgeAlignment(edge: DockEdge, edgeOffset: Float): Alignment {
    val bias = (edgeOffset.coerceIn(0f, 1f) * 2f) - 1f
    return when (edge) {
        DockEdge.TOP -> BiasAlignment(horizontalBias = bias, verticalBias = -1f)
        DockEdge.BOTTOM -> BiasAlignment(horizontalBias = bias, verticalBias = 1f)
        DockEdge.LEFT -> BiasAlignment(horizontalBias = -1f, verticalBias = bias)
        DockEdge.RIGHT -> BiasAlignment(horizontalBias = 1f, verticalBias = bias)
    }
}

private fun edgePadding(edge: DockEdge, stackIndex: Int): Modifier {
    val stackGap = (stackIndex * 62).dp
    return when (edge) {
        DockEdge.TOP -> Modifier.statusBarsPadding().padding(top = 8.dp + stackGap, start = 10.dp, end = 10.dp)
        DockEdge.BOTTOM -> Modifier.navigationBarsPadding().padding(bottom = 10.dp + stackGap, start = 10.dp, end = 10.dp)
        DockEdge.LEFT -> Modifier.padding(start = 8.dp + stackGap, top = 72.dp, bottom = 72.dp)
        DockEdge.RIGHT -> Modifier.padding(end = 8.dp + stackGap, top = 72.dp, bottom = 72.dp)
    }
}

/**
 * Renders the reader chrome as modular floating bubbles docked anywhere along TOP, BOTTOM, LEFT, or RIGHT.
 * Dragging any bubble's grip handle lifts it, snaps magnetically to the nearest edge, slides freely
 * along the entire edge, and shows a same-shape translucent ghost preview before dropping.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ModularReaderOverlay(
    visible: Boolean,
    config: ReaderLayoutConfig,
    title: String,
    author: String,
    currentPage: Int,
    totalPages: Int,
    isBookmarked: Boolean,
    pageQuotesCount: Int,
    currentTheme: ReaderColorTheme,
    movementLocked: Boolean,
    isWritingMode: Boolean,
    isOled: Boolean,
    isPdf: Boolean,
    fontSize: Int,
    zoomScale: Float,
    chapters: List<OutlineItem>,
    bookmarkPages: List<Int>,
    notePages: List<Int>,
    isTtsActive: Boolean = false,
    isTtsPlaying: Boolean = false,
    ttsSleepTimerMinutes: Int? = null,
    callbacks: ModularReaderCallbacks,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var activeDrag by remember { mutableStateOf<ActiveBubbleDrag?>(null) }

    val startDrag: (ReaderModuleId, DockEdge, Float, Offset, IntSize) -> Unit =
        { id, edge, offsetAlong, startPointer, bSize ->
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            activeDrag = ActiveBubbleDrag(
                moduleId = id,
                originEdge = edge,
                originOffset = offsetAlong,
                targetEdge = edge,
                targetOffset = offsetAlong,
                pointerPos = startPointer,
                dragOffset = Offset.Zero,
                bubbleSize = bSize
            )
        }

    val updateDrag: (Offset) -> Unit = { delta ->
        activeDrag?.let { drag ->
            val nextOffset = drag.dragOffset + delta
            val nextPointer = drag.pointerPos + delta
            val snap = DockSnapMath.snap(
                pointerX = nextPointer.x,
                pointerY = nextPointer.y,
                containerWidth = containerSize.width.toFloat(),
                containerHeight = containerSize.height.toFloat(),
                currentEdge = drag.targetEdge
            )
            if (snap.edge != drag.targetEdge) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
            activeDrag = drag.copy(
                pointerPos = nextPointer,
                dragOffset = nextOffset,
                targetEdge = snap.edge,
                targetOffset = snap.edgeOffset
            )
        }
    }

    val finishDrag: () -> Unit = {
        activeDrag?.let { drag ->
            callbacks.onMoveModule(drag.moduleId, drag.targetEdge, drag.targetOffset)
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        }
        activeDrag = null
    }

    val cancelDrag: () -> Unit = {
        activeDrag = null
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { containerSize = it }
    ) {
        AnimatedVisibility(
            visible = visible || (isTtsActive && config.stateFor(ReaderModuleId.NARRATION).enabled),
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                DockEdge.entries.forEach { edge ->
                    val mods = config.enabledModulesOn(edge).filter { mod ->
                        if (mod.id == ReaderModuleId.NARRATION) isTtsActive else visible
                    }
                    if (mods.isEmpty()) return@forEach

                    if (mods.size == 1) {
                        val mod = mods.first()
                        Box(
                            modifier = Modifier
                                .align(edgeAlignment(edge, mod.edgeOffset))
                                .then(edgePadding(edge, 0))
                                .zIndex(if (activeDrag?.moduleId == mod.id) 10f else 1f)
                        ) {
                            ModularBubbleSlot(
                                moduleId = mod.id,
                                edge = edge,
                                edgeOffset = mod.edgeOffset,
                                isDragging = activeDrag?.moduleId == mod.id,
                                dragOffset = if (activeDrag?.moduleId == mod.id) activeDrag!!.dragOffset else Offset.Zero,
                                containerSize = containerSize,
                                isOled = isOled,
                                title = title,
                                author = author,
                                currentPage = currentPage,
                                totalPages = totalPages,
                                isBookmarked = isBookmarked,
                                pageQuotesCount = pageQuotesCount,
                                currentTheme = currentTheme,
                                movementLocked = movementLocked,
                                isWritingMode = isWritingMode,
                                chapters = chapters,
                                bookmarkPages = bookmarkPages,
                                notePages = notePages,
                                isTtsPlaying = isTtsPlaying,
                                ttsSleepTimerMinutes = ttsSleepTimerMinutes,
                                callbacks = callbacks,
                                onDragStart = startDrag,
                                onDragDelta = updateDrag,
                                onDragEnd = finishDrag,
                                onDragCancel = cancelDrag
                            )
                        }
                    } else if (edge.isHorizontal) {
                        val avgOffset = mods.map { it.edgeOffset }.average().toFloat().coerceIn(0f, 1f)
                        val hAlign = when {
                            avgOffset < 0.33f -> Alignment.Start
                            avgOffset > 0.67f -> Alignment.End
                            else -> Alignment.CenterHorizontally
                        }
                        FlowRow(
                            modifier = Modifier
                                .align(edgeAlignment(edge, avgOffset))
                                .fillMaxWidth()
                                .then(edgePadding(edge, 0))
                                .zIndex(if (mods.any { activeDrag?.moduleId == it.id }) 10f else 1f),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, hAlign),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            itemVerticalAlignment = Alignment.CenterVertically
                        ) {
                            mods.forEach { mod ->
                                ModularBubbleSlot(
                                    moduleId = mod.id,
                                    edge = edge,
                                    edgeOffset = mod.edgeOffset,
                                    isDragging = activeDrag?.moduleId == mod.id,
                                    dragOffset = if (activeDrag?.moduleId == mod.id) activeDrag!!.dragOffset else Offset.Zero,
                                    containerSize = containerSize,
                                    isOled = isOled,
                                    title = title,
                                    author = author,
                                    currentPage = currentPage,
                                    totalPages = totalPages,
                                    isBookmarked = isBookmarked,
                                    pageQuotesCount = pageQuotesCount,
                                    currentTheme = currentTheme,
                                    movementLocked = movementLocked,
                                    isWritingMode = isWritingMode,
                                    chapters = chapters,
                                    bookmarkPages = bookmarkPages,
                                    notePages = notePages,
                                    isTtsPlaying = isTtsPlaying,
                                    ttsSleepTimerMinutes = ttsSleepTimerMinutes,
                                    callbacks = callbacks,
                                    onDragStart = startDrag,
                                    onDragDelta = updateDrag,
                                    onDragEnd = finishDrag,
                                    onDragCancel = cancelDrag
                                )
                            }
                        }
                    } else {
                        val avgOffset = mods.map { it.edgeOffset }.average().toFloat().coerceIn(0f, 1f)
                        val vAlign = when {
                            avgOffset < 0.33f -> Alignment.Top
                            avgOffset > 0.67f -> Alignment.Bottom
                            else -> Alignment.CenterVertically
                        }
                        FlowColumn(
                            modifier = Modifier
                                .align(edgeAlignment(edge, avgOffset))
                                .fillMaxHeight()
                                .then(edgePadding(edge, 0))
                                .zIndex(if (mods.any { activeDrag?.moduleId == it.id }) 10f else 1f),
                            verticalArrangement = Arrangement.spacedBy(8.dp, vAlign),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            itemHorizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            mods.forEach { mod ->
                                ModularBubbleSlot(
                                    moduleId = mod.id,
                                    edge = edge,
                                    edgeOffset = mod.edgeOffset,
                                    isDragging = activeDrag?.moduleId == mod.id,
                                    dragOffset = if (activeDrag?.moduleId == mod.id) activeDrag!!.dragOffset else Offset.Zero,
                                    containerSize = containerSize,
                                    isOled = isOled,
                                    title = title,
                                    author = author,
                                    currentPage = currentPage,
                                    totalPages = totalPages,
                                    isBookmarked = isBookmarked,
                                    pageQuotesCount = pageQuotesCount,
                                    currentTheme = currentTheme,
                                    movementLocked = movementLocked,
                                    isWritingMode = isWritingMode,
                                    chapters = chapters,
                                    bookmarkPages = bookmarkPages,
                                    notePages = notePages,
                                    isTtsPlaying = isTtsPlaying,
                                    ttsSleepTimerMinutes = ttsSleepTimerMinutes,
                                    callbacks = callbacks,
                                    onDragStart = startDrag,
                                    onDragDelta = updateDrag,
                                    onDragEnd = finishDrag,
                                    onDragCancel = cancelDrag
                                )
                            }
                        }
                    }
                }

                // Same-shape ghost preview bubble sliding freely along the target edge while dragging!
                val drag = activeDrag
                if (drag != null) {
                    GhostDockPreviewBubble(
                        moduleId = drag.moduleId,
                        targetEdge = drag.targetEdge,
                        modifier = Modifier
                            .align(edgeAlignment(drag.targetEdge, drag.targetOffset))
                            .then(edgePadding(drag.targetEdge, 0))
                            .zIndex(2f)
                    )
                }
            }
        }
    }
}

@Composable
private fun GhostDockPreviewBubble(
    moduleId: ReaderModuleId,
    targetEdge: DockEdge,
    modifier: Modifier = Modifier
) {
    val isHorizontal = targetEdge.isHorizontal
    val shape = RoundedCornerShape(28.dp)
    val previewModifier = if (isHorizontal) {
        Modifier
            .widthIn(min = 180.dp, max = 380.dp)
            .height(if (moduleId == ReaderModuleId.PROGRESS) 68.dp else 50.dp)
    } else {
        Modifier
            .width(56.dp)
            .heightIn(min = 160.dp, max = 300.dp)
    }

    AnimatedVisibility(
        visible = true,
        enter = fadeIn() + scaleIn(initialScale = 0.92f),
        exit = fadeOut() + scaleOut(targetScale = 0.92f),
        modifier = modifier
    ) {
        Surface(
            modifier = previewModifier,
            shape = shape,
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.34f),
            border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp
        ) {
            if (isHorizontal) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.DragIndicator,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = moduleId.shortLabel,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            } else {
                Column(
                    modifier = Modifier.padding(vertical = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.DragIndicator,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = moduleId.shortLabel.take(1),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

@Composable
private fun ModularBubbleSlot(
    moduleId: ReaderModuleId,
    edge: DockEdge,
    edgeOffset: Float,
    isDragging: Boolean,
    dragOffset: Offset,
    containerSize: IntSize,
    isOled: Boolean,
    title: String,
    author: String,
    currentPage: Int,
    totalPages: Int,
    isBookmarked: Boolean,
    pageQuotesCount: Int,
    currentTheme: ReaderColorTheme,
    movementLocked: Boolean,
    isWritingMode: Boolean,
    chapters: List<OutlineItem>,
    bookmarkPages: List<Int>,
    notePages: List<Int>,
    isTtsPlaying: Boolean,
    ttsSleepTimerMinutes: Int?,
    callbacks: ModularReaderCallbacks,
    onDragStart: (ReaderModuleId, DockEdge, Float, Offset, IntSize) -> Unit,
    onDragDelta: (Offset) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit
) {
    var bubbleSize by remember { mutableStateOf(IntSize.Zero) }
    val isHorizontal = edge.isHorizontal
    val bgColor = if (isOled) Color(0xFF000000) else MaterialTheme.colorScheme.surfaceContainerLow
    val borderColor = if (isDragging) MaterialTheme.colorScheme.primary
        else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.50f)

    val approximateStart = remember(edge, edgeOffset, containerSize) {
        when (edge) {
            DockEdge.TOP -> Offset(containerSize.width * edgeOffset, 70f)
            DockEdge.BOTTOM -> Offset(containerSize.width * edgeOffset, (containerSize.height - 90f).coerceAtLeast(1f))
            DockEdge.LEFT -> Offset(48f, containerSize.height * edgeOffset)
            DockEdge.RIGHT -> Offset((containerSize.width - 48f).coerceAtLeast(1f), containerSize.height * edgeOffset)
        }
    }

    val gripModifier = Modifier
        .pointerInput(moduleId, edge, edgeOffset, containerSize) {
            detectDragGestures(
                onDragStart = { _ ->
                    onDragStart(moduleId, edge, edgeOffset, approximateStart, bubbleSize)
                },
                onDrag = { change, dragAmount ->
                    change.consume()
                    onDragDelta(dragAmount)
                },
                onDragEnd = onDragEnd,
                onDragCancel = onDragCancel
            )
        }

    Surface(
        modifier = Modifier
            .onSizeChanged { bubbleSize = it }
            .graphicsLayer {
                translationX = dragOffset.x
                translationY = dragOffset.y
                scaleX = if (isDragging) 1.04f else 1f
                scaleY = if (isDragging) 1.04f else 1f
                alpha = if (isDragging) 0.92f else 1f
            },
        shape = RoundedCornerShape(28.dp),
        color = bgColor,
        tonalElevation = if (isOled) 0.dp else if (isDragging) 8.dp else 3.dp,
        shadowElevation = if (isOled) 0.dp else if (isDragging) 16.dp else 8.dp,
        border = BorderStroke(if (isDragging) 1.5.dp else 1.dp, borderColor)
    ) {
        val gripIcon: @Composable () -> Unit = {
            Box(
                modifier = gripModifier
                    .size(width = if (isHorizontal) 28.dp else 40.dp, height = if (isHorizontal) 40.dp else 26.dp),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.DragIndicator,
                    contentDescription = "Arrastrar ${moduleId.label}",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        when (moduleId) {
            ReaderModuleId.HEADER -> {
                if (isHorizontal) {
                    Row(
                        modifier = Modifier
                            .widthIn(max = 520.dp)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        gripIcon()
                        IconButton(onClick = callbacks.onBack, modifier = Modifier.size(40.dp)) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver")
                        }
                        Column(
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .padding(horizontal = 6.dp)
                        ) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "$author • ${currentPage + 1}/$totalPages",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier.padding(vertical = 6.dp, horizontal = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        gripIcon()
                        IconButton(onClick = callbacks.onBack, modifier = Modifier.size(40.dp)) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver")
                        }
                        Text(
                            text = "${currentPage + 1}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "/$totalPages",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 10.sp
                        )
                    }
                }
            }

            ReaderModuleId.ACTIONS -> {
                val buttons: @Composable () -> Unit = {
                    IconButton(onClick = callbacks.onOpenAssistant, modifier = Modifier.size(40.dp)) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = "Asistente IA", tint = MaterialTheme.colorScheme.primary)
                    }
                    callbacks.onReadAloud?.let { readAloud ->
                        IconButton(onClick = readAloud, modifier = Modifier.size(40.dp)) {
                            Icon(Icons.Default.VolumeUp, contentDescription = "Leer en voz alta")
                        }
                    }
                    IconButton(onClick = callbacks.onOpenSearch, modifier = Modifier.size(40.dp)) {
                        Icon(Icons.Default.Search, contentDescription = "Buscar")
                    }
                    IconButton(onClick = callbacks.onToggleBookmark, modifier = Modifier.size(40.dp)) {
                        Icon(
                            if (isBookmarked) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                            contentDescription = "Señalador",
                            tint = if (isBookmarked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        )
                    }
                    IconButton(onClick = callbacks.onOpenToc, modifier = Modifier.size(40.dp)) {
                        BadgedBox(badge = {
                            if (pageQuotesCount > 0) Badge { Text(pageQuotesCount.toString()) }
                        }) {
                            Icon(Icons.Default.Toc, contentDescription = "Índice y citas")
                        }
                    }
                    IconButton(onClick = callbacks.onOpenStudy, modifier = Modifier.size(40.dp)) {
                        Icon(Icons.Default.MenuBook, contentDescription = "Estudio")
                    }
                    IconButton(onClick = callbacks.onOpenSettings, modifier = Modifier.size(40.dp)) {
                        Icon(Icons.Default.Tune, contentDescription = "Ajustes")
                    }
                    IconButton(onClick = callbacks.onOpenModulesSheet, modifier = Modifier.size(40.dp)) {
                        Icon(Icons.Default.DashboardCustomize, contentDescription = "Personalizar módulos")
                    }
                }
                if (isHorizontal) {
                    Row(
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        gripIcon()
                        Row(Modifier.horizontalScroll(rememberScrollState())) { buttons() }
                    }
                } else {
                    Column(
                        modifier = Modifier.padding(vertical = 6.dp, horizontal = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        gripIcon()
                        Column(Modifier.verticalScroll(rememberScrollState())) { buttons() }
                    }
                }
            }

            ReaderModuleId.PROGRESS -> {
                val safeTotal = totalPages.coerceAtLeast(1)
                val safePage = currentPage.coerceIn(0, safeTotal - 1)
                if (isHorizontal) {
                    var scrubberDragging by remember { mutableStateOf(false) }
                    var dragValue by remember { mutableFloatStateOf(safePage.toFloat()) }
                    var lastDispatched by remember { mutableIntStateOf(safePage) }
                    val dragPage by remember(safeTotal) {
                        derivedStateOf { dragValue.roundToInt().coerceIn(0, safeTotal - 1) }
                    }

                    LaunchedEffect(scrubberDragging) {
                        if (scrubberDragging) {
                            snapshotFlow { dragPage }
                                .distinctUntilChanged()
                                .conflate()
                                .collect { target ->
                                    if (target != lastDispatched) {
                                        delay(40)
                                        val latest = dragValue.roundToInt().coerceIn(0, safeTotal - 1)
                                        if (latest != lastDispatched) {
                                            lastDispatched = latest
                                            callbacks.onPageChange(latest)
                                        }
                                    }
                                }
                        }
                    }
                    LaunchedEffect(safePage) {
                        if (!scrubberDragging) {
                            dragValue = safePage.toFloat()
                            lastDispatched = safePage
                        }
                    }

                    val resolvedChapters = remember(chapters, safeTotal) {
                        flattenOutlineForScrubber(chapters, safeTotal)
                    }
                    val resolvedBookmarks = remember(bookmarkPages, safeTotal) {
                        bookmarkPages.filter { it in 0 until safeTotal }.distinct().sorted()
                    }
                    val resolvedNotes = remember(notePages, safeTotal) {
                        notePages.filter { it in 0 until safeTotal }.distinct().sorted()
                    }
                    val displayPage = if (scrubberDragging) dragPage else safePage
                    val pct = ((displayPage + 1) * 100) / safeTotal

                    // Exact original bottom bar expressive design inside the movable bubble!
                    Row(
                        modifier = Modifier
                            .widthIn(min = 280.dp, max = 560.dp)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        gripIcon()
                        IconButton(
                            onClick = callbacks.onPreviousPage,
                            enabled = safePage > 0,
                            modifier = Modifier.size(38.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Página anterior")
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "${displayPage + 1} / $safeTotal  ($pct%)",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            ExpressiveChapterScrubber(
                                value = if (scrubberDragging) dragValue else safePage.toFloat(),
                                totalPages = safeTotal,
                                isDragging = scrubberDragging,
                                chapters = resolvedChapters,
                                bookmarkPages = resolvedBookmarks,
                                notePages = resolvedNotes,
                                surfaceColor = bgColor,
                                onValueChange = {
                                    scrubberDragging = true
                                    dragValue = it
                                },
                                onValueChangeFinished = {
                                    val finalPage = dragValue.roundToInt().coerceIn(0, safeTotal - 1)
                                    scrubberDragging = false
                                    if (finalPage != lastDispatched) {
                                        lastDispatched = finalPage
                                        callbacks.onPageChange(finalPage)
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                            if (resolvedChapters.isNotEmpty() || resolvedBookmarks.isNotEmpty() || resolvedNotes.isNotEmpty()) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (resolvedChapters.isNotEmpty()) {
                                        ScrubberLegendItem(
                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                                            isTick = true,
                                            label = "Capítulos"
                                        )
                                    }
                                    if (resolvedBookmarks.isNotEmpty()) {
                                        ScrubberLegendItem(
                                            color = Color(0xFFFBBF24),
                                            isTick = false,
                                            label = "Marcador"
                                        )
                                    }
                                    if (resolvedNotes.isNotEmpty()) {
                                        ScrubberLegendItem(
                                            color = Color(0xFF38BDF8),
                                            isTick = false,
                                            label = "Nota"
                                        )
                                    }
                                }
                            }
                        }
                        IconButton(
                            onClick = callbacks.onNextPage,
                            enabled = safePage < safeTotal - 1,
                            modifier = Modifier.size(38.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Página siguiente")
                        }
                    }
                } else {
                    val pct = ((safePage + 1) * 100) / safeTotal
                    Column(
                        modifier = Modifier.padding(vertical = 6.dp, horizontal = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        gripIcon()
                        IconButton(
                            onClick = callbacks.onPreviousPage,
                            enabled = safePage > 0,
                            modifier = Modifier.size(38.dp)
                        ) {
                            Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Página anterior")
                        }
                        Text(
                            text = "${safePage + 1}",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "$pct%",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 10.sp
                        )
                        IconButton(
                            onClick = callbacks.onNextPage,
                            enabled = safePage < safeTotal - 1,
                            modifier = Modifier.size(38.dp)
                        ) {
                            Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Página siguiente")
                        }
                    }
                }
            }

            ReaderModuleId.NARRATION -> {
                if (isHorizontal) {
                    Row(
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        gripIcon()
                        IconButton(onClick = callbacks.onTtsStop, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Default.Close, contentDescription = "Cerrar TTS", modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = callbacks.onTtsPrevious, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Default.SkipPrevious, contentDescription = "Frase anterior", modifier = Modifier.size(20.dp))
                        }
                        IconButton(onClick = callbacks.onTtsPrevWord, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Default.ChevronLeft, contentDescription = "Palabra anterior", modifier = Modifier.size(22.dp))
                        }
                        FilledIconButton(onClick = callbacks.onTtsTogglePlay, modifier = Modifier.size(38.dp)) {
                            Icon(
                                imageVector = if (isTtsPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (isTtsPlaying) "Pausar" else "Reproducir"
                            )
                        }
                        IconButton(onClick = callbacks.onTtsNextWord, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Default.ChevronRight, contentDescription = "Palabra siguiente", modifier = Modifier.size(22.dp))
                        }
                        IconButton(onClick = callbacks.onTtsNext, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Default.SkipNext, contentDescription = "Frase siguiente", modifier = Modifier.size(20.dp))
                        }
                        TtsSleepTimerButton(
                            sleepTimerMinutes = ttsSleepTimerMinutes,
                            onSelectSleepTimer = callbacks.onTtsSleepTimer
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier.padding(vertical = 6.dp, horizontal = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        gripIcon()
                        IconButton(onClick = callbacks.onTtsStop, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Default.Close, contentDescription = "Cerrar TTS", modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = callbacks.onTtsPrevious, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Default.SkipPrevious, contentDescription = "Frase anterior", modifier = Modifier.size(20.dp))
                        }
                        IconButton(onClick = callbacks.onTtsPrevWord, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Default.ChevronLeft, contentDescription = "Palabra anterior", modifier = Modifier.size(22.dp))
                        }
                        FilledIconButton(onClick = callbacks.onTtsTogglePlay, modifier = Modifier.size(38.dp)) {
                            Icon(
                                imageVector = if (isTtsPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (isTtsPlaying) "Pausar" else "Reproducir"
                            )
                        }
                        IconButton(onClick = callbacks.onTtsNextWord, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Default.ChevronRight, contentDescription = "Palabra siguiente", modifier = Modifier.size(22.dp))
                        }
                        IconButton(onClick = callbacks.onTtsNext, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Default.SkipNext, contentDescription = "Frase siguiente", modifier = Modifier.size(20.dp))
                        }
                        TtsSleepTimerButton(
                            sleepTimerMinutes = ttsSleepTimerMinutes,
                            onSelectSleepTimer = callbacks.onTtsSleepTimer
                        )
                    }
                }
            }

            ReaderModuleId.QUICK_TOOLS -> {
                val themes = listOf(
                    ReaderColorTheme.DAY to Color(0xFFFFFFFF),
                    ReaderColorTheme.SEPIA to SepiaBackground,
                    ReaderColorTheme.NIGHT to NightBackground,
                    ReaderColorTheme.OLED to OledBackground
                )
                val content: @Composable () -> Unit = {
                    themes.forEach { (theme, color) ->
                        val selected = currentTheme == theme
                        Box(
                            modifier = Modifier
                                .padding(3.dp)
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(color)
                        ) {
                            IconButton(
                                onClick = { callbacks.onThemeChange(theme) },
                                modifier = Modifier.fillMaxSize()
                            ) {
                                if (selected) {
                                    Icon(
                                        Icons.Default.Check,
                                        contentDescription = theme.name,
                                        tint = if (theme == ReaderColorTheme.DAY || theme == ReaderColorTheme.SEPIA) Color.Black else Color.White,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }
                    }
                    IconButton(onClick = callbacks.onToggleWritingMode, modifier = Modifier.size(38.dp)) {
                        Icon(
                            Icons.Default.Draw,
                            contentDescription = "Escritura",
                            tint = if (isWritingMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        )
                    }
                    IconButton(onClick = callbacks.onToggleOrientation, modifier = Modifier.size(38.dp)) {
                        Icon(Icons.Default.ScreenRotation, contentDescription = "Rotar")
                    }
                    IconButton(onClick = callbacks.onToggleMovementLock, modifier = Modifier.size(38.dp)) {
                        Icon(
                            if (movementLocked) Icons.Default.Lock else Icons.Default.LockOpen,
                            contentDescription = if (movementLocked) "Desbloquear" else "Bloquear",
                            tint = if (movementLocked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
                if (isHorizontal) {
                    Row(
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        gripIcon()
                        content()
                    }
                } else {
                    Column(
                        modifier = Modifier.padding(vertical = 6.dp, horizontal = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        gripIcon()
                        content()
                    }
                }
            }
        }
    }
}
