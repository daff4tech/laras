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
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.foundation.layout.wrapContentHeight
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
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
import com.df4tech.frameai.core.perf.PerformanceProfile
import com.df4tech.frameai.core.gallery.contentUri
import com.df4tech.frameai.core.gallery.coverUri
import com.df4tech.frameai.ui.GalleryHeaderLogic
import com.df4tech.frameai.ui.GalleryHeaderMode
import com.df4tech.frameai.ui.FrameRadius
import com.df4tech.frameai.ui.Glass
import com.df4tech.frameai.ui.LarasType
import com.df4tech.frameai.ui.IconAction
import com.df4tech.frameai.ui.LarasGlyph
import com.df4tech.frameai.ui.LarasIcon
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
 * Galeri perangkat asli LARAS v1.5.0.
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
 * @param onOpenAppSettings buka pengaturan sistem aplikasi (izin ditolak permanen).
 * @param onBack keluar dari galeri.
 * @param onViewerChanged viewer fullscreen aktif (Main menyembunyikan
 *   island + nav bawah).
 * @param onIslandContext label konteks untuk Dynamic Island.
 */
@Composable
fun GalleryScreen(
    onEditPhoto: (Uri) -> Unit,
    onOpenAppSettings: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onViewerChanged: (Boolean) -> Unit = {},
    onIslandContext: (String) -> Unit = {},
    profile: PerformanceProfile = PerformanceProfile.TINGGI,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val reduceMotion = rememberReduceMotion(profile.reduceAnimations)
    val repository = remember { GalleryRepository(context) }
    val thumbnailLoader = remember(profile.galleryCacheMaxKb) {
        ThumbnailLoader(context, profile.galleryCacheMaxKb) }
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
    var searchOpen by remember { mutableStateOf(false) }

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
        when (GalleryHeaderLogic.backAction(
            viewerOpen = viewerPhotoId != null,
            selectionMode = selectionMode,
            searchOpen = searchOpen,
            albumOpen = selectedAlbum != null,
        )) {
            GalleryHeaderLogic.BackAction.CLOSE_VIEWER -> viewerPhotoId = null
            GalleryHeaderLogic.BackAction.EXIT_SELECTION -> {
                selectionMode = false
                selectedIds = emptySet()
            }
            GalleryHeaderLogic.BackAction.CLOSE_SEARCH -> {
                searchOpen = false
                query = ""
            }
            GalleryHeaderLogic.BackAction.CLOSE_ALBUM -> selectedAlbum = null
            GalleryHeaderLogic.BackAction.EXIT -> onBack()
        }
    }
    BackHandler { handleBack() }

    val viewerIndex = photos.indexOfFirst { it.id == viewerPhotoId }
    val viewerPhoto = photos.getOrNull(viewerIndex)

    // Konteks Dynamic Island + status viewer untuk MainActivity.
    val islandLabel = when {
        selectionMode -> "${selectedIds.size} dipilih"
        searchOpen -> "Cari · ${totalCount ?: photos.size} hasil"
        albumListMode -> "Album · ${albums.size}"
        selectedAlbum != null -> "${selectedAlbum!!.name} · ${selectedAlbum!!.count}"
        tab == GalleryTab.FAVORITES -> "Favorit · ${totalCount ?: photos.size}"
        else -> "Terbaru · ${totalCount ?: photos.size}"
    }
    LaunchedEffect(islandLabel) { onIslandContext(islandLabel) }
    LaunchedEffect(viewerPhotoId != null) { onViewerChanged(viewerPhotoId != null) }
    DisposableEffect(Unit) { onDispose { onViewerChanged(false) } }

    // ---------------------------------------------------------------- UI
    Box(modifier.fillMaxSize().background(Glass.Ink)) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {

            // v1.5.3: judul/jumlah diserap Dynamic Island (overlay di
            // MainActivity); di sini hanya ruang island + SATU baris
            // tab/aksi yang bertransformasi normal/cari/seleksi/album.
            // Sebelumnya: header+subtitle, banner, segmen, judul album,
            // cari+urut, bar seleksi = sampai 6 baris bertumpuk.
            Spacer(Modifier.height(64.dp)) // ruang island: 48 + margin 8 + celah 8
            val headerMode = GalleryHeaderLogic.mode(selectionMode, searchOpen)
            Crossfade(targetState = headerMode,
                animationSpec = tween(if (reduceMotion) 0 else 240),
                label = "galleryHeader") { mode ->
                Row(
                    Modifier.fillMaxWidth().height(Glass.TouchTarget)
                        .padding(horizontal = Glass.SpaceSm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    when (mode) {
                        GalleryHeaderMode.SELECTION -> {
                            IconAction(LarasIcon.CLOSE, "Batal pilih") {
                                selectionMode = false
                                selectedIds = emptySet()
                            }
                            Text("${selectedIds.size} dipilih",
                                color = Glass.TextPrimary, fontSize = LarasType.Title,
                                fontWeight = FontWeight.SemiBold, maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f))
                            TextAction("Semua") { selectAll() }
                            IconAction(LarasIcon.SHARE, "Bagikan",
                                enabled = selectedIds.isNotEmpty()) {
                                sharePhotos(context,
                                    photos.filter { it.id in selectedIds }
                                        .map { it.contentUri() })
                            }
                            IconAction(LarasIcon.TRASH, "Hapus",
                                color = Glass.Danger,
                                enabled = selectedIds.isNotEmpty()) {
                                requestDelete(selectedIds)
                            }
                        }
                        GalleryHeaderMode.SEARCH -> {
                            val focusRequester = remember { FocusRequester() }
                            LaunchedEffect(Unit) {
                                try { focusRequester.requestFocus() }
                                catch (_: Throwable) {}
                            }
                            IconAction(LarasIcon.CHEVRON_LEFT, "Tutup cari") {
                                searchOpen = false
                                query = ""
                            }
                            Box(Modifier.weight(1f)
                                .heightIn(min = Glass.TouchTarget),
                                contentAlignment = Alignment.CenterStart) {
                                if (query.isEmpty()) {
                                    Text("Cari nama / album", color = Glass.TextMuted,
                                        fontSize = LarasType.Title, maxLines = 1,
                                        overflow = TextOverflow.Ellipsis)
                                }
                                BasicTextField(
                                    value = query,
                                    onValueChange = { query = it },
                                    singleLine = true,
                                    textStyle = TextStyle(color = Glass.TextPrimary,
                                        fontSize = LarasType.Title),
                                    cursorBrush = SolidColor(Glass.Accent),
                                    modifier = Modifier.fillMaxWidth()
                                        .focusRequester(focusRequester)
                                        .heightIn(min = Glass.TouchTarget)
                                        .wrapContentHeight(
                                            Alignment.CenterVertically),
                                )
                            }
                            if (query.isNotEmpty()) {
                                IconAction(LarasIcon.CLOSE, "Hapus kata cari") {
                                    query = ""
                                }
                            }
                            SortAction(sort, showSortMenu,
                                onOpen = { showSortMenu = true },
                                onDismiss = { showSortMenu = false },
                                onPick = { sort = it; showSortMenu = false })
                        }
                        GalleryHeaderMode.NORMAL -> {
                            val albumSel = selectedAlbum
                            if (tab == GalleryTab.ALBUMS && albumSel != null) {
                                IconAction(LarasIcon.CHEVRON_LEFT, "Kembali ke album") {
                                    selectedAlbum = null
                                }
                                Text(albumSel.name, color = Glass.TextPrimary,
                                    fontSize = LarasType.Title, fontWeight = FontWeight.SemiBold,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f))
                            } else {
                                BoxWithConstraints(Modifier.weight(1f).height(Glass.TouchTarget)) {
                                    val tabWidth = maxWidth / GalleryTab.values().size
                                    val indicatorX by animateDpAsState(
                                        targetValue = tabWidth * tab.ordinal + Glass.Space12,
                                        animationSpec = if (reduceMotion) tween(0)
                                            else spring(dampingRatio = 0.95f, stiffness = 260f),
                                        label = "tabIndicator")
                                    Row(Modifier.fillMaxSize()) {
                                        GalleryTab.values().forEach { item ->
                                            Box(
                                                Modifier.weight(1f)
                                                    .height(Glass.TouchTarget)
                                                    .semantics {
                                                        contentDescription =
                                                            item.labelId
                                                        role = Role.Tab
                                                        selected = tab == item
                                                    }
                                                    .clickable {
                                                        if (tab != item) {
                                                            tab = item
                                                            selectedAlbum = null
                                                            selectionMode = false
                                                            selectedIds = emptySet()
                                                            viewerPhotoId = null
                                                        }
                                                    },
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Text(item.labelId,
                                                    color = if (tab == item)
                                                        Glass.AccentSoft
                                                    else Glass.TextSecondary,
                                                    fontSize = LarasType.Label,
                                                    // Bobot tetap dua sisi:
                                                    // lebar teks tidak
                                                    // melompat saat pindah
                                                    // tab (pola nav v1.5.6).
                                                    fontWeight =
                                                        FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow =
                                                        TextOverflow.Ellipsis)
                                            }
                                        }
                                    }
                                    Box(Modifier.offset(x = indicatorX)
                                        .align(Alignment.BottomStart)
                                        .width(tabWidth - Glass.Space12 * 2).height(Glass.BorderEmphasis)
                                        .clip(RoundedCornerShape(FrameRadius.PillPercent))
                                        .background(Glass.Accent))
                                }
                            }
                            IconAction(LarasIcon.SEARCH, "Cari") { searchOpen = true }
                            SortAction(sort, showSortMenu,
                                onOpen = { showSortMenu = true },
                                onDismiss = { showSortMenu = false },
                                onPick = { sort = it; showSortMenu = false })
                            IconAction(LarasIcon.PLUS, "Pilih foto") { openPicker() }
                            IconAction(LarasIcon.SELECT, "Pilih banyak") {
                                selectionMode = true
                            }
                        }
                    }
                }
            }
            HairlineDivider()

            // Banner akses sebagian: satu baris ramping kontekstual.
            if (accessLevel == GalleryAccessLevel.PARTIAL) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = Glass.TouchTarget)
                        .background(Glass.SurfaceRaised)
                        .padding(start = Glass.EdgePadding, end = Glass.SpaceSm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Akses sebagian", color = Glass.TextSecondary,
                        fontSize = LarasType.Body, maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f))
                    TextAction("Pilih lagi") { requestPermissions() }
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
                        onTertiary = onOpenAppSettings,
                    )

                    loading && photos.isEmpty() && albums.isEmpty() -> Column(
                        Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        CircularProgressIndicator(
                            color = Glass.Accent,
                            modifier = Modifier.size(Glass.ProgressSize))
                        Spacer(Modifier.height(Glass.SpaceMd))
                        Text("Memuat…", color = Glass.TextMuted, fontSize = LarasType.Body)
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
                                        AlbumRow(album, thumbnailLoader, profile.thumbPx) {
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
                            contentPadding = PaddingValues(start = 0.dp, end = 0.dp, top = 2.dp,
                                bottom = Glass.NavContentClearance + Glass.SpaceSm),
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            items(photos, key = { it.id }) { photo ->
                                PhotoCell(
                                    photo = photo,
                                    loader = thumbnailLoader,
                                    thumbPx = profile.thumbPx,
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
                                    .size(Glass.ProgressSize))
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
                shape = RoundedCornerShape(FrameRadius.Medium),
            ) { Text(data.visuals.message, fontSize = LarasType.Body,
                maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }

        // Viewer fullscreen
        AnimatedVisibility(
            visible = viewerPhoto != null,
            enter = if (reduceMotion) fadeIn(tween(0)) else
                fadeIn(tween(220)) + scaleIn(tween(260), initialScale = 0.96f),
            exit = if (reduceMotion) fadeOut(tween(0)) else
                fadeOut(tween(180)) + scaleOut(tween(200), targetScale = 0.97f),
        ) {
            if (viewerPhoto != null) {
                GalleryViewer(
                    photo = viewerPhoto,
                    loader = thumbnailLoader,
                    thumbPx = profile.thumbPx,
                    previewMaxDim = profile.galleryPreviewMaxDim,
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

/** Aksi urut ringkas: ikon + menu, tanpa baris permanen. */
@Composable
private fun SortAction(
    sort: GallerySort,
    expanded: Boolean,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
    onPick: (GallerySort) -> Unit,
) {
    Box {
        IconAction(LarasIcon.SORT, "Urut: ${sort.labelId}") { onOpen() }
        DropdownMenu(expanded = expanded, onDismissRequest = onDismiss,
            containerColor = Glass.SurfaceRaised,
            shape = RoundedCornerShape(FrameRadius.Medium)) {
            GallerySort.values().forEach { option ->
                DropdownMenuItem(
                    text = {
                        Text(option.labelId,
                            color = if (option == sort) Glass.AccentSoft
                            else Glass.TextPrimary, fontSize = LarasType.BodyLarge)
                    },
                    onClick = { onPick(option) },
                    modifier = Modifier.heightIn(min = Glass.TouchTarget),
                )
            }
        }
    }
}

// ------------------------------------------------------------------ sel

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PhotoCell(
    photo: GalleryPhoto,
    loader: ThumbnailLoader,
    thumbPx: Int = THUMB_PX,
    selected: Boolean,
    selectionMode: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val uri = remember(photo.id) { photo.contentUri() }
    var bitmap by remember(photo.id, thumbPx) {
        mutableStateOf(loader.cached(uri, thumbPx, thumbPx))
    }
    LaunchedEffect(photo.id, thumbPx) {
        if (bitmap == null) bitmap = loader.load(uri, thumbPx, thumbPx)
    }
    val isSelected = selected
    Box(
        Modifier.aspectRatio(1f)
            .background(Glass.SurfaceDeep)
            .then(
                if (selected) Modifier.border(Glass.BorderEmphasis, Glass.Accent)
                else Modifier)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .semantics {
                contentDescription = photo.displayName
                role = Role.Button
                if (selectionMode) this.selected = isSelected
            },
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
            Box(Modifier.align(Alignment.BottomStart)
                    .padding(Glass.SpaceSm).size(Glass.IconSize)
                .clip(CircleShape)
                    .background(Glass.Ink.copy(alpha = Glass.AlphaScrim)),
                contentAlignment = Alignment.Center) {
                LarasGlyph(LarasIcon.STAR_FILLED, Glass.AccentSoft,
                    Modifier.size(12.dp))
            }
        }
        if (selectionMode) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(Glass.SpaceSm)
                    .size(Glass.IconMedium)
                    .clip(CircleShape)
                    .background(if (selected) Glass.Accent
                        else Glass.Ink.copy(alpha = Glass.AlphaScrim))
                    .border(Glass.BorderHairline,
                        if (selected) Glass.Accent else Glass.Hairline, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (selected) {
                    LarasGlyph(LarasIcon.CHECK, Glass.OnAccent, Modifier.size(14.dp))
                }
            }
        }
    }
}

@Composable
private fun AlbumRow(
    album: GalleryAlbum,
    loader: ThumbnailLoader,
    thumbPx: Int = THUMB_PX,
    onClick: () -> Unit,
) {
    val uri = remember(album.coverPhotoId) { album.coverUri() }
    var bitmap by remember(album.coverPhotoId, thumbPx) {
        mutableStateOf(loader.cached(uri, thumbPx, thumbPx))
    }
    LaunchedEffect(album.coverPhotoId, thumbPx) {
        if (bitmap == null) bitmap = loader.load(uri, thumbPx, thumbPx)
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable { onClick() }
            .padding(horizontal = Glass.EdgePadding, vertical = Glass.SpaceSm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(Glass.TouchTarget).clip(RoundedCornerShape(FrameRadius.Small))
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
            Text(album.name, color = Glass.TextPrimary, fontSize = LarasType.Title,
                fontWeight = FontWeight.SemiBold, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            Text("${album.count} foto", color = Glass.TextMuted, fontSize = LarasType.Label)
        }
        LarasGlyph(LarasIcon.CHEVRON_RIGHT, Glass.TextMuted)
    }
}

// ---------------------------------------------------------------- viewer

@Composable
private fun GalleryViewer(
    photo: GalleryPhoto,
    loader: ThumbnailLoader,
    thumbPx: Int = THUMB_PX,
    previewMaxDim: Int = 2048,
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
    var bitmap by remember(photo.id, thumbPx) {
        mutableStateOf<Bitmap?>(loader.cached(uri, thumbPx, thumbPx))
    }
    LaunchedEffect(photo.id, previewMaxDim) {
        loader.loadPreview(uri, previewMaxDim)?.let { bitmap = it }
    }

    // Zoom/pan direset tiap ganti foto.
    var dragX by remember(photo.id) { mutableStateOf(0f) }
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
                            translationX = offset.x + dragX * 0.35f,
                            translationY = offset.y)
                        .transformable(transformState)
                        // Geser horizontal antar foto saat tidak zoom;
                        // detector dalam (setelah transformable) agar
                        // menang di main pass untuk satu jari.
                        .pointerInput(photo.id, scale <= 1f) {
                            if (scale <= 1f) {
                                detectHorizontalDragGestures(
                                    onDragEnd = {
                                        when {
                                            dragX > 90f && hasPrevious -> onPrevious()
                                            dragX < -90f && hasNext -> onNext()
                                        }
                                        dragX = 0f
                                    },
                                    onDragCancel = { dragX = 0f },
                                ) { _, amount -> dragX += amount }
                            }
                        }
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
                modifier = Modifier.align(Alignment.Center)
                    .size(Glass.ProgressSize))
        }

        // Bar atas: tutup + navigasi
        Row(
            Modifier.align(Alignment.TopCenter).fillMaxWidth()
                .background(Glass.Ink.copy(alpha = Glass.AlphaScrimStrong))
                .padding(horizontal = Glass.SpaceSm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconAction(LarasIcon.CLOSE, "Tutup") { onClose() }
            Spacer(Modifier.weight(1f))
            IconAction(LarasIcon.CHEVRON_LEFT, "Foto sebelumnya",
                enabled = hasPrevious) { onPrevious() }
            IconAction(LarasIcon.CHEVRON_RIGHT, "Foto berikutnya",
                enabled = hasNext) { onNext() }
        }

        // Info ringkas + aksi
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .background(Glass.SurfaceDeep.copy(alpha = Glass.AlphaOverlayStrong))
                .navigationBarsPadding()
                .padding(start = Glass.EdgePadding, end = Glass.EdgePadding,
                    top = Glass.SpaceSm, bottom = Glass.SpaceSm),
        ) {
            Text(photo.displayName, color = Glass.TextPrimary, fontSize = LarasType.BodyLarge,
                fontWeight = FontWeight.SemiBold, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            Text(
                listOf(
                    formatPhotoDate(photo.effectiveDateMs),
                    GalleryLogic.formatDimensions(photo.width, photo.height),
                    GalleryLogic.formatSize(photo.sizeBytes),
                    photo.albumName,
                ).joinToString(" • "),
                color = Glass.TextMuted, fontSize = LarasType.Label, maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically) {
                ViewerAction(LarasIcon.PENCIL, "Edit", Glass.AccentSoft) { onEdit() }
                ViewerAction(LarasIcon.SHARE, "Bagikan", Glass.TextPrimary) { onShare() }
                ViewerAction(
                    if (photo.isFavorite) LarasIcon.STAR_FILLED else LarasIcon.STAR,
                    "Favorit",
                    if (photo.isFavorite) Glass.AccentSoft else Glass.TextPrimary,
                ) { onFavorite() }
                ViewerAction(LarasIcon.TRASH, "Hapus", Glass.Danger) { onDelete() }
            }
        }
    }
}

/** Aksi viewer: ikon + label kecil, target 56dp. */
@Composable
private fun ViewerAction(
    icon: LarasIcon, label: String,
    color: androidx.compose.ui.graphics.Color, onClick: () -> Unit,
) {
    Column(
        Modifier.width(72.dp).heightIn(min = Glass.RowHeight)
            .clip(RoundedCornerShape(FrameRadius.Medium))
            .semantics { contentDescription = label; role = Role.Button }
            .clickable { onClick() }
            .padding(vertical = Glass.SpaceSm),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        LarasGlyph(icon, color)
        Spacer(Modifier.height(Glass.SpaceXs))
        Text(label, color = color, fontSize = LarasType.Caption,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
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
        LarasGlyph(LarasIcon.MARK, Glass.Accent,
            Modifier.size(Glass.IconLarge))
        Spacer(Modifier.height(Glass.SpaceMd))
        Text(title, color = Glass.TextSecondary, fontSize = LarasType.Title,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Spacer(Modifier.height(Glass.SpaceLg))
        Button(
            onClick = onPrimary,
            modifier = Modifier.heightIn(min = Glass.ButtonHeight),
            shape = RoundedCornerShape(FrameRadius.Medium),
            colors = ButtonDefaults.buttonColors(
                containerColor = Glass.Accent, contentColor = Glass.OnAccent),
        ) {
            Text(primaryLabel, fontWeight = FontWeight.Bold)
        }
        if (secondaryLabel != null && onSecondary != null) {
            Spacer(Modifier.height(Glass.SpaceSm))
            OutlinedButton(
                onClick = onSecondary,
                modifier = Modifier.heightIn(min = Glass.ButtonHeight),
            shape = RoundedCornerShape(FrameRadius.Medium),
                border = BorderStroke(Glass.BorderHairline, Glass.Hairline),
            ) {
                Text(secondaryLabel, color = Glass.TextPrimary)
            }
        }
        if (tertiaryLabel != null && onTertiary != null) {
            Spacer(Modifier.height(Glass.SpaceSm))
            OutlinedButton(
                onClick = onTertiary,
                modifier = Modifier.heightIn(min = Glass.ButtonHeight),
            shape = RoundedCornerShape(FrameRadius.Medium),
                border = BorderStroke(Glass.BorderHairline, Glass.Hairline),
            ) {
                Text(tertiaryLabel, color = Glass.TextPrimary)
            }
        }
    }
}

// --------------------------------------------------------------- helpers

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
