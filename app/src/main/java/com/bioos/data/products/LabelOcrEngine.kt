package com.bioos.data.products

import android.graphics.Bitmap
import com.bioos.domain.products.OcrRows
import com.bioos.domain.products.PosLine
import com.bioos.domain.products.TileOcr
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognizer
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

internal fun Text.positionedLines(): List<PosLine> = textBlocks.flatMap { it.lines }.mapNotNull { line ->
    line.boundingBox?.let { r -> PosLine(line.text, r.left.toFloat(), r.top.toFloat(), r.right.toFloat(), r.bottom.toFloat()) }
}

private suspend fun <T> com.google.android.gms.tasks.Task<T>.awaitResult(): Result<T> = suspendCancellableCoroutine { c ->
    addOnSuccessListener { c.resume(Result.success(it)) }.addOnFailureListener { c.resume(Result.failure(it)) }
}

/**
 * OCR na telefonie (ML Kit, offline): pierwsze przejście po całym zdjęciu i drugie po kafelkach obszaru tabeli powiększonych 2× ([TileOcr]). Jedno miejsce dla ekranu zdjęć etykiety
 * i dla pomiaru czasu w buildzie debug. Bitmapy żyją tylko w pamięci; kafelki i powiększenia są zwalniane od razu.
 */
class LabelOcrEngine(private val recognizer: TextRecognizer) {
    suspend fun recognize(b: Bitmap): Result<OcrOutput> =
        recognizer.process(InputImage.fromBitmap(b, 0)).awaitResult().map { vt ->
            val pos = vt.positionedLines()
            OcrOutput(if (pos.isEmpty()) vt.text else OcrRows.build(pos), pos.map { com.bioos.domain.products.OcrLine(it.text, it.height) }, pos)
        }

    /** Drugie przejście: kafelki z [TileOcr.plan], powiększenie 2×, współrzędne z powrotem do zdjęcia, deduplikacja zakładek; zwraca tekst wierszy. */
    suspend fun recognizeTiles(b: Bitmap, boxes: List<PosLine>): Result<String> = runCatching {
        val all = ArrayList<PosLine>()
        for (r in TileOcr.plan(boxes, b.width, b.height)) {
            val crop = Bitmap.createBitmap(b, r.left, r.top, r.width, r.height)
            val up = Bitmap.createScaledBitmap(crop, r.width * 2, r.height * 2, true)
            try {
                val vt = recognizer.process(InputImage.fromBitmap(up, 0)).awaitResult().getOrThrow()
                vt.textBlocks.flatMap { it.lines }.forEach { l -> l.boundingBox?.let { bb -> all += PosLine(l.text, r.left + bb.left / 2f, r.top + bb.top / 2f, r.left + bb.right / 2f, r.top + bb.bottom / 2f) } }
            } finally { if (crop !== b) crop.recycle(); up.recycle() }
        }
        OcrRows.build(TileOcr.dedupe(all))
    }
}
