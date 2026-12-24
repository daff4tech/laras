package com.df4tech.frameai

import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.df4tech.frameai.ui.FrameRadius
import com.df4tech.frameai.ui.Glass
import com.df4tech.frameai.ui.LarasType
import com.df4tech.frameai.ui.SettingsPanelGeometry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.5.15 professional UI refinement: design system terpusat.
 * Token dikunci unit test agar skala tidak drift lagi antar layar
 * (sebelumnya 110 literal .sp dan radius 6-28dp tersebar).
 */
class V1515Tests {

    @Test fun typeScaleIsOrderedAndComplete() {
        val scale = listOf(
            LarasType.Micro, LarasType.Caption, LarasType.Label,
            LarasType.Body, LarasType.BodyLarge, LarasType.Title,
            LarasType.TitleLarge, LarasType.Headline, LarasType.Brand,
            LarasType.Display,
        )
        assertEquals(scale.map { it.value }.sorted(), scale.map { it.value })
        // Isi tidak pernah di bawah 11sp (keterbacaan minimum).
        assertTrue(LarasType.Caption >= 11.sp)
        assertEquals(13.sp, LarasType.Body)
        assertEquals(15.sp, LarasType.Title)
    }

    @Test fun spacingScaleIsFourPoint() {
        assertEquals(4.dp, Glass.SpaceXs)
        assertEquals(8.dp, Glass.SpaceSm)
        assertEquals(12.dp, Glass.Space12)
        assertEquals(16.dp, Glass.SpaceMd)
        assertEquals(20.dp, Glass.EdgePadding)
        assertEquals(24.dp, Glass.SpaceLg)
        assertEquals(32.dp, Glass.SpaceXl)
    }

    @Test fun radiusScaleSingleSource() {
        assertEquals(8.dp, FrameRadius.Small)
        assertEquals(14.dp, FrameRadius.Medium)
        assertEquals(20.dp, FrameRadius.Large)
        assertEquals(28.dp, FrameRadius.XLarge)
        // Alias lama menunjuk token yang sama, bukan salinan nilai.
        assertEquals(FrameRadius.Large, Glass.RadiusLarge)
        assertEquals(FrameRadius.Medium, Glass.RadiusMedium)
        // Panel Pengaturan memakai anak tangga terbesar.
        assertEquals(FrameRadius.XLarge.value,
            SettingsPanelGeometry.CORNER_RADIUS_DP, 0.01f)
    }

    @Test fun touchTargetsMeetMaterialMinimum() {
        assertEquals(48.dp, Glass.TouchTarget)
        assertTrue(Glass.ButtonHeight >= Glass.TouchTarget)
        assertTrue(Glass.PrimaryActionHeight >= Glass.TouchTarget)
        assertTrue(Glass.RowHeight >= Glass.TouchTarget)
        assertTrue(Glass.NavToolbarHeight >= Glass.TouchTarget)
    }

    @Test fun componentSizesConsistent() {
        assertTrue(Glass.IconSize < Glass.IconMedium)
        assertTrue(Glass.IconMedium < Glass.IconLarge)
        assertEquals(28.dp, Glass.ProgressSize)
        assertTrue(Glass.BorderHairline < Glass.BorderEmphasis)
    }

    @Test fun alphaTokensOrdered() {
        assertTrue(Glass.AlphaScrimLight < Glass.AlphaScrim)
        assertTrue(Glass.AlphaScrim < Glass.AlphaMuted)
        assertTrue(Glass.AlphaMuted < Glass.AlphaScrimStrong)
        assertTrue(Glass.AlphaScrimStrong < Glass.AlphaOverlayStrong)
        assertTrue(Glass.AlphaOverlayStrong <= 1f)
    }

    @Test fun lineHeightsGiveReadableRatio() {
        // Rasio tinggi baris isi >= 1,4 dari ukuran font.
        assertTrue(LarasType.LineBody.value / LarasType.Body.value >= 1.4f)
        assertTrue(
            LarasType.LineBodyLarge.value / LarasType.BodyLarge.value >= 1.4f)
    }
}
