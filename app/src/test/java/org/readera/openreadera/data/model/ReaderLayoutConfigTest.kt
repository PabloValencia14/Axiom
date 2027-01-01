package org.readera.openreadera.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderLayoutConfigTest {
    @Test
    fun readAloudDefaultsOnForExistingLayoutsAndSurvivesMoves() {
        val old = ReaderLayoutConfig.deserialize("ACTIONS:RIGHT:1:0:0.420")
        assertTrue(old.showReadAloud)
        val hidden = old.copy(showReadAloud = false).moveModule(ReaderModuleId.ACTIONS, DockEdge.LEFT)
        val restored = ReaderLayoutConfig.deserialize(hidden.serialize())
        assertFalse(restored.showReadAloud)
        assertEquals(DockEdge.LEFT, restored.stateFor(ReaderModuleId.ACTIONS).edge)
        assertTrue(ReaderLayoutConfig.deserialize(restored.copy(showReadAloud = true).serialize()).showReadAloud)
    }


    @Test
    fun serializeAndDeserializeRoundTripsAllModulesAndEdgeOffsets() {
        val modified = ReaderLayoutConfig.default()
            .moveModule(ReaderModuleId.ACTIONS, DockEdge.RIGHT, 0.22f)
            .moveModule(ReaderModuleId.QUICK_TOOLS, DockEdge.LEFT, 0.85f)
            .setEnabled(ReaderModuleId.PROGRESS, false)

        val restored = ReaderLayoutConfig.deserialize(modified.serialize())
        assertEquals(DockEdge.RIGHT, restored.stateFor(ReaderModuleId.ACTIONS).edge)
        assertEquals(0.22f, restored.stateFor(ReaderModuleId.ACTIONS).edgeOffset, 0.002f)
        assertEquals(DockEdge.LEFT, restored.stateFor(ReaderModuleId.QUICK_TOOLS).edge)
        assertEquals(0.85f, restored.stateFor(ReaderModuleId.QUICK_TOOLS).edgeOffset, 0.002f)
        assertFalse(restored.stateFor(ReaderModuleId.PROGRESS).enabled)
        assertTrue(restored.stateFor(ReaderModuleId.HEADER).enabled)
    }

    @Test
    fun narrationBubbleDefaultsBottomAndCanDockWithOtherBubbles() {
        val legacy = ReaderLayoutConfig.deserialize("ACTIONS:RIGHT:1:0:0.420;PROGRESS:BOTTOM:1:0:0.500")
        assertEquals(DockEdge.BOTTOM, legacy.stateFor(ReaderModuleId.NARRATION).edge)
        assertTrue(legacy.stateFor(ReaderModuleId.NARRATION).enabled)

        val dockedRight = legacy.moveModule(ReaderModuleId.NARRATION, DockEdge.RIGHT, 0.72f)
        val restored = ReaderLayoutConfig.deserialize(dockedRight.serialize())
        assertEquals(DockEdge.RIGHT, restored.stateFor(ReaderModuleId.NARRATION).edge)
        assertEquals(0.72f, restored.stateFor(ReaderModuleId.NARRATION).edgeOffset, 0.002f)
    }

    @Test
    fun deserializeLegacyFourPartFormatDefaultsOffsetToCenter() {
        val restored = ReaderLayoutConfig.deserialize("ACTIONS:LEFT:1:0")
        assertEquals(DockEdge.LEFT, restored.stateFor(ReaderModuleId.ACTIONS).edge)
        assertEquals(0.5f, restored.stateFor(ReaderModuleId.ACTIONS).edgeOffset, 0.001f)
    }

    @Test
    fun deserializeFallsBackGracefullyOnCorruptInput() {
        val fallback = ReaderLayoutConfig.deserialize("invalid;data:here")
        assertEquals(ReaderLayoutConfig.default(), fallback)
    }

    @Test
    fun snapTracksBothEdgeAndPositionAlongFullBorder() {
        val topLeft = DockSnapMath.snap(120f, 35f, 1000f, 2000f, DockEdge.BOTTOM)
        assertEquals(DockEdge.TOP, topLeft.edge)
        assertEquals(0.12f, topLeft.edgeOffset, 0.001f)

        val rightLow = DockSnapMath.snap(970f, 1700f, 1000f, 2000f, DockEdge.LEFT)
        assertEquals(DockEdge.RIGHT, rightLow.edge)
        assertEquals(0.85f, rightLow.edgeOffset, 0.001f)
    }
}
