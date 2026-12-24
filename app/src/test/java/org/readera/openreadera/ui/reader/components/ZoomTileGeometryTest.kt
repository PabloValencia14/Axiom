package org.readera.openreadera.ui.reader.components

import android.graphics.Bitmap
import android.graphics.RectF
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ZoomTileGeometryTest {

    @Test
    fun returnsNullBelowTileZoomThreshold() {
        assertNull(ZoomTileGeometry.computeTileSpec(1080, 1920, 0.7f, 1.0f, 0f, 0f))
        assertNull(ZoomTileGeometry.computeTileSpec(1080, 1920, 0.7f, 1.14f, 0f, 0f))
        assertNull(ZoomTileGeometry.computeTileSpec(0, 1920, 0.7f, 2.0f, 0f, 0f))
    }

    @Test
    fun centeredZoomMapsMiddleOfPageAndCapsTileMemoryAtHighZoom() {
        val spec2x = ZoomTileGeometry.computeTileSpec(1000, 1000, 1.0f, 2.0f, 0f, 0f)!!
        assertEquals(0.25f, spec2x.visibleRegion.left, 0.001f)
        assertEquals(0.75f, spec2x.visibleRegion.right, 0.001f)
        assertEquals(0.25f, spec2x.visibleRegion.top, 0.001f)
        assertEquals(0.75f, spec2x.visibleRegion.bottom, 0.001f)
        // Overscan expands renderRegion beyond visibleRegion while staying inside [0, 1].
        assertTrue(spec2x.renderRegion.left < spec2x.visibleRegion.left)
        assertTrue(spec2x.renderRegion.right > spec2x.visibleRegion.right)

        val spec8x = ZoomTileGeometry.computeTileSpec(1080, 2400, 0.707f, 8.0f, 0f, 0f)!!
        val pixels = spec8x.bitmapWidth.toLong() * spec8x.bitmapHeight
        assertTrue("8x zoom tile must stay bounded in memory, was $pixels px", pixels <= 4_100_000L)
        assertTrue(spec8x.renderRegion.width() < 0.25f)
    }

    @Test
    fun pannedZoomTracksTopLeftAndBottomRightCornersAccurately() {
        // At 2x on a 1000x1000 square page, panning +500 brings the top-left corner into view.
        val topLeft = ZoomTileGeometry.computeTileSpec(1000, 1000, 1.0f, 2.0f, 500f, 500f)!!
        assertEquals(0.0f, topLeft.visibleRegion.left, 0.001f)
        assertEquals(0.5f, topLeft.visibleRegion.right, 0.001f)
        assertEquals(0.0f, topLeft.visibleRegion.top, 0.001f)
        assertEquals(0.5f, topLeft.visibleRegion.bottom, 0.001f)

        // Panning -500 brings the bottom-right corner into view.
        val bottomRight = ZoomTileGeometry.computeTileSpec(1000, 1000, 1.0f, 2.0f, -500f, -500f)!!
        assertEquals(0.5f, bottomRight.visibleRegion.left, 0.001f)
        assertEquals(1.0f, bottomRight.visibleRegion.right, 0.001f)
        assertEquals(0.5f, bottomRight.visibleRegion.top, 0.001f)
        assertEquals(1.0f, bottomRight.visibleRegion.bottom, 0.001f)
    }

    @Test
    fun tileCoversAllowsSmallPansInsideOverscanAndRejectsZoomOrPageChanges() {
        val spec = ZoomTileGeometry.computeTileSpec(1000, 1000, 1.0f, 2.0f, 0f, 0f)!!
        val bmp = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        try {
            val tile = ZoomTile(page = 3, region = spec.renderRegion, scale = 2.0f, bitmap = bmp)
            val slightPan = ZoomTileGeometry.computeTileSpec(1000, 1000, 1.0f, 2.0f, 40f, -30f)!!
            assertTrue(ZoomTileGeometry.tileCovers(tile, 3, 2.0f, slightPan))

            val largePan = ZoomTileGeometry.computeTileSpec(1000, 1000, 1.0f, 2.0f, 350f, 0f)!!
            assertFalse(ZoomTileGeometry.tileCovers(tile, 3, 2.0f, largePan))

            // Different page or significantly higher zoom must re-render.
            assertFalse(ZoomTileGeometry.tileCovers(tile, 4, 2.0f, spec))
            assertFalse(ZoomTileGeometry.tileCovers(tile, 3, 3.0f, spec))
        } finally {
            bmp.recycle()
        }
    }

    @Test
    fun pinchPanKeepsFocalPointUnderFingers() {
        // Pinching from 1x to 2x at the left edge (centroid x = 0) on a 1000px viewport
        // must translate by +500 so local x = 0 remains at screen x = 0.
        val (panX, panY) = ZoomTileGeometry.computePinchPan(
            viewportWidth = 1000f,
            viewportHeight = 1000f,
            oldScale = 1f,
            newScale = 2f,
            oldPanX = 0f,
            oldPanY = 0f,
            centroidX = 0f,
            centroidY = 500f,
            panDeltaX = 0f,
            panDeltaY = 0f
        )
        assertEquals(500f, panX, 0.01f)
        assertEquals(0f, panY, 0.01f)

        // Zooming back to 1x resets pan to zero.
        val (resetX, resetY) = ZoomTileGeometry.computePinchPan(
            1000f, 1000f, 2f, 1f, 300f, -200f, 200f, 200f, 0f, 0f
        )
        assertEquals(0f, resetX, 0.001f)
        assertEquals(0f, resetY, 0.001f)
    }
}
