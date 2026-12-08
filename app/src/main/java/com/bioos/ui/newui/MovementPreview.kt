package com.bioos.ui.newui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay

@Composable
internal fun MovementPreview(name: String, start: Bitmap, end: Bitmap) {
    var open by rememberSaveable { mutableStateOf(false) }
    BioButton("Podgląd ruchu", { open = true }, Modifier.fillMaxWidth(), kind = BioButtonKind.OUTLINED)
    if (!open) return

    var showStart by rememberSaveable { mutableStateOf(true) }
    var playing by rememberSaveable { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(playing, lifecycle) {
        if (playing) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                delay(1200)
                showStart = !showStart
            }
        }
    }
    val phase = if (showStart) "Faza 1 z 2 · Początek ruchu" else "Faza 2 z 2 · Koniec ruchu"
    AlertDialog(onDismissRequest = { open = false }, containerColor = BioTokens.Surface,
        title = { Text(name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Image((if (showStart) start else end).asImageBitmap(), phase,
                    Modifier.fillMaxWidth().heightIn(max = 260.dp).aspectRatio(1.4f).background(BioTokens.SurfaceRaised),
                    contentScale = ContentScale.Fit)
                Text(phase, style = MaterialTheme.typography.titleMedium)
                BioButton(if (playing) "Wstrzymaj animację" else "Odtwórz animację", { playing = !playing },
                    Modifier.fillMaxWidth())
                BioButton(if (showStart) "Pokaż koniec ruchu" else "Pokaż początek ruchu", {
                    playing = false
                    showStart = !showStart
                }, Modifier.fillMaxWidth(), kind = BioButtonKind.OUTLINED)
            }
        },
        confirmButton = { TextButton({ open = false }) { Text("Zamknij podgląd") } })
}
