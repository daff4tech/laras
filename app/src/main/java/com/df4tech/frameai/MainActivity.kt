package com.df4tech.frameai

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.df4tech.frameai.data.CrashReporter
import com.df4tech.frameai.feature.camera.CameraScreen
import com.df4tech.frameai.feature.camera.CameraViewModel
import com.df4tech.frameai.feature.editor.EditorScreen
import com.df4tech.frameai.feature.gallery.GalleryScreen
import com.df4tech.frameai.feature.settings.AboutScreen
import com.df4tech.frameai.feature.settings.SettingsScreen
import com.df4tech.frameai.ui.Glass
import com.df4tech.frameai.ui.GlassToolbar
import com.df4tech.frameai.ui.TextAction
import com.df4tech.frameai.ui.rememberReduceMotion

/** Destinasi utama v1.5.0: Kamera | Galeri | Pengaturan (+ Tentang). */
private enum class Destination { CAMERA, GALLERY, SETTINGS, ABOUT }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashReporter.install(applicationContext)
        val crash = CrashReporter.lastCrash(applicationContext)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                primary = Glass.Accent, onPrimary = Glass.OnAccent,
                secondary = Glass.AccentSoft, onSecondary = Glass.TextPrimary,
                background = Glass.Ink, onBackground = Glass.TextPrimary,
                surface = Glass.DialogContainer, onSurface = Glass.TextPrimary,
                surfaceVariant = Glass.SurfaceRaised,
                onSurfaceVariant = Glass.TextSecondary,
                outline = Glass.Hairline, error = Glass.Danger,
            )) {
                var showCrash by remember { mutableStateOf(crash != null) }
                val vm: CameraViewModel = viewModel()
                val editor by vm.editor.collectAsStateWithLifecycle()
                val models by vm.models.collectAsStateWithLifecycle()
                val modelDownload by vm.modelDownload.collectAsStateWithLifecycle()
                var destination by remember { mutableStateOf(Destination.CAMERA) }
                val reduceMotion = rememberReduceMotion()

                BackHandler(enabled = editor.open) { vm.closeEditor() }
                BackHandler(enabled = !editor.open && destination != Destination.CAMERA) {
                    destination = if (destination == Destination.ABOUT)
                        Destination.SETTINGS else Destination.CAMERA
                }

                Box(Modifier.fillMaxSize()) {
                    Crossfade(targetState = destination,
                        animationSpec = tween(if (reduceMotion) 0 else 220),
                        label = "destination") { dest ->
                        when (dest) {
                            Destination.CAMERA -> CameraScreen(vm,
                                onOpenGallery = { destination = Destination.GALLERY },
                                onOpenSettings = { destination = Destination.SETTINGS })
                            Destination.GALLERY -> GalleryScreen(
                                onEditPhoto = { uri -> vm.openEditor(uri) },
                                onOpenSettings = { destination = Destination.SETTINGS },
                                onBack = { destination = Destination.CAMERA })
                            Destination.SETTINGS -> SettingsScreen(
                                models = models, modelDownload = modelDownload,
                                onResetLearning = { vm.resetLearning() },
                                onDownloadModel = { vm.downloadModel(it) },
                                onDownloadAllModels = { vm.downloadAllModels() },
                                onCancelDownload = { vm.cancelModelDownload() },
                                onDeleteModel = { vm.deleteModel(it) },
                                onOpenAbout = { destination = Destination.ABOUT })
                            Destination.ABOUT -> AboutScreen(
                                onBack = { destination = Destination.SETTINGS })
                        }
                    }
                    // Editor bersama: dibuka dari kamera maupun galeri,
                    // pipeline + simpan yang sama, state terjaga di VM.
                    AnimatedVisibility(visible = editor.open,
                        enter = if (reduceMotion) fadeIn() else
                            slideInVertically(spring(stiffness = 260f)) { it / 6 } + fadeIn(),
                        exit = if (reduceMotion) fadeOut() else
                            slideOutVertically(spring(stiffness = 300f)) { it / 6 } + fadeOut()) {
                        EditorScreen(vm, editor)
                    }
                    // Navigasi bawah kaca melayang (zona jempol), sembunyi
                    // saat editor terbuka agar foto jadi prioritas.
                    if (!editor.open) {
                        GlassToolbar(
                            Modifier.align(Alignment.BottomCenter)
                                .navigationBarsPadding()
                                .padding(horizontal = 56.dp, vertical = 14.dp)
                                .fillMaxWidth()
                        ) {
                            TextAction("Kamera",
                                selected = destination == Destination.CAMERA) {
                                destination = Destination.CAMERA
                            }
                            TextAction("Galeri",
                                selected = destination == Destination.GALLERY) {
                                destination = Destination.GALLERY
                            }
                            TextAction("Atur",
                                selected = destination == Destination.SETTINGS ||
                                    destination == Destination.ABOUT) {
                                destination = Destination.SETTINGS
                            }
                        }
                    }
                }
                if (showCrash && crash != null) {
                    val clipboard = LocalClipboardManager.current
                    AlertDialog(
                        onDismissRequest = { showCrash = false; CrashReporter.clear(applicationContext) },
                        containerColor = Glass.DialogContainer,
                        title = { Text("Crash", color = Glass.TextPrimary) },
                        text = { Text(crash.take(1200), color = Glass.TextSecondary,
                            modifier = Modifier.heightIn(max = 300.dp)
                                .verticalScroll(rememberScrollState())) },
                        confirmButton = {
                            TextButton(onClick = { clipboard.setText(AnnotatedString(crash)) }) { Text("Salin", color = Glass.AccentSoft) }
                        },
                        dismissButton = {
                            TextButton(onClick = { showCrash = false; CrashReporter.clear(applicationContext) }) { Text("Tutup", color = Glass.TextPrimary) }
                        })
                }
            }
        }
    }
}
