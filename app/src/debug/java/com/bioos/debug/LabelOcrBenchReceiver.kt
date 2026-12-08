package com.bioos.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.bioos.core.log.BioLog
import com.bioos.data.products.LabelOcrEngine
import com.bioos.data.products.LabelPhotoFile
import com.bioos.domain.products.LabelTable
import com.bioos.domain.products.TileOcr
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

/**
 * Tylko w buildzie debug: pomiar czasu drugiego przejścia OCR (kafelki 2×) na obrazie z katalogu plików aplikacji (ten sam kod, co ekran zdjęć etykiety).
 * `adb shell run-as com.bioos.platform cp /data/local/tmp/bench.jpg files/bench.jpg`, potem
 * `adb shell am broadcast -a com.bioos.debug.LABEL_OCR_BENCH -n com.bioos.platform/com.bioos.debug.LabelOcrBenchReceiver --es file bench.jpg --ei runs 3`.
 * Wynik w logcat (tag BioOS, „etykieta-bench”). Nic nie jest zapisywane w bazie.
 */
class LabelOcrBenchReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val name = intent.getStringExtra("file") ?: "bench.jpg"; val runs = intent.getIntExtra("runs", 3)
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            try {
                val bmp = LabelPhotoFile.decode(File(context.filesDir, name), 2048) ?: run { BioLog.i("etykieta-bench: brak pliku $name"); return@launch }
                val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                val engine = LabelOcrEngine(recognizer)
                repeat(runs) { i ->
                    val t0 = System.nanoTime()
                    val first = engine.recognize(bmp).getOrThrow()
                    val t1 = System.nanoTime()
                    val plan = TileOcr.plan(first.boxes, bmp.width, bmp.height)
                    val tileText = engine.recognizeTiles(bmp, first.boxes).getOrThrow()
                    val t2 = System.nanoTime()
                    val a = LabelTable.parse(first.text); val b = LabelTable.parse(tileText)
                    val alts = TileOcr.compare(a, b)
                    BioLog.i("etykieta-bench: przebieg=$i bitmapa=${bmp.width}x${bmp.height} pierwsze=${(t1 - t0) / 1_000_000} ms kafelki=${plan.size} (${(t2 - t1) / 1_000_000} ms) razem=${(t2 - t0) / 1_000_000} ms " +
                        "| nasycone pierwsze=${a.per100[com.bioos.domain.products.LabelField.SATURATED]} kafelki=${b.per100[com.bioos.domain.products.LabelField.SATURATED]} podpowiedzi=$alts")
                }
                recognizer.close()
            } catch (e: Throwable) { BioLog.i("etykieta-bench: blad ${e.message}") } finally { pending.finish() }
        }
    }
}
