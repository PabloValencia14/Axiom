package org.readera.openreadera.ui.reader.components

import android.graphics.Bitmap
import android.graphics.RectF
import kotlin.math.ceil
import kotlin.math.sqrt

/** High-resolution bitmap for the currently zoomed region of a single page. */
data class ZoomTile(
    val page: Int,
    val region: RectF,
    val scale: Float,
    val bitmap: Bitmap
)

internal data class ZoomTileSpec(
    val visibleRegion: RectF,
    val renderRegion: RectF,
    val bitmapWidth: Int,
    val bitmapHeight: Int
)

/** Pure coordinate math for viewport-sized zoom tiles and focal-point pinch panning. */
internal object ZoomTileGeometry {
    const val MIN_TILE_ZOOM = 1.15f
    const val MAX_ZOOM = 8.0f
    private const val OVERSCAN_FRACTION = 0.12f
    private const val MAX_TILE_PIXELS = 4_000_000L

    fun computeTileSpec(
        viewportWidth: Int,
        viewportHeight: Int,
        pageAspectRatio: Float,
        zoomScale: Float,
        panOffsetX: Float,
        panOffsetY: Float,
        maxTilePixels: Long = MAX_TILE_PIXELS
    ): ZoomTileSpec? {
        if (viewportWidth <= 0 || viewportHeight <= 0 || zoomScale < MIN_TILE_ZOOM) return null
        val w = viewportWidth.toFloat()
        val h = viewportHeight.toFloat()
        val fit = PageDrawingGeometry.fitRect(w, h, pageAspectRatio)
        if (fit.width <= 1f || fit.height <= 1f) return null

        val visLeft = (-w / 2f - panOffsetX) / zoomScale + w / 2f
        val visRight = (w / 2f - panOffsetX) / zoomScale + w / 2f
        val visTop = (-h / 2f - panOffsetY) / zoomScale + h / 2f
        val visBottom = (h / 2f - panOffsetY) / zoomScale + h / 2f

        val rawLeft = ((visLeft - fit.left) / fit.width).coerceIn(0f, 1f)
        val rawRight = ((visRight - fit.left) / fit.width).coerceIn(0f, 1f)
        val rawTop = ((visTop - fit.top) / fit.height).coerceIn(0f, 1f)
        val rawBottom = ((visBottom - fit.top) / fit.height).coerceIn(0f, 1f)
        if (rawRight - rawLeft <= 0.002f || rawBottom - rawTop <= 0.002f) return null

        val padX = (rawRight - rawLeft) * OVERSCAN_FRACTION
        val padY = (rawBottom - rawTop) * OVERSCAN_FRACTION
        val regLeft = (rawLeft - padX).coerceIn(0f, 1f)
        val regRight = (rawRight + padX).coerceIn(0f, 1f)
        val regTop = (rawTop - padY).coerceIn(0f, 1f)
        val regBottom = (rawBottom + padY).coerceIn(0f, 1f)

        val desiredW = (regRight - regLeft) * fit.width * zoomScale
        val desiredH = (regBottom - regTop) * fit.height * zoomScale
        if (desiredW < 1f || desiredH < 1f) return null

        val pixels = desiredW.toDouble() * desiredH.toDouble()
        val capScale = if (pixels > maxTilePixels) sqrt(maxTilePixels.toDouble() / pixels).toFloat() else 1f
        val bitmapW = ceil(desiredW * capScale).toInt().coerceAtLeast(1)
        val bitmapH = ceil(desiredH * capScale).toInt().coerceAtLeast(1)

        return ZoomTileSpec(
            visibleRegion = RectF(rawLeft, rawTop, rawRight, rawBottom),
            renderRegion = RectF(regLeft, regTop, regRight, regBottom),
            bitmapWidth = bitmapW,
            bitmapHeight = bitmapH
        )
    }

    /** True when an existing tile already covers [spec.visibleRegion] at comparable sharpness. */
    fun tileCovers(tile: ZoomTile, page: Int, zoomScale: Float, spec: ZoomTileSpec): Boolean {
        if (tile.page != page || tile.bitmap.isRecycled) return false
        if (zoomScale > tile.scale * 1.18f || zoomScale < tile.scale * 0.72f) return false
        val r = tile.region
        val v = spec.visibleRegion
        val eps = 0.002f
        return r.left <= v.left + eps &&
            r.top <= v.top + eps &&
            r.right >= v.right - eps &&
            r.bottom >= v.bottom - eps
    }

    /** Computes the new pan offset so the point under [centroidX, centroidY] stays anchored during pinch zoom. */
    fun computePinchPan(
        viewportWidth: Float,
        viewportHeight: Float,
        oldScale: Float,
        newScale: Float,
        oldPanX: Float,
        oldPanY: Float,
        centroidX: Float,
        centroidY: Float,
        panDeltaX: Float,
        panDeltaY: Float
    ): Pair<Float, Float> {
        if (newScale <= 1.02f || viewportWidth <= 0f || viewportHeight <= 0f) return 0f to 0f
        val ratio = newScale / oldScale.coerceAtLeast(0.01f)
        val focusX = centroidX - viewportWidth / 2f
        val focusY = centroidY - viewportHeight / 2f
        val maxPanX = (viewportWidth * (newScale - 1f)) / 2f
        val maxPanY = (viewportHeight * (newScale - 1f)) / 2f
        val nextX = ((oldPanX - focusX) * ratio + focusX + panDeltaX).coerceIn(-maxPanX, maxPanX)
        val nextY = ((oldPanY - focusY) * ratio + focusY + panDeltaY).coerceIn(-maxPanY, maxPanY)
        return nextX to nextY
    }
}
