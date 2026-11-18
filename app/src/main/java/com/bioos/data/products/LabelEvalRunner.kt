package com.bioos.data.products

import android.content.Context
import android.graphics.Bitmap
import com.bioos.domain.products.LabelEval
import com.bioos.domain.products.OcrLine
import com.bioos.domain.products.OcrRows
import com.bioos.domain.products.PosLine
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume

/**
 * Ręczny test odczytu etykiet na zdjęciach z folderu `Android/data/<pakiet>/files/label-eval/<produkt>/` (zdjęcia .jpg/.png + `expected.json` z oczekiwanymi wartościami na 100 g).
 * Używa DOKŁADNIE tej samej ścieżki co ekran „Dodaj ze zdjęć” (OCR ML Kit + parser + scalanie), bez AI i bez wysyłania czegokolwiek. Raport trafia do `label-eval-report.txt` w tym folderze.
 * Zdjęcia nie są częścią repozytorium (patrz tools/label-eval/README.md).
 */
class LabelEvalRunner(private val context: Context) {
    fun root(): File = File(context.getExternalFilesDir(null), "label-eval")

    suspend fun run(onProgress: (String) -> Unit = {}): String = withContext(Dispatchers.Default) {
        val dir = root()
        val products = dir.listFiles { f -> f.isDirectory }?.sortedBy { it.name }.orEmpty()
        if (products.isEmpty()) return@withContext "Brak folderów produktów w ${dir.absolutePath}. Wgraj zdjęcia (tools/label-eval/run.ps1)."
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val results = LinkedHashMap<String, List<LabelEval.FieldScore>>(); val notes = LinkedHashMap<String, String>()
        try {
            for ((i, p) in products.withIndex()) {
                onProgress("${i + 1}/${products.size}: ${p.name}")
                val expectedFile = File(p, "expected.json")
                if (!expectedFile.exists()) { notes[p.name] = "brak expected.json — pominięto"; continue }
                val expected = LabelEval.parseExpected(expectedFile.readText())
                val images = p.listFiles { f -> f.isFile && f.extension.lowercase() in setOf("jpg", "jpeg", "png") }?.sortedBy { it.name }.orEmpty()
                val bitmaps = HashMap<Int, Bitmap>()
                images.forEachIndexed { idx, f -> LabelPhotoFile.decode(f, 2048)?.let { bitmaps[idx + 1] = it } }
                val session = LabelSession(
                    ocr = LabelOcr { id ->
                        val b = bitmaps[id] ?: return@LabelOcr Result.failure(IllegalStateException("brak bitmapy"))
                        val vt = suspendCancellableCoroutine<Result<com.google.mlkit.vision.text.Text>> { c ->
                            recognizer.process(InputImage.fromBitmap(b, 0)).addOnSuccessListener { c.resume(Result.success(it)) }.addOnFailureListener { c.resume(Result.failure(it)) }
                        }
                        vt.map { t ->
                            val pos = t.textBlocks.flatMap { it.lines }.mapNotNull { l -> l.boundingBox?.let { r -> PosLine(l.text, r.left.toFloat(), r.top.toFloat(), r.right.toFloat(), r.bottom.toFloat()) } }
                            OcrOutput(if (pos.isEmpty()) t.text else OcrRows.build(pos), pos.map { OcrLine(it.text, it.height) })
                        }
                    },
                    barcode = LabelBarcodeReader { null }, ai = null, maxPhotos = Int.MAX_VALUE
                )
                for (id in bitmaps.keys.sorted()) session.add(id)
                results[p.name] = LabelEval.score(expected, session.state.value.merged)
                notes[p.name] = "${bitmaps.size} zdjęć"
                bitmaps.values.forEach { it.recycle() }
            }
        } finally { runCatching { recognizer.close() } }
        val report = LabelEval.report(results, notes)
        runCatching { File(dir, "label-eval-report.txt").writeText(report) }
        report
    }
}
