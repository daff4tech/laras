package com.df4tech.frameai

import com.df4tech.frameai.ui.GalleryHeaderLogic
import com.df4tech.frameai.ui.GalleryHeaderMode
import com.df4tech.frameai.ui.IslandKind
import com.df4tech.frameai.ui.IslandLogic
import com.df4tech.frameai.ui.MorphMath
import com.df4tech.frameai.ui.MorphRect
import com.df4tech.frameai.ui.SettingsNavState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Regresi v1.5.3: morph island→Pengaturan, prioritas island, header galeri. */
class V153Tests {

    private val pill = MorphRect(120f, 60f, 960f, 204f) // island 840x144px

    @Test fun morphStartsAtIslandBoundsAndEndsFullscreen() {
        val start = MorphMath.surfaceRect(pill, 1080f, 2400f, 0f)
        assertEquals(pill, start)
        val end = MorphMath.surfaceRect(pill, 1080f, 2400f, 1f)
        assertEquals(MorphRect(0f, 0f, 1080f, 2400f), end)
        // Di luar 0..1 dijepit, tidak overshoot.
        assertEquals(end, MorphMath.surfaceRect(pill, 1080f, 2400f, 1.4f))
        assertEquals(pill, MorphMath.surfaceRect(pill, 1080f, 2400f, -0.2f))
    }

    @Test fun morphIsMonotonicAndRadiusShrinksToZero() {
        var prev = MorphMath.surfaceRect(pill, 1080f, 2400f, 0f)
        var prevRadius = MorphMath.cornerRadius(pill, 0f)
        assertEquals(72f, prevRadius, 0.01f) // setengah tinggi pill
        for (i in 1..20) {
            val p = i / 20f
            val r = MorphMath.surfaceRect(pill, 1080f, 2400f, p)
            assertTrue(r.left <= prev.left && r.top <= prev.top)
            assertTrue(r.right >= prev.right && r.bottom >= prev.bottom)
            val radius = MorphMath.cornerRadius(pill, p)
            assertTrue(radius <= prevRadius)
            prev = r; prevRadius = radius
        }
        assertEquals(0f, MorphMath.cornerRadius(pill, 1f), 0.01f)
    }

    @Test fun contentEntersStagedAndDotsFadeOut() {
        // v1.5.5 menggantikan fase alpha v1.5.3/v1.5.4: jendela dulu,
        // isi menyusul (detail di V155Tests).
        assertEquals(0f, MorphMath.contentAlphaOpening(0f), 0.001f)
        assertEquals(0f, MorphMath.contentAlphaOpening(0.62f), 0.001f)
        assertEquals(1f, MorphMath.contentAlphaOpening(0.98f), 0.001f)
        assertEquals(1f, MorphMath.contentAlphaOpening(1f), 0.001f)
        assertEquals(12f, MorphMath.contentShiftPx(0f, 12f), 0.01f)
        assertEquals(0f, MorphMath.contentShiftPx(1f, 12f), 0.01f)

        val d0 = MorphMath.dots(0f)
        assertEquals(1f, d0.alpha, 0.001f)
        assertEquals(1f, d0.spread, 0.001f)
        val dMid = MorphMath.dots(0.2f)
        assertTrue(dMid.spread > d0.spread && dMid.radiusScale > 1f)
        assertTrue(dMid.alpha in 0f..1f)
        assertEquals(0f, MorphMath.dots(0.5f).alpha, 0.001f)
        assertEquals(0f, MorphMath.dots(1f).alpha, 0.001f)
    }

    @Test fun settingsBackRoutingAboutToSettingsToOrigin() {
        var s = SettingsNavState()
        assertNull(s.onBack()) // tertutup: bukan urusan overlay
        s = s.openSettings()
        assertTrue(s.open && !s.aboutOpen)
        s = s.openAbout()
        assertTrue(s.open && s.aboutOpen)
        s = s.onBack()!!
        assertTrue(s.open && !s.aboutOpen) // Tentang -> Pengaturan
        s = s.onBack()!!
        assertFalse(s.open) // Pengaturan -> layar asal (morph balik)
        // Tentang tidak bisa dibuka saat Pengaturan tertutup.
        assertFalse(SettingsNavState().openAbout().aboutOpen)
        // Buka ulang selalu mulai di Pengaturan, bukan Tentang basi.
        assertFalse(s.openSettings().aboutOpen)
    }

    @Test fun islandPriorityAiOverSavingOverDownloadOverTransientOverIdle() {
        fun resolve(
            viewer: Boolean = false, editor: Boolean = false,
            ai: String? = null, saving: Boolean = false,
            download: Float? = null, transient: String? = null,
        ) = IslandLogic.resolve(viewer, editor, ai, 0.42f, false,
            saving, download, transient, "LARAS")

        assertEquals(IslandKind.AI_BUSY,
            resolve(ai = "Upscale", saving = true, download = 0.5f,
                transient = "x").kind)
        assertEquals(IslandKind.SAVING,
            resolve(saving = true, download = 0.5f, transient = "x").kind)
        assertEquals(IslandKind.DOWNLOADING,
            resolve(download = 0.5f, transient = "x").kind)
        assertEquals(IslandKind.TRANSIENT, resolve(transient = "Tersimpan").kind)
        assertEquals(IslandKind.IDLE, resolve().kind)
    }

    @Test fun islandVisibilityRulesEditorViewerAndDots() {
        fun resolve(viewer: Boolean = false, editor: Boolean = false,
                    ai: String? = null, transient: String? = null) =
            IslandLogic.resolve(viewer, editor, ai, 0.1f, false,
                false, null, transient, "Galeri · 3")

        // Viewer: tidak pernah tampil, bahkan saat AI jalan.
        assertEquals(IslandKind.HIDDEN, resolve(viewer = true, ai = "Upscale").kind)
        // Editor idle/transien: sembunyi (foto prioritas, tanpa titik tiga).
        assertEquals(IslandKind.HIDDEN, resolve(editor = true).kind)
        assertEquals(IslandKind.HIDDEN,
            resolve(editor = true, transient = "Tersimpan").kind)
        // Editor + AI: tampil dengan persen + batal, tanpa titik tiga.
        val busy = resolve(editor = true, ai = "Upscale")
        assertEquals(IslandKind.AI_BUSY, busy.kind)
        assertTrue(busy.canCancel)
        assertFalse(busy.showDots)
        assertEquals("10%", IslandLogic.percentText(busy.progress))
        // Idle layar utama: titik tiga ada.
        assertTrue(resolve().showDots)
        // Membatalkan: label berubah, batal tidak ditawarkan lagi.
        val cancelling = IslandLogic.resolve(false, true, "Upscale", 0.5f,
            true, false, null, null, "LARAS")
        assertEquals("Membatalkan…", cancelling.label)
        assertFalse(cancelling.canCancel)
    }

    @Test fun cameraIdleLabelOnlyRealState() {
        assertEquals("LARAS", IslandLogic.cameraIdleLabel(false, false))
        assertEquals("LARAS · Flash", IslandLogic.cameraIdleLabel(true, false))
        assertEquals("LARAS · Grid", IslandLogic.cameraIdleLabel(false, true))
        assertEquals("LARAS · Flash · Grid",
            IslandLogic.cameraIdleLabel(true, true))
        assertNull(IslandLogic.percentText(null))
        assertEquals("0%", IslandLogic.percentText(0f))
        assertEquals("100%", IslandLogic.percentText(1.2f))
    }

    @Test fun galleryHeaderModeAndBackPriority() {
        assertEquals(GalleryHeaderMode.NORMAL,
            GalleryHeaderLogic.mode(selectionMode = false, searchOpen = false))
        assertEquals(GalleryHeaderMode.SEARCH,
            GalleryHeaderLogic.mode(selectionMode = false, searchOpen = true))
        // Seleksi menang atas cari.
        assertEquals(GalleryHeaderMode.SELECTION,
            GalleryHeaderLogic.mode(selectionMode = true, searchOpen = true))

        assertEquals(GalleryHeaderLogic.BackAction.CLOSE_VIEWER,
            GalleryHeaderLogic.backAction(true, true, true, true))
        assertEquals(GalleryHeaderLogic.BackAction.EXIT_SELECTION,
            GalleryHeaderLogic.backAction(false, true, true, true))
        assertEquals(GalleryHeaderLogic.BackAction.CLOSE_SEARCH,
            GalleryHeaderLogic.backAction(false, false, true, true))
        assertEquals(GalleryHeaderLogic.BackAction.CLOSE_ALBUM,
            GalleryHeaderLogic.backAction(false, false, false, true))
        assertEquals(GalleryHeaderLogic.BackAction.EXIT,
            GalleryHeaderLogic.backAction(false, false, false, false))
    }
}
