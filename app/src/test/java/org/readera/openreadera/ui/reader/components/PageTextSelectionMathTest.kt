package org.readera.openreadera.ui.reader.components

import android.graphics.RectF
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.readera.openreadera.data.model.DrawingStroke
import org.readera.openreadera.data.model.StrokePoint
import org.readera.openreadera.data.model.StrokeToolType
import org.readera.openreadera.engine.PageTextLayout
import org.readera.openreadera.engine.PageTextWord
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PageTextSelectionMathTest {

    private fun sampleLayout(): PageTextLayout {
        val text = "Hola mundo\nSegunda línea"
        val words = listOf(
            PageTextWord(0, 4, RectF(0.10f, 0.10f, 0.25f, 0.15f), lineIndex = 0),   // Hola
            PageTextWord(5, 10, RectF(0.28f, 0.10f, 0.45f, 0.15f), lineIndex = 0),  // mundo
            PageTextWord(11, 18, RectF(0.10f, 0.20f, 0.32f, 0.25f), lineIndex = 1), // Segunda
            PageTextWord(19, 24, RectF(0.35f, 0.20f, 0.50f, 0.25f), lineIndex = 1)  // línea
        )
        return PageTextLayout(text, words)
    }

    @Test
    fun findWordIndexMatchesExactAndSlightlyPaddedHits() {
        val layout = sampleLayout()
        assertEquals(0, PageTextSelectionMath.findWordIndex(layout, 0.15f, 0.12f))
        assertEquals(1, PageTextSelectionMath.findWordIndex(layout, 0.455f, 0.12f)) // within pad
        assertNull(PageTextSelectionMath.findWordIndex(layout, 0.90f, 0.90f))
    }

    @Test
    fun findNearestWordIndexPrefersSameLine() {
        val layout = sampleLayout()
        // Slightly right of line 0 should pick "mundo" (1), not line 1.
        assertEquals(1, PageTextSelectionMath.findNearestWordIndex(layout, 0.85f, 0.12f))
        // Near start of line 1 should pick "Segunda" (2).
        assertEquals(2, PageTextSelectionMath.findNearestWordIndex(layout, 0.02f, 0.22f))
    }

    @Test
    fun buildSelectionHandlesForwardAndReverseRanges() {
        val layout = sampleLayout()
        val forward = PageTextSelectionMath.buildSelection(page = 4, layout, 0, 2)
        val reverse = PageTextSelectionMath.buildSelection(page = 4, layout, 2, 0)
        assertNotNull(forward)
        assertEquals("Hola mundo\nSegunda", forward!!.text)
        assertEquals(0, forward.startWordIndex)
        assertEquals(2, forward.endWordIndex)
        assertEquals(forward, reverse)
    }

    @Test
    fun selectionLineRectsGroupsWordsByLine() {
        val layout = sampleLayout()
        val rects = PageTextSelectionMath.selectionLineRects(layout, 0, 3)
        assertEquals(2, rects.size)
        assertEquals(0.10f, rects[0].left, 0.001f)
        assertEquals(0.45f, rects[0].right, 0.001f)
        assertEquals(0.10f, rects[1].left, 0.001f)
        assertEquals(0.50f, rects[1].right, 0.001f)
    }

    @Test
    fun findHighlightStrokeAtReturnsTopmostMatchingHighlight() {
        val json1 = DrawingStroke.serializeRectangularHighlights(
            listOf(StrokePoint(0.10f, 0.10f), StrokePoint(0.50f, 0.16f))
        )
        val json2 = DrawingStroke.serializeRectangularHighlights(
            listOf(StrokePoint(0.20f, 0.11f), StrokePoint(0.40f, 0.15f))
        )
        val s1 = DrawingStroke(id = 1L, bookId = 1L, page = 0, toolType = StrokeToolType.HIGHLIGHTER, colorHex = "#FEF08A", pointsJson = json1)
        val s2 = DrawingStroke(id = 2L, bookId = 1L, page = 0, toolType = StrokeToolType.HIGHLIGHTER, colorHex = "#BBF7D0", pointsJson = json2)
        val pen = DrawingStroke(id = 3L, bookId = 1L, page = 0, toolType = StrokeToolType.PEN, colorHex = "#000000", pointsJson = json1)
        assertEquals(s2, PageTextSelectionMath.findHighlightStrokeAt(listOf(s1, s2, pen), 0.30f, 0.13f))
        assertEquals(s1, PageTextSelectionMath.findHighlightStrokeAt(listOf(s1, s2, pen), 0.12f, 0.13f))
        assertNull(PageTextSelectionMath.findHighlightStrokeAt(listOf(s1, s2, pen), 0.85f, 0.85f))
    }

    @Test
    fun findHighlightStrokeAtMatchesFreehandAndLegacyPolylineHighlights() {
        val freeJson = DrawingStroke.serializePoints(
            listOf(StrokePoint(0.10f, 0.40f), StrokePoint(0.50f, 0.40f))
        )
        val freeStroke = DrawingStroke(
            id = 10L, bookId = 1L, page = 0,
            toolType = StrokeToolType.FREE_HIGHLIGHTER,
            colorHex = "#FEF08A",
            strokeWidth = 20f,
            pointsJson = freeJson
        )
        val legacyHighlight = DrawingStroke(
            id = 11L, bookId = 1L, page = 0,
            toolType = StrokeToolType.HIGHLIGHTER,
            colorHex = "#BBF7D0",
            strokeWidth = 20f,
            pointsJson = DrawingStroke.serializePoints(
                listOf(StrokePoint(0.10f, 0.60f), StrokePoint(0.60f, 0.60f))
            )
        )
        assertEquals(freeStroke, PageTextSelectionMath.findHighlightStrokeAt(listOf(freeStroke, legacyHighlight), 0.30f, 0.41f))
        assertEquals(legacyHighlight, PageTextSelectionMath.findHighlightStrokeAt(listOf(freeStroke, legacyHighlight), 0.35f, 0.61f))
        assertNull(PageTextSelectionMath.findHighlightStrokeAt(listOf(freeStroke, legacyHighlight), 0.35f, 0.25f))
    }
}
