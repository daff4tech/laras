package com.df4tech.frameai

import androidx.compose.ui.graphics.Color
import com.df4tech.frameai.core.advanced.EnhancePreset
import com.df4tech.frameai.core.advanced.PresetPlanner
import com.df4tech.frameai.core.enhance.ColorGrade
import com.df4tech.frameai.core.enhance.EnhancePlanner
import com.df4tech.frameai.domain.SceneFeatures
import com.df4tech.frameai.ui.Glass
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** Palette tokens (v1.3.3) + photo color grade (v1.3.2). */
class V132Tests {

    private fun features(
        brightness: Float = 0.45f, colorfulness: Float = 0.55f,
        red: Float = 0.45f, green: Float = 0.45f, blue: Float = 0.45f,
    ) = SceneFeatures(
        brightness = brightness, contrast = 0.35f, edgeDensity = 0.3f, sharpness = 0.6f,
        colorfulness = colorfulness, horizonY = 0.4f, horizonTiltDeg = 1.5f,
        leftMass = 0.5f, topMass = 0.45f, foregroundRatio = 0.3f, source = "test",
        redMean = red, greenMean = green, blueMean = blue)

    // ---------- Palette tokens (v1.3.3: elegan minimalis, tanpa ungu) ----------

    private fun allTokens() = listOf(
        Glass.Ink, Glass.SurfaceDeep, Glass.SurfaceRaised, Glass.DialogContainer,
        Glass.PanelTop, Glass.PanelBottom, Glass.Accent, Glass.AccentSoft,
        Glass.OnAccent, Glass.Ready, Glass.Warning, Glass.Danger,
        Glass.TextPrimary, Glass.TextSecondary, Glass.TextMuted)

    @Test fun noPurpleAnywhere() {
        // Ungu/violet = biru dominan atas merah dan hijau dengan hue
        // nyata. Tidak satu token pun boleh begitu.
        allTokens().forEach { c ->
            val purple = c.blue > c.red && c.blue > c.green &&
                (c.blue - min(c.red, c.green)) > 0.03f
            assertFalse("token ungu: $c", purple)
        }
    }

    @Test fun surfacesAndTextAreWarmNeutrals() {
        // Netral arang hangat + putih hangat: R >= G >= B, sebaran kecil.
        listOf(Glass.Ink, Glass.SurfaceDeep, Glass.SurfaceRaised,
            Glass.DialogContainer, Glass.PanelTop, Glass.PanelBottom,
            Glass.TextPrimary, Glass.TextSecondary, Glass.TextMuted).forEach { c ->
            assertTrue("$c not warm", c.red >= c.green && c.green >= c.blue)
            assertTrue("$c too saturated", c.red - c.blue < 0.16f)
        }
        // Satu aksen brass: hangat, tidak neon.
        assertTrue(Glass.Accent.red > Glass.Accent.green)
        assertTrue(Glass.Accent.green > Glass.Accent.blue)
    }

    private fun luminance(c: Color): Double {
        fun f(v: Float): Double {
            val d = v.toDouble()
            return if (d <= 0.04045) d / 12.92 else ((d + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * f(c.red) + 0.7152 * f(c.green) + 0.0722 * f(c.blue)
    }

    private fun contrast(a: Color, b: Color): Double {
        val la = luminance(a); val lb = luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    private fun blend(fg: Color, alpha: Float, bg: Color) = Color(
        fg.red * alpha + bg.red * (1 - alpha),
        fg.green * alpha + bg.green * (1 - alpha),
        fg.blue * alpha + bg.blue * (1 - alpha))

    @Test fun mainTextContrastPairsPass45() {
        // Panel di atas preview putih murni (kasus terburuk), alpha
        // sesuai panelBrush: atas 0,90, bawah 0,94.
        val panelTopWhite = blend(Glass.PanelTop, 0.90f, Color.White)
        val panelBottomWhite = blend(Glass.PanelBottom, 0.94f, Color.White)
        listOf(Glass.TextPrimary, Glass.TextSecondary, Glass.TextMuted,
            Glass.AccentSoft).forEach {
            assertTrue("$it on panel top/white", contrast(it, panelTopWhite) >= 4.5)
            assertTrue("$it on panel bottom/white", contrast(it, panelBottomWhite) >= 4.5)
        }
        listOf(Glass.TextPrimary, Glass.TextSecondary, Glass.TextMuted,
            Glass.Ready, Glass.Warning, Glass.Danger, Glass.Accent,
            Glass.AccentSoft).forEach {
            assertTrue("$it on dialog", contrast(it, Glass.DialogContainer) >= 4.5)
            assertTrue("$it on ink", contrast(it, Glass.Ink) >= 4.5)
        }
        assertTrue(contrast(Glass.OnAccent, Glass.Accent) >= 4.5)
    }

    // ---------- Color grade math ----------

    @Test fun curveLutMonotonicEndpointsAndRange() {
        for (amount in listOf(0f, 0.2f, 0.35f, 0.55f, 0.85f)) {
            val lut = ColorGrade.curveLut(amount)
            assertEquals(0, lut[0]); assertEquals(255, lut[255])
            for (i in 1..255) assertTrue(lut[i] >= lut[i - 1])
            lut.forEach { assertTrue(it in 0..255) }
        }
        // Identity at 0, midtone slope > 1 when amount > 0.
        assertEquals(128, ColorGrade.curveLut(0f)[128])
        val lut = ColorGrade.curveLut(0.4f)
        assertTrue(lut[160] - lut[96] > 64) // steeper through midtones
        assertTrue(lut[64] < 64)            // shadows deepen
        assertTrue(lut[192] > 192)          // highlights lift, roll off to 255
    }

    @Test fun measuredPointsOnlyStretchHaze() {
        // Already full-range photo: untouched.
        assertEquals(0f to 1f, ColorGrade.measuredPoints(0.005f, 0.995f, 1f))
        // Hazy photo: bounded stretch.
        val (bp, wp) = ColorGrade.measuredPoints(0.08f, 0.90f, 1f)
        assertTrue(bp in 0.03f..0.06f); assertTrue(wp in 0.94f..0.97f)
        // Strength scales the stretch (intensity slider).
        val (bpHalf, _) = ColorGrade.measuredPoints(0.08f, 0.90f, 0.5f)
        assertTrue(bpHalf < bp)
        // Curve with points stays monotonic and in range.
        val lut = ColorGrade.curveLut(0.4f, bp, wp)
        for (i in 1..255) assertTrue(lut[i] >= lut[i - 1])
    }

    @Test fun vibranceBoostsWeakProtectsSaturatedAndSkin() {
        val lut = ColorGrade.vibranceLut(0.38f)
        assertEquals(0, lut[0])
        val weakGain = lut[64] / 64f
        val strongGain = lut[230] / 230f
        assertTrue("weak $weakGain", weakGain > 1.20f)
        assertTrue("strong $strongGain", strongGain < 1.06f)
        assertTrue(lut[255] <= 255)
        for (i in 1..255) assertTrue(lut[i] >= lut[i - 1])
        // Skin fraction: far less boost at a typical skin saturation.
        val skinLut = ColorGrade.vibranceLut(0.38f * ColorGrade.SKIN_VIBRANCE_FRACTION)
        assertTrue(skinLut[110] - 110 < (lut[110] - 110) / 2)
    }

    @Test fun splitToneDirection() {
        val (r, g, b) = ColorGrade.splitToneLuts(0.55f)
        assertTrue(b[32] > 32)   // teal shadows: blue lifted
        assertTrue(r[32] < 32)   // red pulled in shadows
        assertTrue(r[224] > 224) // warm highlights: red lifted
        assertTrue(b[224] < 224) // blue pulled in highlights
        listOf(r, g, b).forEach { lut ->
            for (i in 1..255) assertTrue(lut[i] >= lut[i - 1])
            lut.forEach { assertTrue(it in 0..255) }
        }
        val identity = ColorGrade.splitToneLuts(0f)
        identity.forEach { lut -> for (i in 0..255) assertEquals(i, lut[i]) }
    }

    // ---------- Planner + presets ----------

    @Test fun plannerSaturationIsAliveForNormalPhoto() {
        // v1.3.1 gave ~1.00 here — the pale-photo bug.
        val normal = EnhancePlanner.plan(features(colorfulness = 0.55f), 1f)
        assertTrue("sat ${normal.saturationGain}", normal.saturationGain >= 1.15f)
        assertTrue(normal.vibranceAmount >= 0.25f)
        assertTrue(normal.curveAmount >= 0.30f)
        // Dull photo gets more, colourful photo is protected.
        val dull = EnhancePlanner.plan(features(colorfulness = 0.25f), 1f)
        val vividAlready = EnhancePlanner.plan(features(colorfulness = 0.85f), 1f)
        assertTrue(dull.saturationGain > normal.saturationGain)
        assertTrue(vividAlready.saturationGain < normal.saturationGain)
        assertTrue(vividAlready.saturationGain >= 1.0f)
        // Default slider position (0.7) already visibly differs.
        val default = EnhancePlanner.plan(features(), 0.7f)
        assertTrue(default.saturationGain > 1.08f)
        assertTrue(default.vibranceAmount > 0.15f)
        assertTrue(default.curveAmount > 0.18f)
        // Intensity 0 = original.
        val off = EnhancePlanner.plan(features(), 0f)
        assertEquals(1f, off.saturationGain, 0.001f)
        assertEquals(0f, off.vibranceAmount, 0.001f)
        assertEquals(0f, off.curveAmount, 0.001f)
    }

    @Test fun whiteBalanceKeepsIntentionalCast() {
        // Warm sunset cast: red mean well above blue.
        val warm = EnhancePlanner.plan(
            features(red = 0.58f, green = 0.45f, blue = 0.34f), 1f)
        // Partial correction: blue lifted some, but cast not neutralized.
        assertTrue(warm.blueGain > 1f)
        assertTrue("blueGain ${warm.blueGain}", warm.blueGain <= 1.09f)
        assertTrue(warm.redGain < 1f)
        assertTrue(warm.redGain >= 0.92f)
    }

    @Test fun presetsHaveDistinctCharacter() {
        val f = features()
        val base = EnhancePlanner.plan(f, 1f)
        val natural = PresetPlanner.apply(base, EnhancePreset.NATURAL, f, 1f)
        val cine = PresetPlanner.apply(base, EnhancePreset.CINEMATIC, f, 1f)
        val vivid = PresetPlanner.apply(base, EnhancePreset.VIVID, f, 1f)
        val mono = PresetPlanner.apply(base, EnhancePreset.MONO, f, 1f)
        assertEquals(base.saturationGain, natural.saturationGain, 0.001f)
        assertTrue(cine.splitToneAmount > 0.4f)
        assertTrue(cine.curveAmount > natural.curveAmount)
        assertTrue(cine.saturationGain < natural.saturationGain)
        assertTrue(cine.saturationGain > 0.9f) // not the old pale x0.82 cut
        assertTrue(vivid.saturationGain > natural.saturationGain + 0.15f)
        assertTrue(vivid.vibranceAmount > natural.vibranceAmount)
        assertEquals(0f, mono.saturationGain, 0.001f)
        assertEquals(0f, mono.vibranceAmount, 0.001f)
        assertEquals(0f, mono.splitToneAmount, 0.001f)
        assertTrue(mono.curveAmount > natural.curveAmount)
    }
}
