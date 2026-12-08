package com.bioos.ui.products

import android.annotation.SuppressLint
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.bioos.core.log.BioLog
import com.bioos.domain.products.BarcodeStabilizer
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.Executors

/**
 * Skaner EAN-13 / EAN-8 / UPC-A: CameraX (podgląd + analiza) i ML Kit w wersji wbudowanej (offline, bez Usług Google Play).
 * Kamera działa tylko, gdy ten ekran jest widoczny; po zamknięciu wszystko jest zwalniane. Zdjęcia nie są zapisywane.
 * Kod trafia do [onCode] dopiero po filtrze [BarcodeStabilizer] (poprawna suma kontrolna, 2 odczyty z rzędu).
 */
@Composable
fun BarcodeScanner(onCode: (String) -> Unit, onClose: () -> Unit, window: Boolean = false) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnCode = rememberUpdatedState(onCode)
    var error by remember { mutableStateOf<String?>(null) }
    var camera by remember(lifecycleOwner) { mutableStateOf<Camera?>(null) }
    val previewView = remember { PreviewView(context).apply {
        scaleType = PreviewView.ScaleType.FILL_CENTER
        if (window) implementationMode = PreviewView.ImplementationMode.COMPATIBLE
    } }

    DisposableEffect(lifecycleOwner) {
        val executor = Executors.newSingleThreadExecutor()
        val scanner = BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_EAN_13, Barcode.FORMAT_EAN_8, Barcode.FORMAT_UPC_A).build()
        )
        val stabilizer = BarcodeStabilizer()
        var provider: ProcessCameraProvider? = null
        var active = true
        val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
        val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            if (!active) return@addListener
            try {
                val p = future.get()
                provider = p
                analysis.setAnalyzer(executor) { proxy ->
                    analyze(proxy, scanner, stabilizer) { code ->
                        previewView.post { if (active) currentOnCode.value(code) }
                    }
                }
                camera = p.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
            } catch (e: Exception) {
                BioLog.e("Uruchomienie kamery skanera nie powiodło się", e)
                error = "Nie udało się uruchomić kamery: ${e.message ?: "nieznany błąd"}. Wpisz kod ręcznie."
            }
        }, ContextCompat.getMainExecutor(context))

        onDispose {
            active = false
            analysis.clearAnalyzer()
            provider?.unbind(preview, analysis)
            runCatching { scanner.close() }
            executor.shutdown()
        }
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
        if (window) com.bioos.ui.newui.ScannerFrame(
            message = error ?: "Kod kreskowy w ramce",
            table = false, camera = camera
        ) else Column(Modifier.align(Alignment.TopCenter).padding(16.dp)) {
            Text(
                error ?: "Skieruj aparat na kod kreskowy produktu. Zdjęcia nie są zapisywane.",
                style = MaterialTheme.typography.bodyMedium,
                color = if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
            )
        }
        if (!window) OutlinedButton(onClick = onClose, modifier = Modifier.align(Alignment.BottomCenter).padding(24.dp)) { Text("Zamknij skaner") }
    }
}

@SuppressLint("UnsafeOptInUsageError")
@OptIn(ExperimentalGetImage::class)
private fun analyze(proxy: androidx.camera.core.ImageProxy, scanner: com.google.mlkit.vision.barcode.BarcodeScanner, stabilizer: BarcodeStabilizer, onStable: (String) -> Unit) {
    val media = proxy.image
    if (media == null) { proxy.close(); return }
    scanner.process(InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees))
        .addOnSuccessListener { codes ->
            val now = System.currentTimeMillis()
            val stable = codes.firstNotNullOfOrNull { b -> b.rawValue?.let { stabilizer.offer(it, now) } }
            if (stable != null) onStable(stable)
        }
        .addOnFailureListener { BioLog.e("Odczyt kodu kreskowego nie powiódł się", it) }
        .addOnCompleteListener { proxy.close() }
}
