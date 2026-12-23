package com.df4tech.frameai

import com.df4tech.frameai.core.perf.PerformanceProfile
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fase 1 refactoring spec: batas kerja terukur dari audit kode. */
class V1511Tests {
    @Test fun exposureGateNeverPerFrame() {
        // CaptureResult datang per frame preview (hingga 60/dtk);
        // evaluasi Adaptif dibatasi di semua profil, histeresis
        // 600/800 ms tidak terpengaruh gate 100 ms.
        for (p in listOf(PerformanceProfile.RINGAN,
            PerformanceProfile.STANDAR, PerformanceProfile.TINGGI)) {
            assertTrue(p.exposureSampleIntervalMs >= 100)
        }
        assertTrue(PerformanceProfile.TINGGI.exposureSampleIntervalMs <= 250)
    }

    @Test fun previewCacheByteBoundScalesWithProfile() {
        // Cache pratinjau editor dibatasi byte: entri x 3 MB.
        fun boundKb(entries: Int) = entries * 3072
        assertTrue(boundKb(PerformanceProfile.RINGAN.editorPreviewCacheEntries) <
            boundKb(PerformanceProfile.TINGGI.editorPreviewCacheEntries))
        assertTrue(boundKb(PerformanceProfile.TINGGI.editorPreviewCacheEntries) <= 36 * 1024)
    }

    @Test fun analysisBoundedAllProfiles() {
        for (p in listOf(PerformanceProfile.RINGAN,
            PerformanceProfile.STANDAR, PerformanceProfile.TINGGI)) {
            assertTrue(p.analysisWidth * p.analysisHeight <= 640 * 480)
            assertTrue(p.analysisIntervalMs >= 200)
        }
    }
}
