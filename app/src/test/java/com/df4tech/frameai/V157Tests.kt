package com.df4tech.frameai

import com.df4tech.frameai.ui.PillTrackGeometry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.5.7 pil liquid glass editor: geometri indikator + label. */
class V157Tests {
    @Test fun indicatorInsideTrackAllFractions() {
        val track = 360f; val seg = PillTrackGeometry.segmentWidthDp(track, 3)
        for (f in listOf(-0.3f, 0f, 0.5f, 1f, 1.5f, 2f, 2.3f)) {
            val x = PillTrackGeometry.indicatorXDp(track, 3, f)
            assertTrue(x >= PillTrackGeometry.TRACK_PADDING_DP - 0.001f)
            assertTrue(x + seg <= track - PillTrackGeometry.TRACK_PADDING_DP + 0.001f)
        }
        assertEquals(PillTrackGeometry.TRACK_PADDING_DP,
            PillTrackGeometry.indicatorXDp(track, 3, 0f), 0.001f)
        assertEquals(track - PillTrackGeometry.TRACK_PADDING_DP - seg,
            PillTrackGeometry.indicatorXDp(track, 3, 2f), 0.001f)
    }
    @Test fun labelFractionSyncsWithPill() {
        assertEquals(1f, PillTrackGeometry.labelActiveFraction(0, 0f), 0.001f)
        assertEquals(0.5f, PillTrackGeometry.labelActiveFraction(0, 0.5f), 0.001f)
        assertEquals(0.5f, PillTrackGeometry.labelActiveFraction(1, 0.5f), 0.001f)
        assertEquals(1f, PillTrackGeometry.labelActiveFraction(2, 2f), 0.001f)
        assertEquals(0f, PillTrackGeometry.labelActiveFraction(0, 2f), 0.001f)
    }
    @Test fun twoSegmentFrameHasil() {
        val seg = PillTrackGeometry.segmentWidthDp(184f, 2)
        assertEquals(88f, seg, 0.001f)
        assertEquals(92f, PillTrackGeometry.indicatorXDp(184f, 2, 1f), 0.001f)
    }
}
