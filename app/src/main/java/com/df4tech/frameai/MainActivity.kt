package com.df4tech.frameai

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.df4tech.frameai.data.CrashReporter
import com.df4tech.frameai.feature.camera.CameraScreen
import com.df4tech.frameai.feature.camera.CameraViewModel
import com.df4tech.frameai.ui.Glass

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
                CameraScreen(vm)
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
