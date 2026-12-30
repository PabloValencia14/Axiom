package org.readera.openreadera.ui.reader.components

import android.graphics.RectF
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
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
}
