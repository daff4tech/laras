package com.df4tech.frameai.feature.gallery

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.df4tech.frameai.core.gallery.GalleryAccess
import com.df4tech.frameai.core.gallery.GalleryAccessLevel
import com.df4tech.frameai.core.gallery.GalleryAlbum
import com.df4tech.frameai.core.gallery.GalleryLogic
import com.df4tech.frameai.core.gallery.GalleryPhoto
import com.df4tech.frameai.core.gallery.GalleryRepository
import com.df4tech.frameai.core.gallery.GallerySort
import com.df4tech.frameai.core.gallery.ThumbnailLoader
import com.df4tech.frameai.core.gallery.contentUri
import com.df4tech.frameai.core.gallery.coverUri
import com.df4tech.frameai.ui.Glass
import com.df4tech.frameai.ui.HairlineDivider
import com.df4tech.frameai.ui.Motion
import com.df4tech.frameai.ui.TextAction
import com.df4tech.frameai.ui.rememberReduceMotion
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Galeri perangkat asli FRAME AI v1.5.0.
 *
 * - Segmen Terbaru | Album | Favorit, grid thumbnail, cari, urut,
 *   multi-select (tekan lama), bagikan, hapus & favorit lewat dialog
 *   konfirmasi sistem (API 30+; di bawahnya label jujur, tidak ada
 *   hapus diam-diam), viewer fullscreen dengan pinch zoom.
 * - Izin foto diminta HANYA di layar ini:
 *   API 34+ READ_MEDIA_IMAGES + READ_MEDIA_VISUAL_USER_SELECTED,
 *   API 33 READ_MEDIA_IMAGES, API <= 32 READ_EXTERNAL_STORAGE.
 *   (Manifest harus mendeklarasikannya — lihat laporan integrasi.)
 * - State izin ditolak / akses sebagian / kosong / error selalu punya
 *   jalan keluar: izinkan, Photo Picker, atau pengaturan aplikasi.
 *
 * @param onEditPhoto pengguna memilih foto untuk diedit (dari viewer
 *   atau Photo Picker); parent membuka editor dengan URI ini.
 * @param onOpenSettings buka pengaturan aplikasi (izin ditolak permanen).
 * @param onBack keluar dari galeri.
 */
@Composable
fun GalleryScreen(
    onEditPhoto: (Uri) -> Unit,
    onOpenSettings: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val reduceMotion = rememberReduceMotion()
    val repository = remember { GalleryRepository(context) }
    val thumbnailLoader = remember { ThumbnailLoader(context) }
    val snackbarHostState = remember { SnackbarHostState() }
    val gridState = rememberLazyGridState()

    fun showMessage(text: String) {
        scope.launch { snackbarHostState.showSnackbar(text) }
    }

    // ------------------------------------------------------------ izin
    var accessLevel by remember { mutableStateOf(currentAccessLevel(context)) }
    var permissionAskedOnce by rememberSaveable { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()) {
        permissionAskedOnce = true
        accessLevel = currentAccessLevel(context)
        if (accessLevel == GalleryAccessLevel.NONE) showMessage("Izin foto ditolak.")
    }
    fun requestPermissions() {
        permissionLauncher.launch(
            GalleryAccess.permissionsToRequest(Build.VERSION.SDK_INT).toTypedArray())
    }
    // Minta izin sekali saat pertama masuk galeri; sesudah itu hanya
    // lewat tombol, supaya tidak menagih berulang-ulang.
    LaunchedEffect(Unit) {
        if (accessLevel == GalleryAccessLevel.NONE && !permissionAskedOnce) {
            requestPermissions()
        }
    }
    // Kembali dari Pengaturan / pemilih sebagian: cek ulang akses.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                accessLevel = currentAccessLevel(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Photo Picker: alternatif tanpa izin galeri penuh.
    val pickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) onEditPhoto(uri)
    }
    fun openPicker() {
        try {
            pickerLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        } catch (_: Throwable) {
            showMessage("Pemilih foto tidak tersedia.")
        }
    }

    // ------------------------------------------------------------- state
    var tab by remember { mutableStateOf(GalleryTab.RECENT) }
    var query by rememberSaveable { mutableStateOf("") }
    var debouncedQuery by remember { mutableStateOf("") }
    var sort by remember { mutableStateOf(GallerySort.NEWEST) }
    var showSortMenu by remember { mutableStateOf(false) }

    var photos by remember { mutableStateOf<List<GalleryPhoto>>(emptyList()) }
    var albums by remember { mutableStateOf<List<GalleryAlbum>>(emptyList()) }
    var totalCount by remember { mutableStateOf<Int?>(null) }
    var loading by remember { mutableStateOf(true) }
    var loadingMore by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf(false) }
    var endReached by remember { mutableStateOf(false) }
    var refreshKey by remember { mutableStateOf(0) }

    var selectedAlbum by remember { mutableStateOf<GalleryAlbum?>(null) }
    var selectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var viewerPhotoId by remember { mutableStateOf<Long?>(null) }

    var pendingDeleteIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var pendingFavorite by remember { mutableStateOf<Pair<Long, Boolean>?>(null) }

    val albumListMode = tab == GalleryTab.ALBUMS && selectedAlbum == null
    val bucketFilter: Long? = if (tab == GalleryTab.ALBUMS) selectedAlbum?.bucketId else null
    val favoritesFilter = tab == GalleryTab.FAVORITES

    LaunchedEffect(query) {
        delay(300)
        debouncedQuery = query
    }

    // ------------------------------------------------------- muat halaman
    LaunchedEffect(accessLevel, tab, debouncedQuery, sort, selectedAlbum?.bucketId, refreshKey) {
        if (accessLevel == GalleryAccessLevel.NONE) {
            photos = emptyList()
            albums = emptyList()
            totalCount = null
            loading = false
            return@LaunchedEffect
        }
        loading = true
        loadError = false
        if (albumListMode) {
            repository.loadAlbums()
                .onSuccess { albums = it }
                .onFailure { loadError = true }
        } else {
            repository.loadPhotos(
                limit = PAGE_SIZE, offset = 0, bucketId = bucketFilter,
                favoritesOnly = favoritesFilter, query = debouncedQuery, sort = sort)
                .onSuccess {
                    photos = it
                    endReached = it.size < PAGE_SIZE
                }
                .onFailure {
                    photos = emptyList()
                    loadError = true
                }
            totalCount = repository.countPhotos(bucketFilter, favoritesFilter, debouncedQuery)
                .getOrNull()
        }
        loading = false
    }

    // Paging manual: muat halaman berikut saat mendekati akhir grid.
    val shouldLoadMore by remember {
        derivedStateOf {
            val lastVisible = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            photos.isNotEmpty() && lastVisible >= photos.size - LOAD_MORE_THRESHOLD
        }
    }
    LaunchedEffect(
        shouldLoadMore, photos.size, loading, loadingMore, endReached,
        accessLevel, tab, debouncedQuery, sort, selectedAlbum?.bucketId, refreshKey,
    ) {
        if (!shouldLoadMore || albumListMode || loading || loadingMore || endReached ||
            accessLevel == GalleryAccessLevel.NONE) return@LaunchedEffect
        loadingMore = true
        val before = photos.size
        repository.loadPhotos(
            limit = PAGE_SIZE, offset = before, bucketId = bucketFilter,
            favoritesOnly = favoritesFilter, query = debouncedQuery, sort = sort)
            .onSuccess { page ->
                if (page.isEmpty()) {
                    endReached = true
                } else {
                    photos = GalleryLogic.dedupeById(photos + page)
                    // Halaman penuh tapi semua duplikat: berhenti, jangan loop.
                    if (page.size < PAGE_SIZE || photos.size == before) endReached = true
                }
            }
            .onFailure { endReached = true }
        loadingMore = false
    }

    // ---------------------------------------------- hapus / favorit sistem
    val deleteLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK && pendingDeleteIds.isNotEmpty()) {
            val deleted = pendingDeleteIds
            photos = photos.filterNot { it.id in deleted }
            totalCount = totalCount?.let { (it - deleted.size).coerceAtLeast(0) }
            if (viewerPhotoId in deleted) viewerPhotoId = null
            selectedIds = emptySet()
            selectionMode = false
            showMessage(if (deleted.size == 1) "Foto dihapus." else "${deleted.size} foto dihapus.")
            // Jumlah per album ikut berubah; segarkan diam-diam.
            scope.launch {
                repository.loadAlbums().onSuccess { albums = it }
            }
        } else if (pendingDeleteIds.isNotEmpty()) {
            showMessage("Hapus dibatalkan.")
        }
        pendingDeleteIds = emptySet()
    }
    fun requestDelete(ids: Set<Long>) {
        if (ids.isEmpty()) return
        if (!GalleryAccess.deleteSupported(Build.VERSION.SDK_INT)) {
            showMessage("Hapus butuh Android 11+. Gunakan aplikasi galeri bawaan.")
            return
        }
        val uris = photos.filter { it.id in ids }.map { it.contentUri() }
        val pending = repository.createDeleteRequest(uris)
        if (pending == null) {
            showMessage("Gagal menyiapkan hapus.")
            return
        }
        pendingDeleteIds = ids
        try {
            deleteLauncher.launch(IntentSenderRequest.Builder(pending.intentSender).build())
        } catch (_: Throwable) {
            pendingDeleteIds = emptySet()
            showMessage("Gagal menyiapkan hapus.")
        }
    }

    val favoriteLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()) { result ->
        val target = pendingFavorite
        if (result.resultCode == Activity.RESULT_OK && target != null) {
            val (id, favorite) = target
            photos = photos.map { if (it.id == id) it.copy(isFavorite = favorite) else it }
            if (tab == GalleryTab.FAVORITES && !favorite) {
                photos = photos.filterNot { it.id == id }
                if (viewerPhotoId == id) viewerPhotoId = null
            }
            showMessage(if (favorite) "Ditandai favorit." else "Favorit dilepas.")
        }
        pendingFavorite = null
    }
    fun requestFavorite(photo: GalleryPhoto) {
        if (!GalleryAccess.favoriteSupported(Build.VERSION.SDK_INT)) {
            showMessage("Favorit butuh Android 11+.")
            return
        }
        val target = !photo.isFavorite
        val pending = repository.createFavoriteRequest(listOf(photo.contentUri()), target)
        if (pending == null) {
            showMessage("Gagal mengubah favorit.")
            return
        }
        pendingFavorite = photo.id to target
        try {
            favoriteLauncher.launch(IntentSenderRequest.Builder(pending.intentSender).build())
        } catch (_: Throwable) {
            pendingFavorite = null
            showMessage("Gagal mengubah favorit.")
        }
    }

    fun selectAll() {
        scope.launch {
            // Pilih semua yang cocok filter (bukan hanya halaman tampil),
            // dibatasi MAX_PAGE_SIZE foto pertama.
            val all = repository.loadPhotos(
                limit = GalleryRepository.MAX_PAGE_SIZE, offset = 0,
                bucketId = bucketFilter, favoritesOnly = favoritesFilter,
                query = debouncedQuery, sort = sort).getOrNull()
            if (all.isNullOrEmpty()) {
                selectedIds = GalleryLogic.selectAllIds(photos)
            } else {
                selectedIds = GalleryLogic.selectAllIds(all)
                val total = totalCount ?: all.size
                if (total > all.size) {
                    showMessage("${all.size} foto pertama dipilih.")
                }
            }
        }
    }

    fun handleBack() {
        when {
            viewerPhotoId != null -> viewerPhotoId = null
            selectionMode -> {
                selectionMode = false
                selectedIds = emptySet()
            }
            selectedAlbum != null -> selectedAlbum = null
            else -> onBack()
        }
    }
    BackHandler { handleBack() }

    val viewerIndex = photos.indexOfFirst { it.id == viewerPhotoId }
    val viewerPhoto = photos.getOrNull(viewerIndex)

    // ---------------------------------------------------------------- UI
    Box(modifier.fillMaxSize().background(Glass.Ink)) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {

            // Header
            Row(
                Modifier.fillMaxWidth().padding(horizontal = Glass.SpaceSm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // v1.5.1: tombol Kembali header lama dihapus —
                // navigasi bawah + tombol Back sistem sudah cukup.
                Column(Modifier.weight(1f).padding(start = Glass.SpaceSm)) {
                    Text("Galeri", color = Glass.TextPrimary, fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold)
                    Text(
                        subtitleText(albumListMode, albums.size, totalCount, photos.size,
                            accessLevel),
                        color = Glass.TextMuted, fontSize = 12.sp)
                }
                TextAction("Pilih foto") { openPicker() }
            }

            // Banner akses sebagian (API 34+)
            if (accessLevel == GalleryAccessLevel.PARTIAL) {
                Row(
                    Modifier.fillMaxWidth()
                        .background(Glass.SurfaceRaised)
                        .padding(horizontal = Glass.EdgePadding),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Sebagian foto tampil.", color = Glass.TextSecondary,
                        fontSize = 13.sp, modifier = Modifier.weight(1f))
                    TextAction("Pilih lagi") { requestPermissions() }
                }
                HairlineDivider()
            }

            // Segmen
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    .padding(horizontal = Glass.SpaceMd),
                horizontalArrangement = Arrangement.Center,
            ) {
                GalleryTab.values().forEach { item ->
                    TextAction(item.labelId, selected = tab == item) {
                        if (tab != item) {
                            tab = item
                            selectedAlbum = null
                            selectionMode = false
                            selectedIds = emptySet()
                            viewerPhotoId = null
                        }
                    }
                }
            }
            HairlineDivider()

            // Judul album terpilih
            val albumSel = selectedAlbum
            if (tab == GalleryTab.ALBUMS && albumSel != null) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = Glass.SpaceSm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextAction("‹ Album") { selectedAlbum = null }
                    Text(
                        albumSel.name, color = Glass.TextPrimary, fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold, maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f))
                    Text("${albumSel.count} foto", color = Glass.TextMuted,
                        fontSize = 12.sp)
                }
            }

            // Cari + urut
            Row(
                Modifier.fillMaxWidth()
                    .padding(horizontal = Glass.EdgePadding, vertical = Glass.SpaceSm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = {
                        Text("Cari nama / album", color = Glass.TextMuted, fontSize = 14.sp)
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Glass.Accent,
                        unfocusedBorderColor = Glass.Hairline,
                        focusedContainerColor = Glass.SurfaceDeep,
                        unfocusedContainerColor = Glass.SurfaceDeep,
                        focusedTextColor = Glass.TextPrimary,
                        unfocusedTextColor = Glass.TextPrimary,
                        cursorColor = Glass.Accent,
                        focusedPlaceholderColor = Glass.TextMuted,
                        unfocusedPlaceholderColor = Glass.TextMuted,
                    ),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                )
                Spacer(Modifier.width(Glass.SpaceSm))
                Box {
                    TextAction("${sort.labelId} ▾") { showSortMenu = true }
                    DropdownMenu(
                        expanded = showSortMenu,
                        onDismissRequest = { showSortMenu = false },
                        containerColor = Glass.SurfaceRaised,
                    ) {
                        GallerySort.values().forEach { option ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        option.labelId,
                                        color = if (option == sort) Glass.AccentSoft
                                        else Glass.TextPrimary,
                                        fontSize = 14.sp)
                                },
                                onClick = {
                                    sort = option
                                    showSortMenu = false
                                },
                                modifier = Modifier.heightIn(min = 48.dp),
                            )
                        }
                    }
                }
            }

            // Bar multi-select
            if (selectionMode) {
                Row(
                    Modifier.fillMaxWidth().background(Glass.SurfaceRaised)
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = Glass.SpaceSm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("${selectedIds.size} dipilih", color = Glass.TextPrimary,
                        fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = Glass.SpaceSm))
                    TextAction("Semua") { selectAll() }
                    TextAction("Bagikan", enabled = selectedIds.isNotEmpty()) {
                        sharePhotos(context,
                            photos.filter { it.id in selectedIds }.map { it.contentUri() })
                    }
                    TextAction("Hapus", enabled = selectedIds.isNotEmpty()) {
                        requestDelete(selectedIds)
                    }
                    TextAction("Batal") {
                        selectionMode = false
                        selectedIds = emptySet()
                    }
                }
                HairlineDivider()
            }

            // Konten
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    accessLevel == GalleryAccessLevel.NONE -> GalleryMessageState(
                        title = if (permissionAskedOnce) "Izin foto ditolak."
                        else "Galeri butuh izin foto.",
                        primaryLabel = "Izinkan",
                        onPrimary = { requestPermissions() },
                        secondaryLabel = "Pilih foto",
                        onSecondary = { openPicker() },
                        tertiaryLabel = "Pengaturan",
                        onTertiary = onOpenSettings,
                    )

                    loading && photos.isEmpty() && albums.isEmpty() -> Column(
                        Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        CircularProgressIndicator(
                            color = Glass.Accent, modifier = Modifier.size(28.dp))
                        Spacer(Modifier.height(Glass.SpaceMd))
                        Text("Memuat…", color = Glass.TextMuted, fontSize = 13.sp)
                    }

                    loadError && photos.isEmpty() && albums.isEmpty() -> GalleryMessageState(
                        title = "Gagal memuat galeri.",
                        primaryLabel = "Coba lagi",
                        onPrimary = { refreshKey++ },
                        secondaryLabel = "Pilih foto",
                        onSecondary = { openPicker() },
                    )

                    albumListMode -> {
                        val visibleAlbums = GalleryLogic.searchAlbums(albums, debouncedQuery)
                        if (visibleAlbums.isEmpty()) {
                            GalleryMessageState(
                                title = if (debouncedQuery.isNotBlank())
                                    "Tidak ada album cocok." else "Belum ada album.",
                                primaryLabel = "Pilih foto",
                                onPrimary = { openPicker() },
                            )
                        } else {
                            LazyColumn(Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(
                                    bottom = Glass.NavContentClearance + Glass.SpaceSm)) {
                                visibleAlbums.forEach { album ->
                                    item(key = album.bucketId) {
                                        AlbumRow(album, thumbnailLoader) {
                                            selectedAlbum = album
                                            selectionMode = false
                                            selectedIds = emptySet()
                                        }
                                        HairlineDivider(
                                            Modifier.padding(start = Glass.EdgePadding))
                                    }
                                }
                            }
                        }
                    }

                    photos.isEmpty() -> GalleryMessageState(
                        title = emptyGridText(tab, debouncedQuery),
                        primaryLabel = "Pilih foto",
                        onPrimary = { openPicker() },
                    )

                    else -> {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(3),
                            state = gridState,
                            contentPadding = PaddingValues(start = 2.dp, end = 2.dp, top = 2.dp,
                                bottom = Glass.NavContentClearance + Glass.SpaceSm),
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            items(photos, key = { it.id }) { photo ->
                                PhotoCell(
                                    photo = photo,
                                    loader = thumbnailLoader,
                                    selected = photo.id in selectedIds,
                                    selectionMode = selectionMode,
                                    onClick = {
                                        if (selectionMode) {
                                            selectedIds = GalleryLogic.toggleSelection(
                                                selectedIds, photo.id)
                                        } else {
                                            viewerPhotoId = photo.id
                                        }
                                    },
                                    onLongClick = {
                                        if (!selectionMode) {
                                            selectionMode = true
                                            selectedIds = setOf(photo.id)
                                        } else {
                                            selectedIds = GalleryLogic.toggleSelection(
                                                selectedIds, photo.id)
                                        }
                                    },
                                )
                            }
                        }
                        if (loadingMore) {
                            CircularProgressIndicator(
                                color = Glass.Accent,
                                modifier = Modifier.align(Alignment.BottomCenter)
                                    .padding(bottom = Glass.NavContentClearance + Glass.SpaceMd)
                                    .size(24.dp))
                        }
                    }
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
                .padding(start = Glass.SpaceMd, end = Glass.SpaceMd, top = Glass.SpaceMd,
                    bottom = Glass.SpaceMd + Glass.NavContentClearance),
        ) { data ->
            Snackbar(
                containerColor = Glass.SurfaceRaised,
                contentColor = Glass.TextPrimary,
            ) { Text(data.visuals.message, fontSize = 13.sp) }
        }

        // Viewer fullscreen
        AnimatedVisibility(
            visible = viewerPhoto != null,
            enter = fadeIn(if (reduceMotion) tween(0) else Motion.fadeTween),
            exit = fadeOut(if (reduceMotion) tween(0) else Motion.fadeTween),
        ) {
            if (viewerPhoto != null) {
                GalleryViewer(
                    photo = viewerPhoto,
                    loader = thumbnailLoader,
                    hasPrevious = viewerIndex > 0,
                    hasNext = viewerIndex in 0 until photos.lastIndex,
                    onPrevious = {
                        photos.getOrNull(viewerIndex - 1)?.let { viewerPhotoId = it.id }
                    },
                    onNext = {
                        photos.getOrNull(viewerIndex + 1)?.let { viewerPhotoId = it.id }
                    },
                    onClose = { viewerPhotoId = null },
                    onEdit = { onEditPhoto(viewerPhoto.contentUri()) },
                    onShare = { sharePhotos(context, listOf(viewerPhoto.contentUri())) },
                    onFavorite = { requestFavorite(viewerPhoto) },
                    onDelete = { requestDelete(setOf(viewerPhoto.id)) },
                )
            }
        }
    }
}

private enum class GalleryTab(val labelId: String) {
    RECENT("Terbaru"),
    ALBUMS("Album"),
    FAVORITES("Favorit"),
}

private const val PAGE_SIZE = GalleryRepository.DEFAULT_PAGE_SIZE
private const val LOAD_MORE_THRESHOLD = 24
private const val THUMB_PX = 384

// ------------------------------------------------------------------ sel

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PhotoCell(
    photo: GalleryPhoto,
    loader: ThumbnailLoader,
    selected: Boolean,
    selectionMode: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val uri = remember(photo.id) { photo.contentUri() }
    var bitmap by remember(photo.id) {
        mutableStateOf(loader.cached(uri, THUMB_PX, THUMB_PX))
    }
    LaunchedEffect(photo.id) {
        if (bitmap == null) bitmap = loader.load(uri, THUMB_PX, THUMB_PX)
    }
    Box(
        Modifier.aspectRatio(1f)
            .clip(RoundedCornerShape(4.dp))
            .background(Glass.SurfaceDeep)
            .then(
                if (selected) Modifier.border(2.dp, Glass.Accent, RoundedCornerShape(4.dp))
                else Modifier)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .semantics { contentDescription = photo.displayName },
    ) {
        val bmp = bitmap
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (photo.isFavorite) {
            Text(
                "★", color = Glass.AccentSoft, fontSize = 14.sp,
                modifier = Modifier.align(Alignment.BottomStart)
                    .padding(start = 6.dp, bottom = 4.dp))
        }
        if (selectionMode) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(6.dp).size(24.dp)
                    .clip(CircleShape)
                    .background(if (selected) Glass.Accent else Glass.Ink.copy(alpha = 0.45f))
                    .border(1.dp, if (selected) Glass.Accent else Glass.Hairline, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (selected) {
                    Text("✓", color = Glass.OnAccent, fontSize = 13.sp,
                        fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun AlbumRow(
    album: GalleryAlbum,
    loader: ThumbnailLoader,
    onClick: () -> Unit,
) {
    val uri = remember(album.coverPhotoId) { album.coverUri() }
    var bitmap by remember(album.coverPhotoId) {
        mutableStateOf(loader.cached(uri, THUMB_PX, THUMB_PX))
    }
    LaunchedEffect(album.coverPhotoId) {
        if (bitmap == null) bitmap = loader.load(uri, THUMB_PX, THUMB_PX)
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 72.dp).clickable { onClick() }
            .padding(horizontal = Glass.EdgePadding, vertical = Glass.SpaceSm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(56.dp).clip(RoundedCornerShape(8.dp))
                .background(Glass.SurfaceDeep),
        ) {
            val bmp = bitmap
            if (bmp != null) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Spacer(Modifier.width(Glass.SpaceMd))
        Column(Modifier.weight(1f)) {
            Text(album.name, color = Glass.TextPrimary, fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            Text("${album.count} foto", color = Glass.TextMuted, fontSize = 12.sp)
        }
        Text("›", color = Glass.TextMuted, fontSize = 20.sp)
    }
}

// ---------------------------------------------------------------- viewer

@Composable
private fun GalleryViewer(
    photo: GalleryPhoto,
    loader: ThumbnailLoader,
    hasPrevious: Boolean,
    hasNext: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onClose: () -> Unit,
    onEdit: () -> Unit,
    onShare: () -> Unit,
    onFavorite: () -> Unit,
    onDelete: () -> Unit,
) {
    val uri = remember(photo.id) { photo.contentUri() }
    var bitmap by remember(photo.id) {
        mutableStateOf<Bitmap?>(loader.cached(uri, THUMB_PX, THUMB_PX))
    }
    LaunchedEffect(photo.id) {
        loader.loadPreview(uri)?.let { bitmap = it }
    }

    // Zoom/pan direset tiap ganti foto.
    var scale by remember(photo.id) { mutableStateOf(1f) }
    var offset by remember(photo.id) { mutableStateOf(Offset.Zero) }
    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        scale = (scale * zoomChange).coerceIn(1f, 5f)
        offset = if (scale > 1f) {
            Offset(
                (offset.x + panChange.x).coerceIn(-1200f, 1200f),
                (offset.y + panChange.y).coerceIn(-1200f, 1200f),
            )
        } else Offset.Zero
    }

    Box(Modifier.fillMaxSize().background(Glass.Ink).statusBarsPadding()) {
        val bmp = bitmap
        if (bmp != null) {
            key(photo.id) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = photo.displayName,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                        .graphicsLayer(
                            scaleX = scale, scaleY = scale,
                            translationX = offset.x, translationY = offset.y)
                        .transformable(transformState)
                        .pointerInput(photo.id) {
                            detectTapGestures(onDoubleTap = {
                                if (scale > 1f) {
                                    scale = 1f
                                    offset = Offset.Zero
                                } else {
                                    scale = 2.5f
                                }
                            })
                        },
                )
            }
        } else {
            CircularProgressIndicator(
                color = Glass.Accent,
                modifier = Modifier.align(Alignment.Center).size(28.dp))
        }

        // Bar atas: tutup + navigasi
        Row(
            Modifier.align(Alignment.TopCenter).fillMaxWidth()
                .background(Glass.Ink.copy(alpha = 0.72f))
                .padding(horizontal = Glass.SpaceSm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextAction("‹ Tutup") { onClose() }
            Spacer(Modifier.weight(1f))
            TextAction("‹", enabled = hasPrevious) { onPrevious() }
            TextAction("›", enabled = hasNext) { onNext() }
        }

        // Info ringkas + aksi
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .background(Glass.SurfaceDeep.copy(alpha = 0.94f))
                .navigationBarsPadding()
                .padding(start = Glass.EdgePadding, end = Glass.EdgePadding,
                    top = Glass.SpaceSm,
                    bottom = Glass.SpaceSm + Glass.NavContentClearance),
        ) {
            Text(photo.displayName, color = Glass.TextPrimary, fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            Text(
                listOf(
                    formatPhotoDate(photo.effectiveDateMs),
                    GalleryLogic.formatDimensions(photo.width, photo.height),
                    GalleryLogic.formatSize(photo.sizeBytes),
                    photo.albumName,
                ).joinToString(" • "),
                color = Glass.TextMuted, fontSize = 12.sp, maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextAction("Edit", selected = true) { onEdit() }
                TextAction("Bagikan") { onShare() }
                TextAction(if (photo.isFavorite) "★ Favorit" else "☆ Favorit") { onFavorite() }
                TextAction("Hapus") { onDelete() }
            }
        }
    }
}

// ------------------------------------------------------------ state pesan

@Composable
private fun GalleryMessageState(
    title: String,
    primaryLabel: String,
    onPrimary: () -> Unit,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
    tertiaryLabel: String? = null,
    onTertiary: (() -> Unit)? = null,
) {
    Column(
        Modifier.fillMaxSize().padding(start = Glass.SpaceXl, end = Glass.SpaceXl,
            top = Glass.SpaceXl, bottom = Glass.SpaceXl + Glass.NavContentClearance),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, color = Glass.TextSecondary, fontSize = 15.sp)
        Spacer(Modifier.height(Glass.SpaceLg))
        Button(
            onClick = onPrimary,
            modifier = Modifier.heightIn(min = 52.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = Glass.Accent, contentColor = Glass.OnAccent),
        ) {
            Text(primaryLabel, fontWeight = FontWeight.Bold)
        }
        if (secondaryLabel != null && onSecondary != null) {
            Spacer(Modifier.height(Glass.SpaceSm))
            OutlinedButton(
                onClick = onSecondary,
                modifier = Modifier.heightIn(min = 52.dp),
                border = BorderStroke(1.dp, Glass.Hairline),
            ) {
                Text(secondaryLabel, color = Glass.TextPrimary)
            }
        }
        if (tertiaryLabel != null && onTertiary != null) {
            Spacer(Modifier.height(Glass.SpaceSm))
            OutlinedButton(
                onClick = onTertiary,
                modifier = Modifier.heightIn(min = 52.dp),
                border = BorderStroke(1.dp, Glass.Hairline),
            ) {
                Text(tertiaryLabel, color = Glass.TextPrimary)
            }
        }
    }
}

// --------------------------------------------------------------- helpers

private fun subtitleText(
    albumListMode: Boolean,
    albumCount: Int,
    totalCount: Int?,
    loadedCount: Int,
    accessLevel: GalleryAccessLevel,
): String {
    val base = if (albumListMode) "$albumCount album"
    else "${totalCount ?: loadedCount} foto"
    return if (accessLevel == GalleryAccessLevel.PARTIAL) "$base • sebagian" else base
}

private fun emptyGridText(tab: GalleryTab, query: String): String = when {
    query.isNotBlank() -> "Tidak ada foto cocok."
    tab == GalleryTab.FAVORITES &&
        !GalleryAccess.favoriteSupported(Build.VERSION.SDK_INT) ->
        "Favorit butuh Android 11+."
    tab == GalleryTab.FAVORITES -> "Belum ada foto favorit."
    tab == GalleryTab.ALBUMS -> "Album kosong."
    else -> "Belum ada foto."
}

private fun grantedPermissions(context: Context): Set<String> =
    GalleryAccess.permissionsToRequest(Build.VERSION.SDK_INT)
        .filter {
            ContextCompat.checkSelfPermission(context, it) ==
                PackageManager.PERMISSION_GRANTED
        }
        .toSet()

private fun currentAccessLevel(context: Context): GalleryAccessLevel =
    GalleryAccess.levelFor(Build.VERSION.SDK_INT, grantedPermissions(context))

private fun formatPhotoDate(ms: Long): String =
    if (ms <= 0L) "—"
    else SimpleDateFormat("d MMM yyyy • HH.mm", Locale("id", "ID")).format(Date(ms))

/** Bagikan satu/banyak foto lewat chooser sistem, grant baca disertakan. */
private fun sharePhotos(context: Context, uris: List<Uri>) {
    if (uris.isEmpty()) return
    try {
        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                type = "image/*"
                putExtra(Intent.EXTRA_STREAM, uris[0])
            }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "image/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
            }
        }
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        // ClipData memastikan grant baca terbawa untuk semua URI.
        val clip = ClipData("Foto", arrayOf("image/*"), ClipData.Item(uris[0]))
        uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
        intent.clipData = clip
        context.startActivity(Intent.createChooser(intent, "Bagikan foto"))
    } catch (_: Throwable) {
        // Tidak ada aplikasi tujuan / URI kedaluwarsa: diam, jangan crash.
    }
}
