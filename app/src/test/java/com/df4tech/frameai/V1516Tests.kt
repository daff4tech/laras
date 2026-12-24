package com.df4tech.frameai

import com.df4tech.frameai.feature.editor.EditorPanelGeometry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.5.16 regresi dashboard menutupi preview (laporan HP user di
 * v1.5.15): panel Editor memakai heightIn(min = ...) tanpa batas
 * atas, anak weight(1f) di dalamnya mengembang setinggi layar, dan
 * preview foto terukur 0. Test ini mengunci geometri penggantinya:
 * tinggi panel selalu terbatas dan preview minimum selalu tersisa.
 */
class V1516Tests {

    @Test fun panelLevelsKeepProvenHeights() {
        // Layar 800dp: nilai yang terbukti di HP user (v1.5.14/15).
        assertEquals(192f,
            EditorPanelGeometry.panelHeightDp(0, 800f, false), 0.01f)
        assertEquals(368f,
            EditorPanelGeometry.panelHeightDp(1, 800f, false), 0.01f)
        assertEquals(592f,
            EditorPanelGeometry.panelHeightDp(2, 800f, false), 0.01f)
    }

    @Test fun statusMessageGrowsCollapsedPanelExplicitly() {
        // Kebutuhan "panel bisa tumbuh" v1.5.15 dipenuhi eksplisit,
        // bukan heightIn(min) bebas.
        assertEquals(236f,
            EditorPanelGeometry.panelHeightDp(0, 800f, true), 0.01f)
        // Di tingkat terbuka isi tab scroll sendiri; tanpa tambahan.
        assertEquals(
            EditorPanelGeometry.panelHeightDp(1, 800f, false),
            EditorPanelGeometry.panelHeightDp(1, 800f, true), 0.01f)
    }

    @Test fun previewNeverCoveredAtAnyLevelOrScreenSize() {
        for (screenH in 480..960 step 40) {
            for (level in 0..2) {
                for (status in listOf(false, true)) {
                    val panel = EditorPanelGeometry.panelHeightDp(
                        level, screenH.toFloat(), status)
                    assertTrue(
                        "panel $panel melebihi 82% layar $screenH",
                        panel <= screenH * 0.82f + 0.01f)
                    val preview = EditorPanelGeometry.previewHeightDp(
                        screenH.toFloat(), panel)
                    assertTrue(
                        "preview $preview < minimum di layar $screenH " +
                            "level $level status $status",
                        preview >= EditorPanelGeometry.PREVIEW_MIN_DP - 0.01f)
                }
            }
        }
    }

    @Test fun smallScreenCapsPanelBeforePreview() {
        // Layar kecil 480dp, panel penuh: dibatasi jaminan preview,
        // bukan 74% layar.
        val panel = EditorPanelGeometry.panelHeightDp(2, 480f, false)
        assertEquals(480f - EditorPanelGeometry.PREVIEW_MIN_DP -
            EditorPanelGeometry.TOP_BAR_RESERVE_DP, panel, 0.01f)
    }
}
