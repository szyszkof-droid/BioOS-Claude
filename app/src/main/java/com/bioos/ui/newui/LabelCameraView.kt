package com.bioos.ui.newui

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Size
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.bioos.data.products.LabelPhotoFile
import com.bioos.data.products.positionedLines
import com.bioos.domain.products.CaptureValue
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.File
import java.util.concurrent.Executors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.delay

@Composable
internal fun ScannerFrame(message: String, table: Boolean, camera: Camera?, warning: Boolean = false) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxWidth(0.86f).fillMaxHeight(if (table) 0.66f else 0.36f)
            .border(2.dp, BioTokens.Accent, RoundedCornerShape(12.dp)))
        Text(message, Modifier.align(Alignment.TopCenter).padding(8.dp)
            .background(BioTokens.Background.copy(alpha = 0.9f), RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp, vertical = 6.dp), color = if (warning) BioTokens.Warn else BioTokens.Text)
        if (camera != null) ScannerCameraControls(camera, Modifier.align(Alignment.BottomCenter).padding(6.dp))
    }
}

@SuppressLint("UnsafeOptInUsageError")
@Composable
internal fun LabelCameraView(onPhoto: (Bitmap, List<CaptureValue>) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val onResult by rememberUpdatedState(onPhoto)
    val previewView = remember(context) { PreviewView(context).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE } }
    val capture = remember(owner) { ImageCapture.Builder().build() }
    val main = remember(context) { ContextCompat.getMainExecutor(context) }
    val files = remember(owner) { Executors.newSingleThreadExecutor() }
    var active by remember(owner) { mutableStateOf(false) }
    var camera by remember(owner) { mutableStateOf<Camera?>(null) }
    var taking by remember(owner) { mutableStateOf(false) }
    var status by remember(owner) { mutableStateOf("Tabela wartości w ramce") }
    var lowLight by remember(owner) { mutableStateOf(false) }
    var captureError by remember(owner) { mutableStateOf<String?>(null) }
    var rows by remember(owner) { mutableStateOf(emptyList<LiveLabelRow>()) }
    var lastReading by remember(owner) { mutableLongStateOf(0L) }
    LaunchedEffect(lastReading) {
        if (lastReading != 0L) {
            delay(1600)
            rows = emptyList()
            status = "Tabela wartości w ramce"
        }
    }

    DisposableEffect(owner, previewView) {
        active = true
        val reader = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
        val resolution = ResolutionStrategy(Size(1280, 960), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)
        val analysis = ImageAnalysis.Builder()
            .setResolutionSelector(ResolutionSelector.Builder().setResolutionStrategy(resolution).build())
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
        val history = LiveLabelHistory()
        val exposure = LabelExposure()
        var nextRead = 0L
        analysis.setAnalyzer(main) { frame ->
            val now = SystemClock.elapsedRealtime()
            val image = frame.image
            if (!active || image == null || now < nextRead) {
                frame.close()
                return@setAnalyzer
            }
            nextRead = now + 650
            val width = previewView.width
            val height = previewView.height
            val transform = previewView.sensorToViewTransform?.let {
                labelToPreview(frame.width, frame.height, frame.imageInfo.rotationDegrees, frame.imageInfo.sensorToBufferTransformMatrix, it)
            }
            try {
                val y = frame.planes[0]
                lowLight = exposure.update(y.buffer, frame.width, frame.height, y.rowStride, y.pixelStride)
                reader.process(InputImage.fromMediaImage(image, frame.imageInfo.rotationDegrees))
                    .continueWith(Dispatchers.Default.asExecutor()) { result ->
                        val labels = liveLabelRows(result.result.positionedLines())
                        if (transform == null) emptyList() else previewRows(labels, transform, width, height)
                    }
                    .addOnCompleteListener { result ->
                        frame.close()
                        if (active && !taking) {
                            val current = if (result.isSuccessful && width == previewView.width && height == previewView.height) result.result else emptyList()
                            rows = history.confirm(current, now)
                            lastReading = if (rows.isEmpty()) 0L else now
                            status = if (rows.isEmpty()) "Tabela wartości w ramce" else "Rozpoznane pola tabeli · ${rows.size} z 4"
                        }
                    }
            } catch (_: IllegalStateException) { frame.close() }
        }
        var provider: ProcessCameraProvider? = null
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            if (!active) return@addListener
            try {
                val cameraProvider = future.get()
                provider = cameraProvider
                camera = try {
                    cameraProvider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture, analysis)
                } catch (_: IllegalArgumentException) {
                    cameraProvider.unbind(preview, capture, analysis)
                    status = "Odczyt tabeli po zrobieniu zdjęcia"
                    cameraProvider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture)
                }
            } catch (_: Exception) {
                status = "! Aparat niedostępny. Można wybrać zdjęcie z galerii."
            }
        }, main)
        onDispose {
            active = false
            analysis.clearAnalyzer()
            provider?.unbind(preview, analysis, capture)
            reader.close()
            files.shutdown()
        }
    }

    Column(Modifier.fillMaxSize().testTag("label_camera"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.weight(1f).fillMaxWidth().clipToBounds().background(BioTokens.Background)) {
            AndroidView({ previewView }, Modifier.fillMaxSize())
            if (!taking) LiveLabelOverlay(rows.map { it.box })
            val warn = lowLight && rows.size < 4 && camera != null && captureError == null
            val message = if (warn) {
                val hint = "! Ciemny obraz. Doświetl etykietę."
                if (rows.isEmpty()) hint else "$hint\n$status"
            } else captureError ?: status
            ScannerFrame(message, table = true, camera = camera, warning = warn)
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            BioButton(if (taking) "Trwa odczyt zdjęcia…" else "Odczytaj tabelę", {
                if (camera == null || taking) return@BioButton
                val file = try { File.createTempFile("label-scan-", ".jpg", context.cacheDir) }
                catch (_: java.io.IOException) { captureError = "! Nie udało się utworzyć pliku zdjęcia."; return@BioButton }
                captureError = null
                val atShutter = rows.map { it.reading }
                taking = true
                capture.targetRotation = previewView.display.rotation
                capture.takePicture(ImageCapture.OutputFileOptions.Builder(file).build(), main, object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                        if (!active) { file.delete(); return }
                        files.execute {
                            val bitmap = try { LabelPhotoFile.decode(file, 2048) }
                                catch (_: RuntimeException) { null }
                                finally { file.delete() }
                            main.execute {
                                if (active) {
                                    taking = false
                                    if (bitmap != null) onResult(bitmap, atShutter) else captureError = "! Nie udało się wczytać zdjęcia."
                                }
                            }
                        }
                    }
                    override fun onError(exception: ImageCaptureException) {
                        file.delete()
                        if (active) { taking = false; captureError = "! Nie udało się zrobić zdjęcia. Można ponowić próbę." }
                    }
                })
            }, Modifier.fillMaxWidth().testTag("label_camera_capture"), enabled = camera != null && !taking)
            BioButton("Wróć do etykiety", onClose, Modifier.fillMaxWidth(), kind = BioButtonKind.GHOST)
        }
    }
}
