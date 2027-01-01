package org.readera.openreadera.ui.reader.components

import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.withTimeoutOrNull
import org.readera.openreadera.data.model.DrawingStroke
import org.readera.openreadera.data.model.StrokeToolType
import org.readera.openreadera.engine.PageTextLayout
import kotlin.math.abs

/** Represents an active on-page text selection spanning [startWordIndex]..[endWordIndex]. */
data class PageTextSelection(
    val page: Int,
    val startWordIndex: Int,
    val endWordIndex: Int,
    val text: String
)

/** Pure normalized-coordinate helpers for on-page word selection. */
internal object PageTextSelectionMath {
    private const val HIT_PAD_X = 0.012f
    private const val HIT_PAD_Y = 0.008f

    fun findWordIndex(layout: PageTextLayout, normX: Float, normY: Float): Int? {
        val words = layout.words
        if (words.isEmpty()) return null
        words.indexOfFirst { it.bounds.contains(normX, normY) }
            .takeIf { it >= 0 }
            ?.let { return it }

        var bestIndex = -1
        var bestDist = Float.MAX_VALUE
        for (i in words.indices) {
            val b = words[i].bounds
            if (normX >= b.left - HIT_PAD_X && normX <= b.right + HIT_PAD_X &&
                normY >= b.top - HIT_PAD_Y && normY <= b.bottom + HIT_PAD_Y
            ) {
                val dx = (normX - b.centerX())
                val dy = (normY - b.centerY())
                val dist = dx * dx + dy * dy
                if (dist < bestDist) {
                    bestDist = dist
                    bestIndex = i
                }
            }
        }
        return bestIndex.takeIf { it >= 0 }
    }

    fun findNearestWordIndex(layout: PageTextLayout, normX: Float, normY: Float): Int? {
        val words = layout.words
        if (words.isEmpty()) return null
        findWordIndex(layout, normX, normY)?.let { return it }

        var bestIndex = 0
        var bestScore = Float.MAX_VALUE
        for (i in words.indices) {
            val b = words[i].bounds
            val dx = when {
                normX < b.left -> b.left - normX
                normX > b.right -> normX - b.right
                else -> 0f
            }
            val dy = when {
                normY < b.top -> b.top - normY
                normY > b.bottom -> normY - b.bottom
                else -> 0f
            }
            // Strongly prefer words on the same vertical band as the finger.
            val score = dy * 6f + dx
            if (score < bestScore) {
                bestScore = score
                bestIndex = i
            }
        }
        return bestIndex
    }

    fun buildSelection(
        page: Int,
        layout: PageTextLayout,
        firstWordIndex: Int,
        secondWordIndex: Int
    ): PageTextSelection? {
        val words = layout.words
        if (words.isEmpty()) return null
        val lo = minOf(firstWordIndex, secondWordIndex).coerceIn(0, words.lastIndex)
        val hi = maxOf(firstWordIndex, secondWordIndex).coerceIn(0, words.lastIndex)
        val rawStart = words[lo].startUtf16.coerceIn(0, layout.text.length)
        val rawEnd = words[hi].endUtf16.coerceIn(rawStart, layout.text.length)
        val extracted = layout.text.substring(rawStart, rawEnd).trim()
        if (extracted.isBlank()) return null
        return PageTextSelection(
            page = page,
            startWordIndex = lo,
            endWordIndex = hi,
            text = extracted
        )
    }

    fun selectionLineRects(
        layout: PageTextLayout,
        startWordIndex: Int,
        endWordIndex: Int
    ): List<RectF> {
        val words = layout.words
        if (words.isEmpty()) return emptyList()
        val lo = minOf(startWordIndex, endWordIndex).coerceIn(0, words.lastIndex)
        val hi = maxOf(startWordIndex, endWordIndex).coerceIn(0, words.lastIndex)
        val result = ArrayList<RectF>()
        var currentLine = -1
        var currentBox: RectF? = null
        for (i in lo..hi) {
            val w = words[i]
            if (w.lineIndex != currentLine || currentBox == null) {
                currentBox?.let { result += it }
                currentLine = w.lineIndex
                currentBox = RectF(w.bounds)
            } else {
                currentBox.union(w.bounds)
            }
        }
        currentBox?.let { result += it }
        return result
    }

    /** Returns the topmost highlight stroke (rectangular or freehand/legacy) covering ([normX], [normY]). */
    fun findHighlightStrokeAt(
        strokes: List<DrawingStroke>,
        normX: Float,
        normY: Float,
        pad: Float = 0.012f
    ): DrawingStroke? {
        for (i in strokes.indices.reversed()) {
            val stroke = strokes[i]
            if (stroke.toolType != StrokeToolType.HIGHLIGHTER &&
                stroke.toolType != StrokeToolType.FREE_HIGHLIGHTER
            ) continue
            val data = stroke.parseData()
            if (data.points.isEmpty()) continue
            if (data.isRectangularHighlight) {
                val pairs = data.points.chunked(2)
                for (pair in pairs) {
                    if (pair.size != 2) continue
                    val left = minOf(pair[0].x, pair[1].x) - pad
                    val right = maxOf(pair[0].x, pair[1].x) + pad
                    val top = minOf(pair[0].y, pair[1].y) - pad
                    val bottom = maxOf(pair[0].y, pair[1].y) + pad
                    if (normX in left..right && normY in top..bottom) {
                        return stroke
                    }
                }
            } else {
                // Freehand or legacy non-rectangular highlight stroke: hit-test polyline segments.
                val threshold = maxOf(pad * 2f, (stroke.strokeWidth / 700f).coerceIn(0.018f, 0.045f))
                val thresholdSq = threshold * threshold
                val pts = data.points
                if (pts.size == 1) {
                    val p = pts[0]
                    val dx = normX - p.x
                    val dy = normY - p.y
                    if (dx * dx + dy * dy <= thresholdSq) return stroke
                } else {
                    for (j in 0 until pts.size - 1) {
                        if (distToSegmentSq(normX, normY, pts[j].x, pts[j].y, pts[j + 1].x, pts[j + 1].y) <= thresholdSq) {
                            return stroke
                        }
                    }
                }
            }
        }
        return null
    }

    private fun distToSegmentSq(
        px: Float, py: Float,
        ax: Float, ay: Float,
        bx: Float, by: Float
    ): Float {
        val abx = bx - ax
        val aby = by - ay
        val lenSq = abx * abx + aby * aby
        if (lenSq <= 1e-8f) {
            val dx = px - ax
            val dy = py - ay
            return dx * dx + dy * dy
        }
        val t = (((px - ax) * abx + (py - ay) * aby) / lenSq).coerceIn(0f, 1f)
        val cx = ax + t * abx
        val cy = ay + t * aby
        val dx = px - cx
        val dy = py - cy
        return dx * dx + dy * dy
    }
}

private enum class DraggedHandle { START, END }

@Composable
fun PageTextSelectionOverlay(
    modifier: Modifier = Modifier,
    page: Int,
    pageAspectRatio: Float,
    pageTextLayout: PageTextLayout?,
    enabled: Boolean,
    zoomScale: Float,
    selection: PageTextSelection?,
    onSelectionChanged: (PageTextSelection?) -> Unit,
    highlights: List<DrawingStroke> = emptyList(),
    spokenOffset: Int = -1,
    onSpokenWordTapped: ((Int) -> Unit)? = null,
    onHighlightTapped: ((DrawingStroke) -> Unit)? = null
) {
    if (!enabled) return
    val hasText = pageTextLayout != null && pageTextLayout.words.isNotEmpty()
    val hasHighlights = highlights.any {
        it.toolType == StrokeToolType.HIGHLIGHTER || it.toolType == StrokeToolType.FREE_HIGHLIGHTER
    }
    if (!hasText && !hasHighlights) return

    val haptics = LocalHapticFeedback.current
    val currentSelection by rememberUpdatedState(selection)
    val currentCallback by rememberUpdatedState(onSelectionChanged)
    val currentHighlights by rememberUpdatedState(highlights)
    val currentHighlightTap by rememberUpdatedState(onHighlightTapped)
    val currentSpokenWordTap by rememberUpdatedState(onSpokenWordTapped)
    val currentZoom by rememberUpdatedState(zoomScale)

    val activeSelection = selection?.takeIf { it.page == page }
    val lineRects = remember(activeSelection, pageTextLayout) {
        if (activeSelection == null || pageTextLayout == null) emptyList()
        else PageTextSelectionMath.selectionLineRects(
            pageTextLayout,
            activeSelection.startWordIndex,
            activeSelection.endWordIndex
        )
    }

    val highlightColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
    val handleColor = MaterialTheme.colorScheme.primary

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(page, pageAspectRatio, pageTextLayout) {
                val touchSlop = viewConfiguration.touchSlop
                val longPressMs = viewConfiguration.longPressTimeoutMillis
                fun toNorm(pos: Offset): Pair<Float, Float>? {
                    val fit = PageDrawingGeometry.fitRect(
                        size.width.toFloat(),
                        size.height.toFloat(),
                        pageAspectRatio
                    )
                    if (fit.width <= 1f || fit.height <= 1f) return null
                    return Pair(
                        ((pos.x - fit.left) / fit.width).coerceIn(0f, 1f),
                        ((pos.y - fit.top) / fit.height).coerceIn(0f, 1f)
                    )
                }

                fun handleCenter(wordIndex: Int, isStart: Boolean): Offset? {
                    val layout = pageTextLayout ?: return null
                    val word = layout.words.getOrNull(wordIndex) ?: return null
                    val fit = PageDrawingGeometry.fitRect(
                        size.width.toFloat(),
                        size.height.toFloat(),
                        pageAspectRatio
                    )
                    val x = if (isStart) fit.left + word.bounds.left * fit.width
                    else fit.left + word.bounds.right * fit.width
                    val y = fit.top + word.bounds.bottom * fit.height
                    return Offset(x, y)
                }

                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (down.type == PointerType.Stylus || down.type == PointerType.Eraser) {
                        return@awaitEachGesture
                    }
                    val sel = currentSelection?.takeIf { it.page == page }
                    val layout = pageTextLayout
                    val invScale = 1f / currentZoom.coerceAtLeast(1f)
                    val handleHitRadius = 30.dp.toPx() * invScale

                    // 1. If a selection is already active, check handle dragging first.
                    if (sel != null && layout != null) {
                        val startHandle = handleCenter(sel.startWordIndex, isStart = true)
                        val endHandle = handleCenter(sel.endWordIndex, isStart = false)
                        val hitStart = startHandle != null &&
                            (down.position - startHandle).getDistance() <= handleHitRadius
                        val hitEnd = endHandle != null &&
                            (down.position - endHandle).getDistance() <= handleHitRadius
                        if (hitStart || hitEnd) {
                            val dragging = if (hitStart && hitEnd) {
                                val ds = (down.position - startHandle!!).getDistance()
                                val de = (down.position - endHandle!!).getDistance()
                                if (ds <= de) DraggedHandle.START else DraggedHandle.END
                            } else if (hitStart) DraggedHandle.START else DraggedHandle.END
                            val anchor = if (dragging == DraggedHandle.START) sel.endWordIndex else sel.startWordIndex
                            down.consume()
                            do {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id }
                                    ?: event.changes.firstOrNull()
                                    ?: break
                                if (event.changes.size > 1) break
                                change.consume()
                                val norm = toNorm(change.position)
                                if (norm != null) {
                                    val target = PageTextSelectionMath.findNearestWordIndex(
                                        layout, norm.first, norm.second
                                    )
                                    if (target != null) {
                                        val updated = PageTextSelectionMath.buildSelection(
                                            page, layout, anchor, target
                                        )
                                        if (updated != null) currentCallback(updated)
                                    }
                                }
                            } while (event.changes.any { it.pressed })
                            return@awaitEachGesture
                        }
                    }

                    // 2. Wait for long-press without exceeding touchSlop or multi-touch.
                    val startPos = down.position
                    var movedOrCancelled = false
                    var releasedEarly = false
                    val longPressed = withTimeoutOrNull(longPressMs) {
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.changes.size > 1) {
                                movedOrCancelled = true
                                break
                            }
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (change.isConsumed) {
                                movedOrCancelled = true
                                break
                            }
                            if ((change.position - startPos).getDistance() > touchSlop) {
                                movedOrCancelled = true
                                break
                            }
                            if (!change.pressed) {
                                releasedEarly = true
                                break
                            }
                        }
                        false
                    } == null

                    if (releasedEarly && !movedOrCancelled) {
                        if (sel != null) {
                            // Tapping anywhere clears active selection.
                            currentCallback(null)
                            return@awaitEachGesture
                        }
                        val tapCallback = currentHighlightTap
                        if (tapCallback != null) {
                            val norm = toNorm(startPos)
                            val hit = if (norm != null) {
                                PageTextSelectionMath.findHighlightStrokeAt(
                                    currentHighlights, norm.first, norm.second
                                )
                            } else null
                            if (hit != null) {
                                tapCallback(hit)
                                return@awaitEachGesture
                            }
                        }
                        val wordTap = currentSpokenWordTap
                        if (wordTap != null && layout != null) {
                            val norm = toNorm(startPos)
                            val wordIdx = if (norm != null) {
                                PageTextSelectionMath.findWordIndex(layout, norm.first, norm.second)
                            } else null
                            if (wordIdx != null) {
                                wordTap(layout.words[wordIdx].startUtf16)
                            }
                        }
                        return@awaitEachGesture
                    }

                    if (!longPressed || movedOrCancelled || layout == null) return@awaitEachGesture

                    val norm = toNorm(startPos) ?: return@awaitEachGesture
                    val wordIndex = PageTextSelectionMath.findWordIndex(
                        layout, norm.first, norm.second
                    ) ?: return@awaitEachGesture

                    val initial = PageTextSelectionMath.buildSelection(
                        page, layout, wordIndex, wordIndex
                    ) ?: return@awaitEachGesture

                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    currentCallback(initial)

                    // Allow immediate drag-to-extend after long-press without lifting the finger.
                    do {
                        val event = awaitPointerEvent()
                        if (event.changes.size > 1) break
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        change.consume()
                        val dragNorm = toNorm(change.position)
                        if (dragNorm != null) {
                            val dragWord = PageTextSelectionMath.findNearestWordIndex(
                                layout, dragNorm.first, dragNorm.second
                            )
                            if (dragWord != null) {
                                val updated = PageTextSelectionMath.buildSelection(
                                    page, layout, wordIndex, dragWord
                                )
                                if (updated != null) currentCallback(updated)
                            }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
    ) {
        if (spokenOffset >= 0) {
            val rect = PageDrawingGeometry.fitRect(size.width, size.height, pageAspectRatio)
            pageTextLayout?.words?.firstOrNull {
                spokenOffset >= it.startUtf16 && spokenOffset < it.endUtf16
            }?.bounds?.let { bounds ->
                drawRect(
                    androidx.compose.ui.graphics.Color(0x88FFB300),
                    Offset(rect.left + bounds.left * rect.width, rect.top + bounds.top * rect.height),
                    Size(bounds.width() * rect.width, bounds.height() * rect.height)
                )
            }
        }
        if (activeSelection == null || lineRects.isEmpty() || pageTextLayout == null) return@Canvas
        val fit = PageDrawingGeometry.fitRect(size.width, size.height, pageAspectRatio)
        if (fit.width <= 1f || fit.height <= 1f) return@Canvas

        val invScale = 1f / zoomScale.coerceAtLeast(1f)
        val corner = CornerRadius(4.dp.toPx() * invScale, 4.dp.toPx() * invScale)
        for (r in lineRects) {
            drawRoundRect(
                color = highlightColor,
                topLeft = Offset(fit.left + r.left * fit.width, fit.top + r.top * fit.height),
                size = Size(
                    (r.width() * fit.width).coerceAtLeast(2f),
                    (r.height() * fit.height).coerceAtLeast(2f)
                ),
                cornerRadius = corner
            )
        }

        val barWidth = (2.5.dp.toPx() * invScale).coerceAtLeast(1.5f)
        val handleRadius = (7.dp.toPx() * invScale).coerceAtLeast(3f)

        val firstWord = pageTextLayout.words.getOrNull(activeSelection.startWordIndex)
        if (firstWord != null) {
            val sx = fit.left + firstWord.bounds.left * fit.width
            val syTop = fit.top + firstWord.bounds.top * fit.height
            val syBottom = fit.top + firstWord.bounds.bottom * fit.height
            drawRect(
                color = handleColor,
                topLeft = Offset(sx - barWidth / 2f, syTop),
                size = Size(barWidth, (syBottom - syTop).coerceAtLeast(4f))
            )
            drawCircle(
                color = handleColor,
                radius = handleRadius,
                center = Offset(sx, syBottom + handleRadius * 0.85f)
            )
        }

        val lastWord = pageTextLayout.words.getOrNull(activeSelection.endWordIndex)
        if (lastWord != null) {
            val ex = fit.left + lastWord.bounds.right * fit.width
            val eyTop = fit.top + lastWord.bounds.top * fit.height
            val eyBottom = fit.top + lastWord.bounds.bottom * fit.height
            drawRect(
                color = handleColor,
                topLeft = Offset(ex - barWidth / 2f, eyTop),
                size = Size(barWidth, (eyBottom - eyTop).coerceAtLeast(4f))
            )
            drawCircle(
                color = handleColor,
                radius = handleRadius,
                center = Offset(ex, eyBottom + handleRadius * 0.85f)
            )
        }
    }
}
