package com.df4tech.frameai

import com.df4tech.frameai.core.gallery.GalleryAccess
import com.df4tech.frameai.core.gallery.GalleryAccessLevel
import com.df4tech.frameai.core.gallery.GalleryLogic
import com.df4tech.frameai.core.gallery.GalleryPhoto
import com.df4tech.frameai.core.gallery.GallerySort
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.5.0: logika murni galeri perangkat (sort/filter/search/group/
 * favorit/path/paging/format/akses). Data sintetis; query MediaStore
 * asli hanya bisa dibuktikan di perangkat.
 */
class GalleryLogicTests {

    private fun photo(
        id: Long,
        name: String = "IMG_$id.jpg",
        takenMs: Long = id * 1000L,
        modifiedMs: Long = 0L,
        size: Long = id * 100L,
        width: Int = 4000,
        height: Int = 3000,
        bucketId: Long = 1L,
        bucketName: String = "Camera",
        relativePath: String? = "DCIM/Camera/",
        favorite: Boolean = false,
    ) = GalleryPhoto(
        id = id,
        displayName = name,
        dateTakenMs = takenMs,
        dateModifiedMs = modifiedMs,
        sizeBytes = size,
        width = width,
        height = height,
        bucketId = bucketId,
        bucketName = bucketName,
        relativePath = relativePath,
        isFavorite = favorite,
        uriString = "content://media/external/images/media/$id",
    )

    private val sample = listOf(
        photo(1, name = "IMG_2024_pantai.jpg", takenMs = 3000, size = 500,
            bucketId = 10, bucketName = "Camera", relativePath = "DCIM/Camera/",
            favorite = true),
        photo(2, name = "screenshot-wa.png", takenMs = 1000, size = 900,
            bucketId = 20, bucketName = "Screenshots",
            relativePath = "Pictures/Screenshots/"),
        photo(3, name = "FRAMEAI_crop.jpg", takenMs = 0, modifiedMs = 2000, size = 100,
            bucketId = 30, bucketName = "", relativePath = "Pictures/FRAME AI/",
            favorite = true),
        photo(4, name = "IMG_2023_gunung.jpg", takenMs = 4000, size = 700,
            bucketId = 10, bucketName = "Camera", relativePath = "DCIM/Camera/"),
    )

    // ---------------------------------------------------------------- sort

    @Test fun sortNewestUsesEffectiveDateDesc() {
        // id3 taken=0 -> pakai modified 2000, jadi di antara 3000 dan 1000.
        val sorted = GalleryLogic.sortPhotos(sample, GallerySort.NEWEST)
        assertEquals(listOf(4L, 1L, 3L, 2L), sorted.map { it.id })
    }

    @Test fun sortOldestAscending() {
        val sorted = GalleryLogic.sortPhotos(sample, GallerySort.OLDEST)
        assertEquals(listOf(2L, 3L, 1L, 4L), sorted.map { it.id })
    }

    @Test fun sortByNameCaseInsensitive() {
        val asc = GalleryLogic.sortPhotos(sample, GallerySort.NAME_ASC)
        assertEquals(
            listOf("FRAMEAI_crop.jpg", "IMG_2023_gunung.jpg",
                "IMG_2024_pantai.jpg", "screenshot-wa.png"),
            asc.map { it.displayName })
        val desc = GalleryLogic.sortPhotos(sample, GallerySort.NAME_DESC)
        assertEquals(asc.reversed().map { it.id }, desc.map { it.id })
    }

    @Test fun sortBySize() {
        assertEquals(listOf(2L, 4L, 1L, 3L),
            GalleryLogic.sortPhotos(sample, GallerySort.SIZE_DESC).map { it.id })
        assertEquals(listOf(3L, 1L, 4L, 2L),
            GalleryLogic.sortPhotos(sample, GallerySort.SIZE_ASC).map { it.id })
    }

    @Test fun sortTieBreakIsDeterministicByIdDesc() {
        val tied = listOf(photo(5, takenMs = 1000), photo(9, takenMs = 1000),
            photo(7, takenMs = 1000))
        assertEquals(listOf(9L, 7L, 5L),
            GalleryLogic.sortPhotos(tied, GallerySort.NEWEST).map { it.id })
        // Urutan masukan tidak memengaruhi hasil.
        assertEquals(listOf(9L, 7L, 5L),
            GalleryLogic.sortPhotos(tied.reversed(), GallerySort.NEWEST).map { it.id })
    }

    // ------------------------------------------------------- filter/search

    @Test fun filterByAlbumAndFavorites() {
        assertEquals(listOf(1L, 4L),
            GalleryLogic.filterPhotos(sample, bucketId = 10).map { it.id })
        assertEquals(listOf(1L, 3L),
            GalleryLogic.filterPhotos(sample, favoritesOnly = true).map { it.id })
        assertEquals(listOf(1L),
            GalleryLogic.filterPhotos(sample, bucketId = 10, favoritesOnly = true)
                .map { it.id })
        assertEquals(sample, GalleryLogic.filterPhotos(sample))
        assertTrue(GalleryLogic.filterPhotos(sample, bucketId = 999).isEmpty())
    }

    @Test fun favoritesHelper() {
        assertEquals(listOf(1L, 3L), GalleryLogic.favorites(sample).map { it.id })
        assertTrue(GalleryLogic.favorites(emptyList()).isEmpty())
    }

    @Test fun searchMatchesNameAlbumAndPath() {
        assertEquals(listOf(1L), GalleryLogic.searchPhotos(sample, "pantai").map { it.id })
        assertEquals(listOf(1L, 4L),
            GalleryLogic.searchPhotos(sample, "camera").map { it.id })
        assertEquals(listOf(2L),
            GalleryLogic.searchPhotos(sample, "screenshots").map { it.id })
        // Nama album dari relativePath saat bucketName kosong.
        assertEquals(listOf(3L), GalleryLogic.searchPhotos(sample, "frame ai").map { it.id })
    }

    @Test fun searchIsCaseInsensitiveAndTokenized() {
        // Pemisah "_"/"-"/"." jadi spasi; semua kata harus cocok (AND).
        assertEquals(listOf(1L),
            GalleryLogic.searchPhotos(sample, "IMG 2024").map { it.id })
        assertEquals(listOf(2L),
            GalleryLogic.searchPhotos(sample, "SCREENSHOT wa").map { it.id })
        assertTrue(GalleryLogic.searchPhotos(sample, "img pantai gunung").isEmpty())
        assertEquals(sample, GalleryLogic.searchPhotos(sample, ""))
        assertEquals(sample, GalleryLogic.searchPhotos(sample, "   "))
        assertTrue(GalleryLogic.searchPhotos(sample, "tidakada").isEmpty())
    }

    @Test fun filterCombinesQuery() {
        assertEquals(listOf(4L),
            GalleryLogic.filterPhotos(sample, bucketId = 10, query = "gunung")
                .map { it.id })
        assertTrue(
            GalleryLogic.filterPhotos(sample, bucketId = 20, query = "gunung").isEmpty())
    }

    // ---------------------------------------------------------------- album

    @Test fun groupAlbumsCountsCoverAndOrder() {
        val albums = GalleryLogic.groupAlbums(sample)
        assertEquals(3, albums.size)
        // Album dengan aktivitas terbaru dulu: Camera (4000), FRAME AI (2000),
        // Screenshots (1000).
        assertEquals(listOf("Camera", "FRAME AI", "Screenshots"), albums.map { it.name })
        val camera = albums[0]
        assertEquals(10L, camera.bucketId)
        assertEquals(2, camera.count)
        assertEquals(4L, camera.coverPhotoId) // foto terbaru jadi sampul
        assertEquals(4000L, camera.latestDateMs)
        assertEquals(
            "content://media/external/images/media/4", camera.coverUriString)
        assertTrue(GalleryLogic.groupAlbums(emptyList()).isEmpty())
    }

    @Test fun groupAlbumsFallbackName() {
        val orphan = listOf(photo(1, bucketId = 0, bucketName = "", relativePath = null))
        val albums = GalleryLogic.groupAlbums(orphan)
        assertEquals(GalleryLogic.FALLBACK_ALBUM_NAME, albums[0].name)
    }

    @Test fun searchAlbumsByNameAndPath() {
        val albums = GalleryLogic.groupAlbums(sample)
        assertEquals(listOf("Camera"),
            GalleryLogic.searchAlbums(albums, "cam").map { it.name })
        assertEquals(listOf("FRAME AI"),
            GalleryLogic.searchAlbums(albums, "pictures frame").map { it.name })
        assertEquals(albums, GalleryLogic.searchAlbums(albums, ""))
        assertTrue(GalleryLogic.searchAlbums(albums, "zzz").isEmpty())
    }

    // ----------------------------------------------------------------- path

    @Test fun normalizeRelativePathCases() {
        assertEquals("DCIM/Camera", GalleryLogic.normalizeRelativePath("DCIM/Camera/"))
        assertEquals("DCIM/Camera", GalleryLogic.normalizeRelativePath("/DCIM//Camera/"))
        assertEquals("Pictures/FRAME AI",
            GalleryLogic.normalizeRelativePath("Pictures/FRAME AI/"))
        assertEquals("DCIM/Camera",
            GalleryLogic.normalizeRelativePath("DCIM\\Camera"))
        assertEquals("", GalleryLogic.normalizeRelativePath(null))
        assertEquals("", GalleryLogic.normalizeRelativePath(""))
        assertEquals("", GalleryLogic.normalizeRelativePath("  /  "))
        assertEquals("Download", GalleryLogic.normalizeRelativePath("./Download/"))
    }

    @Test fun albumNameForPriority() {
        assertEquals("Camera", GalleryLogic.albumNameFor("Camera", "DCIM/Lain/"))
        assertEquals("Camera", GalleryLogic.albumNameFor("  Camera  ", null))
        assertEquals("FRAME AI", GalleryLogic.albumNameFor("", "Pictures/FRAME AI/"))
        assertEquals("Camera", GalleryLogic.albumNameFor(null, "DCIM/Camera"))
        assertEquals(GalleryLogic.FALLBACK_ALBUM_NAME,
            GalleryLogic.albumNameFor("", null))
        assertEquals(GalleryLogic.FALLBACK_ALBUM_NAME,
            GalleryLogic.albumNameFor(null, ""))
    }

    // --------------------------------------------------------------- paging

    @Test fun pageSlicingAndGuards() {
        val photos = (1L..10L).map { photo(it) }
        assertEquals(listOf(1L, 2L, 3L),
            GalleryLogic.page(photos, limit = 3, offset = 0).map { it.id })
        assertEquals(listOf(9L, 10L),
            GalleryLogic.page(photos, limit = 3, offset = 8).map { it.id })
        assertTrue(GalleryLogic.page(photos, limit = 3, offset = 10).isEmpty())
        assertTrue(GalleryLogic.page(photos, limit = 0, offset = 0).isEmpty())
        assertTrue(GalleryLogic.page(photos, limit = -5, offset = 0).isEmpty())
        // Offset negatif diamankan ke 0, tidak melempar.
        assertEquals(listOf(1L, 2L),
            GalleryLogic.page(photos, limit = 2, offset = -3).map { it.id })
        assertTrue(GalleryLogic.page(emptyList(), limit = 5, offset = 0).isEmpty())
    }

    @Test fun dedupeByIdKeepsFirst() {
        val dup = listOf(photo(1, name = "a.jpg"), photo(2), photo(1, name = "b.jpg"))
        val result = GalleryLogic.dedupeById(dup)
        assertEquals(listOf(1L, 2L), result.map { it.id })
        assertEquals("a.jpg", result[0].displayName)
    }

    // ------------------------------------------------------------ selection

    @Test fun toggleAndSelectAll() {
        var selected = emptySet<Long>()
        selected = GalleryLogic.toggleSelection(selected, 3L)
        selected = GalleryLogic.toggleSelection(selected, 5L)
        assertEquals(setOf(3L, 5L), selected)
        selected = GalleryLogic.toggleSelection(selected, 3L)
        assertEquals(setOf(5L), selected)
        assertEquals(setOf(1L, 2L, 3L, 4L), GalleryLogic.selectAllIds(sample))
        assertTrue(GalleryLogic.selectAllIds(emptyList()).isEmpty())
    }

    // --------------------------------------------------------------- format

    @Test fun formatSizeIndonesian() {
        assertEquals("0 B", GalleryLogic.formatSize(0))
        assertEquals("512 B", GalleryLogic.formatSize(512))
        assertEquals("1 KB", GalleryLogic.formatSize(1024))
        assertEquals("1,5 KB", GalleryLogic.formatSize(1536))
        assertEquals("2,4 MB", GalleryLogic.formatSize(2_500_000))
        assertEquals("1 GB", GalleryLogic.formatSize(1024L * 1024 * 1024))
        assertEquals("0 B", GalleryLogic.formatSize(-100))
    }

    @Test fun formatDimensionsCases() {
        assertEquals("4032 × 3024", GalleryLogic.formatDimensions(4032, 3024))
        assertEquals("—", GalleryLogic.formatDimensions(0, 3024))
        assertEquals("—", GalleryLogic.formatDimensions(4032, 0))
    }

    @Test fun effectiveDateAndAspect() {
        assertEquals(3000L, photo(1, takenMs = 3000, modifiedMs = 9000).effectiveDateMs)
        assertEquals(9000L, photo(1, takenMs = 0, modifiedMs = 9000).effectiveDateMs)
        assertEquals(0L, photo(1, takenMs = 0, modifiedMs = 0).effectiveDateMs)
        assertEquals(4f / 3f, photo(1, width = 4000, height = 3000).aspectRatio, 0.001f)
        assertEquals(1f, photo(1, width = 0, height = 0).aspectRatio, 0.001f)
    }

    // ---------------------------------------------------------------- akses

    @Test fun permissionsPerSdk() {
        assertEquals(
            listOf(GalleryAccess.PERMISSION_READ_MEDIA_IMAGES,
                GalleryAccess.PERMISSION_READ_MEDIA_VISUAL_USER_SELECTED),
            GalleryAccess.permissionsToRequest(34))
        assertEquals(
            listOf(GalleryAccess.PERMISSION_READ_MEDIA_IMAGES,
                GalleryAccess.PERMISSION_READ_MEDIA_VISUAL_USER_SELECTED),
            GalleryAccess.permissionsToRequest(35))
        assertEquals(listOf(GalleryAccess.PERMISSION_READ_MEDIA_IMAGES),
            GalleryAccess.permissionsToRequest(33))
        assertEquals(listOf(GalleryAccess.PERMISSION_READ_EXTERNAL_STORAGE),
            GalleryAccess.permissionsToRequest(32))
        assertEquals(listOf(GalleryAccess.PERMISSION_READ_EXTERNAL_STORAGE),
            GalleryAccess.permissionsToRequest(26))
    }

    @Test fun accessLevelPerSdk() {
        val images = GalleryAccess.PERMISSION_READ_MEDIA_IMAGES
        val selected = GalleryAccess.PERMISSION_READ_MEDIA_VISUAL_USER_SELECTED
        val storage = GalleryAccess.PERMISSION_READ_EXTERNAL_STORAGE

        assertEquals(GalleryAccessLevel.FULL,
            GalleryAccess.levelFor(34, setOf(images, selected)))
        assertEquals(GalleryAccessLevel.FULL,
            GalleryAccess.levelFor(34, setOf(images)))
        assertEquals(GalleryAccessLevel.PARTIAL,
            GalleryAccess.levelFor(34, setOf(selected)))
        assertEquals(GalleryAccessLevel.NONE,
            GalleryAccess.levelFor(34, emptySet()))
        // Izin lama tidak memberi akses di API baru.
        assertEquals(GalleryAccessLevel.NONE,
            GalleryAccess.levelFor(34, setOf(storage)))

        assertEquals(GalleryAccessLevel.FULL,
            GalleryAccess.levelFor(33, setOf(images)))
        assertEquals(GalleryAccessLevel.NONE,
            GalleryAccess.levelFor(33, setOf(selected)))
        assertEquals(GalleryAccessLevel.NONE,
            GalleryAccess.levelFor(33, setOf(storage)))

        assertEquals(GalleryAccessLevel.FULL,
            GalleryAccess.levelFor(32, setOf(storage)))
        assertEquals(GalleryAccessLevel.FULL,
            GalleryAccess.levelFor(26, setOf(storage)))
        assertEquals(GalleryAccessLevel.NONE,
            GalleryAccess.levelFor(29, setOf(images)))
    }

    @Test fun featureAvailabilityPerSdk() {
        assertFalse(GalleryAccess.deleteSupported(29))
        assertTrue(GalleryAccess.deleteSupported(30))
        assertFalse(GalleryAccess.favoriteSupported(29))
        assertTrue(GalleryAccess.favoriteSupported(34))
        assertFalse(GalleryAccess.favoriteColumnAvailable(29))
        assertTrue(GalleryAccess.favoriteColumnAvailable(30))
        assertFalse(GalleryAccess.relativePathAvailable(28))
        assertTrue(GalleryAccess.relativePathAvailable(29))
    }
}
