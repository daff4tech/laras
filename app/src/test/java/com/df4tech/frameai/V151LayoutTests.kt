package com.df4tech.frameai

import com.df4tech.frameai.ui.Glass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.5.1: regresi toolbar nav menimpa konten bawah (screenshot user). */
class V151LayoutTests {
    @Test fun clearanceExceedsToolbarTopEdge() {
        // Tepi atas toolbar = margin bawah + tinggi toolbar di atas inset.
        val toolbarTop = Glass.NavBottomMargin + Glass.NavToolbarHeight
        assertEquals(70f, toolbarTop.value, 0.001f)
        // Konten berhenti minimal 14dp di atas tepi itu: tidak tertimpa.
        assertTrue(Glass.NavContentClearance >= toolbarTop + Glass.SpaceMd - Glass.SpaceXs)
        assertEquals(84f, Glass.NavContentClearance.value, 0.001f)
    }
    @Test fun touchTargetsPreserved() {
        assertTrue(Glass.RowHeight.value >= 48f)
    }
}
