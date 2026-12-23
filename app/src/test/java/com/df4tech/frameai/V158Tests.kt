package com.df4tech.frameai

import com.df4tech.frameai.core.camera.LevelLogic
import com.df4tech.frameai.core.camera.PreviewSmoothness
import com.df4tech.frameai.core.camera.PreviewStabilizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

/** v1.5.8 horizon assist, water level, stabilisasi pratinjau. */
class V158Tests {

    private fun up(rollDeg: Double, pitchDeg: Double): FloatArray {
        // Balikan konvensi LevelLogic: roll positif -> x negatif,
        // pitch positif -> z positif.
        val r = Math.toRadians(rollDeg); val p = Math.toRadians(pitchDeg)
        return floatArrayOf(
            (-sin(r) * cos(p)).toFloat(),
            (cos(r) * cos(p)).toFloat(),
            sin(p).toFloat())
    }

    @Test fun uprightIsLevel() {
        val lv = LevelLogic.fromUpVector(0f, 1f, 0f)
        assertEquals(0f, lv.rollDeg, 0.001f)
        assertEquals(0f, lv.pitchDeg, 0.001f)
        assertTrue(lv.isLevel)
    }

    @Test fun rollAndPitchRoundTrip() {
        for ((roll, pitch) in listOf(5.0 to 0.0, -12.0 to 8.0, 30.0 to -20.0)) {
            val u = up(roll, pitch)
            val lv = LevelLogic.fromUpVector(u[0], u[1], u[2])
            assertEquals(roll.toFloat(), lv.rollDeg, 0.01f)
            assertEquals(pitch.toFloat(), lv.pitchDeg, 0.01f)
        }
    }

    @Test fun levelToleranceOneDegree() {
        assertTrue(LevelLogic.Level(1f, 0f).isLevel)
        assertTrue(LevelLogic.Level(-1f, 0f).isLevel)
        assertFalse(LevelLogic.Level(1.01f, 0f).isLevel)
        assertFalse(LevelLogic.Level(-4f, 0f).isLevel)
    }

    @Test fun horizonLineOpposesDeviceTilt() {
        assertEquals(-6f, LevelLogic.horizonLineAngleDeg(6f), 0.001f)
        assertEquals(6f, LevelLogic.horizonLineAngleDeg(-6f), 0.001f)
    }

    @Test fun bubbleClampedAndCentered() {
        assertEquals(0f, LevelLogic.bubbleOffset(0f), 0.001f)
        assertEquals(0.5f, LevelLogic.tubeFill(0f), 0.001f)
        assertEquals(-1f, LevelLogic.bubbleOffset(90f), 0.001f)
        assertEquals(1f, LevelLogic.bubbleOffset(-90f), 0.001f)
        assertTrue(LevelLogic.bubbleOffset(7.5f) < 0f)
    }

    @Test fun degenerateVectorNeverNaN() {
        val lv = LevelLogic.fromUpVector(0f, 0f, 0f)
        assertEquals(0f, lv.rollDeg, 0.001f)
        assertEquals(0f, lv.pitchDeg, 0.001f)
        assertTrue(LevelLogic.bubbleOffset(Float.NaN).isFinite())
    }

    @Test fun stabilizerCompensationBounded() {
        val st = PreviewStabilizer()
        st.update(LevelLogic.Level(0f, 0f), 0.02f)
        var c = PreviewStabilizer.Compensation()
        // Goyangan ekstrem mendadak: kompensasi tetap dalam batas.
        repeat(60) {
            c = st.update(LevelLogic.Level(25f, -25f), 0.02f)
            assertTrue(kotlin.math.abs(c.shiftX) <= PreviewStabilizer.MAX_SHIFT)
            assertTrue(kotlin.math.abs(c.shiftY) <= PreviewStabilizer.MAX_SHIFT)
            assertTrue(kotlin.math.abs(c.rotationDeg) <=
                PreviewStabilizer.MAX_ROTATION_DEG)
        }
        assertEquals(PreviewStabilizer.SCALE, c.scale, 0.001f)
    }

    @Test fun stabilizerFollowsIntentViaBaseline() {
        val st = PreviewStabilizer()
        st.update(LevelLogic.Level(0f, 0f), 0.02f)
        // Pengguna sengaja memiringkan dan menahan: baseline
        // menyusul, kompensasi kembali mendekati nol (framing
        // yang terlihat tetap mewakili hasil).
        var c = PreviewStabilizer.Compensation()
        repeat(600) { c = st.update(LevelLogic.Level(8f, 4f), 0.02f) }
        assertTrue(kotlin.math.abs(c.rotationDeg) < 0.05f)
        assertTrue(kotlin.math.abs(c.shiftX) < 0.002f)
    }

    @Test fun stabilizerDampsShake() {
        val st = PreviewStabilizer()
        st.update(LevelLogic.Level(0f, 0f), 0.02f)
        // Getaran bolak-balik cepat: rotasi kompensasi melawan
        // arah getaran dan lebih kecil dari amplitudonya.
        var c = PreviewStabilizer.Compensation()
        repeat(30) { i ->
            val roll = if (i % 2 == 0) 2f else -2f
            c = st.update(LevelLogic.Level(roll, 0f), 0.02f)
        }
        assertTrue(kotlin.math.abs(c.rotationDeg) < 2f)
    }

    @Test fun fpsRangePrefers60WithLowFloor() {
        val picked = PreviewSmoothness.pickFpsRange(listOf(
            15 to 30, 30 to 60, 7 to 60, 60 to 60))
        assertEquals(7 to 60, picked)
    }

    @Test fun fpsRangeFallsBackTo30() {
        val picked = PreviewSmoothness.pickFpsRange(listOf(
            15 to 24, 15 to 30))
        assertEquals(15 to 30, picked)
        assertEquals(null, PreviewSmoothness.pickFpsRange(null))
        assertEquals(null, PreviewSmoothness.pickFpsRange(emptyList()))
    }
}
