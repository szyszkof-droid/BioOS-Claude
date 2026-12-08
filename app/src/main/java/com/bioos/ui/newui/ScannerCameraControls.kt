package com.bioos.ui.newui

import androidx.camera.core.Camera
import androidx.camera.core.TorchState
import androidx.camera.core.ZoomState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Observer
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.common.util.concurrent.ListenableFuture
import java.util.concurrent.ExecutionException

@Composable
internal fun ScannerCameraControls(camera: Camera, modifier: Modifier = Modifier) {
    val info = camera.cameraInfo
    val owner = LocalLifecycleOwner.current
    val main = ContextCompat.getMainExecutor(LocalContext.current)
    var zoom by remember(camera) { mutableStateOf(info.zoomState.value) }
    var torchOn by remember(camera) { mutableStateOf(info.torchState.value == TorchState.ON) }
    var error by remember(camera) { mutableStateOf<String?>(null) }

    DisposableEffect(camera, owner) {
        val zoomObserver = Observer<ZoomState> { zoom = it }
        val torchObserver = Observer<Int> { torchOn = it == TorchState.ON }
        info.zoomState.observe(owner, zoomObserver)
        info.torchState.observe(owner, torchObserver)
        onDispose {
            info.zoomState.removeObserver(zoomObserver)
            info.torchState.removeObserver(torchObserver)
        }
    }

    fun check(result: ListenableFuture<Void>, failure: String) {
        error = null
        result.addListener({
            if (!result.isCancelled) {
                try {
                    result.get()
                } catch (e: ExecutionException) {
                    if (e.cause !is androidx.camera.core.CameraControl.OperationCanceledException) error = failure
                }
            }
        }, main)
    }

    Column(modifier.background(BioTokens.Background.copy(alpha = 0.9f), BioTokens.shapes.small)
        .padding(horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        error?.let { Text(it, color = BioTokens.Warn) }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (ratio in listOf(1f, 2f, 5f)) {
                FilterChip(
                    selected = zoom?.zoomRatio == ratio,
                    onClick = { check(camera.cameraControl.setZoomRatio(ratio), "! Nie udało się zmienić zbliżenia.") },
                    label = { Text("${ratio.toInt()}×") },
                    enabled = zoom?.let { ratio in it.minZoomRatio..it.maxZoomRatio } == true,
                    modifier = Modifier.heightIn(min = BioTokens.MinTouch)
                )
            }
            FilterChip(
                selected = torchOn,
                onClick = { check(camera.cameraControl.enableTorch(!torchOn), "! Nie udało się przełączyć lampy.") },
                enabled = info.hasFlashUnit(),
                label = { Text("Lampa") },
                modifier = Modifier.heightIn(min = BioTokens.MinTouch)
            )
        }
    }
}
