package org.readera.openreadera.ui.reader.components

import android.animation.ValueAnimator
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

internal fun effortLabel(level: String?) = when (level) {
    "none", "off" -> "Sin esfuerzo"
    "minimal", "min" -> "Mínimo"
    "low" -> "Bajo"
    "medium", "med" -> "Medio"
    "high" -> "Alto"
    "xhigh" -> "Extra alto"
    "max" -> "Máximo"
    "ultra" -> "Ultra"
    else -> level?.replaceFirstChar { it.uppercase() } ?: "Auto"
}

private fun intensity(level: String, fraction: Float) = when (level) {
    "none", "off" -> 0f
    "minimal", "min" -> .14f
    "low" -> .28f
    "medium", "med" -> .43f
    "high" -> .57f
    "xhigh" -> .71f
    "max", "ultra", "extra" -> 1f
    else -> fraction
}

// Motion parameters from the user's T3 Code EffortSlider. Coordinates are fractions of the filled track.
private class Blob(val anchor: Float, val travel: Float, val rate: Float, val offset: Float, val radius: Float) {
    var x = 0f
    var y = 0f
    var radiusX = 0f
    var radiusY = 0f

    fun move(phase: Float, width: Float, height: Float) {
        val drift = phase * rate + offset
        val stretch = cos(drift * 1.31f + offset)
        x = width * (anchor + travel * sin(drift))
        y = height * (.48f + .21f * sin(drift * 1.19f + offset))
        radiusX = width * radius * (1f + .24f * stretch)
        radiusY = height * (.48f - .13f * stretch)
    }

    fun fieldAt(px: Float, py: Float): Float {
        val dx = (px - x) / radiusX
        val dy = (py - y) / radiusY
        val influence = (1f - dx * dx - dy * dy).coerceAtLeast(0f)
        return influence * influence
    }
}

private fun grain(column: Int, row: Int): Float {
    val seed = ((column + 1) * 374761393) xor ((row + 1) * 668265263)
    return ((seed xor (seed ushr 13)) * 1274126177).toUInt().toFloat() / 4294967296f
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReasoningSlider(
    levels: List<String>,
    selected: String,
    default: String?,
    fast: Boolean,
    onSelect: (String) -> Unit
) {
    val index = levels.indexOf(selected).coerceAtLeast(0)
    val last = levels.lastIndex.coerceAtLeast(1)
    val target = index.toFloat() / last
    val strength = intensity(selected, target)
    var position by remember { mutableFloatStateOf(target) }
    var energy by remember { mutableFloatStateOf(strength) }
    var phase by remember { mutableFloatStateOf(0f) }
    val blobs = remember {
        arrayOf(
            Blob(.03f, .10f, .81f, .1f, .20f),
            Blob(.25f, .15f, .66f, 1.4f, .23f),
            Blob(.51f, .16f, .77f, 3.5f, .21f),
            Blob(.77f, .14f, .59f, 5.1f, .21f),
            Blob(.98f, .10f, .73f, 1.3f, .19f)
        )
    }
    LaunchedEffect(target, strength, fast) {
        if (Build.VERSION.SDK_INT >= 26 && !ValueAnimator.areAnimatorsEnabled()) {
            position = target
            energy = strength
            return@LaunchedEffect
        }
        var previous = withFrameNanos { it }
        do {
            val now = withFrameNanos { it }
            val elapsed = ((now - previous) / 1_000_000f).coerceIn(0f, 40f)
            previous = now
            val ease = 1f - exp(-elapsed / 43f)
            position += (target - position) * ease
            energy += (strength - energy) * ease
            phase += elapsed / 1000f * (.55f + 1.7f * position) * (if (fast) 1.65f else 1f)
        } while (energy > .003f || kotlin.math.abs(position - target) > .001f)
        position = target
        energy = strength
    }
    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxWidth().height(38.dp)) {
            val radius = size.height / 2
            val end = radius + position * (size.width - size.height)
            val accent = if (selected == "ultra" || selected == "extra") colors.tertiary else colors.primary
            drawRoundRect(colors.surfaceContainerHighest, cornerRadius = CornerRadius(radius))
            val clip = Path().apply { addRoundRect(RoundRect(0f, 0f, size.width, size.height, radius, radius)) }
            clipPath(clip) {
                if (energy > 0) clipRect(right = end) {
                    drawField(blobs, end, energy, phase, colors.onSurfaceVariant, accent, colors.surface)
                }
            }
            drawRoundRect(accent.copy(alpha = .46f), cornerRadius = CornerRadius(radius), style = Stroke(1.dp.toPx()))
            levels.forEachIndexed { i, level ->
                val x = radius + i * (size.width - size.height) / last
                if (x > end + 1.dp.toPx()) {
                    val point = Offset(x, radius)
                    if (level == default) drawCircle(colors.onSurface.copy(alpha = .55f), 3.5.dp.toPx(), point, style = Stroke(1.dp.toPx()))
                    else drawCircle(colors.onSurface.copy(alpha = .28f), 2.dp.toPx(), point)
                }
            }
            val center = Offset(end, radius)
            if (energy >= .84f) {
                for (i in 1..6) drawCircle(accent.copy(alpha = .065f), (13 + i).dp.toPx(), center)
            }
            drawCircle(colors.surfaceBright, 13.dp.toPx(), center)
            drawCircle(accent, 13.dp.toPx(), center, style = Stroke(1.dp.toPx()))
        }
        // Material handles touch, keyboard and accessibility. Thumb width defines the same end stops as the canvas.
        val sliderState = androidx.compose.runtime.remember(last) {
            androidx.compose.material3.SliderState(
                value = index.toFloat(), trackRange = 0f..last.toFloat(), steps = last - 1
            )
        }
        androidx.compose.runtime.SideEffect { sliderState.value = index.toFloat() }
        Slider(
            state = sliderState,
            enabled = levels.size > 1,
            onValueChange = { value ->
                sliderState.value = value
                val next = levels[value.roundToInt().coerceIn(levels.indices)]
                if (next != selected) onSelect(next)
            },
            modifier = Modifier.fillMaxWidth().semantics {
                contentDescription = "Esfuerzo de razonamiento"
                stateDescription = effortLabel(selected)
            },
            thumb = { Spacer(Modifier.size(38.dp)) },
            track = { Spacer(Modifier.fillMaxWidth().height(38.dp)) }
        )
    }
}

private fun DrawScope.drawField(
    blobs: Array<Blob>, end: Float, strength: Float, phase: Float,
    muted: Color, accent: Color, spark: Color
) {
    val tint = ((strength - .72f) / .14f).coerceIn(0f, 1f)
    val pitch = (7f - 3.25f * (strength / .59f).coerceAtMost(1f)) * density
    val dot = (1.85f + 1.05f * strength) * density
    val gap = (pitch - dot) / 2
    val color = lerp(muted, accent, tint)
    drawRect(accent, alpha = .05f + .065f * strength)
    blobs.forEach { it.move(phase, end, size.height) }
    var y = ((size.height % pitch) + pitch) / 2
    var row = 0
    while (y < size.height) {
        val edge = minOf(1f, y / (6 * density), (size.height - y) / (6 * density))
        var x = 3 * density
        var column = 0
        while (x < end) {
            var field = 0f
            blobs.forEach { field += it.fieldAt(x, y) }
            val random = grain(column, row)
            val boundary = ((field - .2f) / .42f).coerceIn(0f, 1f)
            val liquid = boundary * boundary * (3 - 2 * boundary)
            val core = ((field - .55f) / .65f).coerceIn(0f, 1f)
            if (tint > 0 && liquid > 0) {
                drawRect(color, Offset(x - gap, y - gap), Size(pitch, pitch), edge * tint * liquid * (.035f + .065f * core))
            }
            val alpha = edge * (.035f + strength * liquid * (.24f + .35f * core + .23f * random))
            drawRect(color, Offset(x, y), Size(dot, dot), alpha)
            if (strength >= .99f && random > .973f && liquid > .25f) {
                val pulse = sin(phase * 2.4f + random * 2800).coerceAtLeast(0f).pow(7)
                if (pulse > .12f) {
                    drawRect(spark, Offset(x - density, y - density), Size(dot + 2 * density, dot + 2 * density), .2f * pulse)
                    drawRect(spark, Offset(x, y), Size(dot, dot), .45f + .55f * pulse)
                }
            }
            column++
            x += pitch
        }
        row++
        y += pitch
    }
}
