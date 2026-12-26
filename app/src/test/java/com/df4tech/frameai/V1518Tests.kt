package com.df4tech.frameai

import com.df4tech.frameai.core.camera.StartupLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.5.18: Android 7 (API 24) + pengerasan startup kamera
 * (keluhan Redmi Note 14 5G stuck di awal).
 */
class V1518Tests {
    @Test fun android7IsTheFloor() {
        assertFalse(StartupLogic.supportsSdk(23)) // Android 6
        assertTrue(StartupLogic.supportsSdk(24))  // Android 7.0
        assertTrue(StartupLogic.supportsSdk(25))  // Android 7.1
        assertTrue(StartupLogic.supportsSdk(34))
    }

    @Test fun bindLevelsEscalateAndStop() {
        assertEquals(1, StartupLogic.nextLevel(0))
        assertEquals(2, StartupLogic.nextLevel(1))
        assertNull(StartupLogic.nextLevel(2))
    }

    @Test fun halExtrasAndAnalysisByLevel() {
        assertTrue(StartupLogic.useHalExtras(0))
        assertFalse(StartupLogic.useHalExtras(1))
        assertFalse(StartupLogic.useHalExtras(2))
        assertTrue(StartupLogic.useAnalysis(0))
        assertTrue(StartupLogic.useAnalysis(1))
        assertFalse(StartupLogic.useAnalysis(2))
    }

    @Test fun watchdogOnlyActsWhenNotStreaming() {
        assertNull(StartupLogic.watchdogAction(true, 0))
        assertEquals(1, StartupLogic.watchdogAction(false, 0))
        assertEquals(2, StartupLogic.watchdogAction(false, 1))
        assertNull(StartupLogic.watchdogAction(false, 2))
    }
}
