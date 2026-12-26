package com.bioos.spike.wake

import com.bioos.TestLab
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.Random
import kotlin.math.sqrt

/**
 * SPIKE A „Hej Bajo” — HARNESS. Dane: syntetyczne nagrania TTS (Windows SAPI, JEDEN polski głos, `tools/wake-spike/make_tts.ps1`) wyłącznie jako PRÓBA DZIAŁANIA HARNESSU (decyzja użytkownika 2026-11-23):
 * wyniki NIE mówią nic o jakości dla prawdziwego głosu, pokoju, okapu ani telewizora. Prawdziwy pomiar: nagrania użytkownika (szablony „Hej Bajo”, W01–W20, N01–N05) w tym samym harnessie.
 * Kryteria wstępne (do rewizji): ≤ 2 fałszywe aktywacje/godz. przy okapie/TV, ≤ 20% pominięć z 1–2 m, RAM ≤ 100 MB, narzut baterii ≤ 3%/godz. Fałszywa aktywacja kosztuje tylko jedno wywołanie modelu, nie zapis.
 */
class WakeSpikeTest {
    private val dir by lazy { TestLab.current.input("wake-spike/wav") }
    private val mfcc = Mfcc()

    private fun wav(f: File): DoubleArray { val b = f.readBytes(); var off = 12; var data = 44
        while (off + 8 <= b.size) { val id = String(b, off, 4); val sz = (b[off + 4].toInt() and 0xFF) or ((b[off + 5].toInt() and 0xFF) shl 8) or ((b[off + 6].toInt() and 0xFF) shl 16) or ((b[off + 7].toInt() and 0xFF) shl 24); if (id == "data") { data = off + 8; break }; off += 8 + sz }
        return DoubleArray((b.size - data) / 2) { ((b[data + 2 * it].toInt() and 0xFF) or (b[data + 2 * it + 1].toInt() shl 8)).toShort().toDouble() } }

    private fun pad(x: DoubleArray, rnd: Random, before: Double = 0.6, after: Double = 0.8): DoubleArray = DoubleArray((before * 16000).toInt()) { rnd.nextGaussian() * 4 } + x + DoubleArray((after * 16000).toInt()) { rnd.nextGaussian() * 4 }
    private fun addNoise(x: DoubleArray, snrDb: Double, rnd: Random): DoubleArray {
        val sp = x.filter { Math.abs(it) > 200 }.let { v -> if (v.isEmpty()) Wake.rms(x) else sqrt(v.sumOf { it * it } / v.size) }   // RMS mowy (ramki głośne), nie całego klipu z ciszą
        val ns = sp / Math.pow(10.0, snrDb / 20); return DoubleArray(x.size) { x[it] + rnd.nextGaussian() * ns }
    }

    private fun scoreClip(templates: List<Template>, clip: DoubleArray): Double {
        val m = WakeMatcher(mfcc, templates); var best = Double.MAX_VALUE; var pos = 0
        while (pos < clip.size) { val n = minOf(1600, clip.size - pos); m.push(clip.copyOfRange(pos, pos + n)).forEach { best = minOf(best, it.second) }; pos += n }   // paczki po 100 ms jak z AudioRecord
        return best
    }

    private data class Roc(val thr: Double, val miss: Double, val faPerHour: Double)

    private fun roc(pos: List<Double>, neg: List<Double>, hoursNeg: Double): List<Roc> {
        val all = (pos + neg).filter { it < Double.MAX_VALUE }.sorted(); val cand = all.indices.filter { it % maxOf(1, all.size / 40) == 0 }.map { all[it] }.distinct()
        return cand.map { t -> Roc(t, pos.count { it >= t }.toDouble() / pos.size, neg.count { it < t } / hoursNeg) }
    }

    @Test fun `harness - szablony TTS, pozytywy, negatywy i szum`() {
        assumeTrue("brak nagran TTS (uruchom tools/wake-spike/make_tts.ps1)", dir.exists() && (dir.listFiles()?.size ?: 0) > 100)
        val rnd = Random(7)
        val files = dir.listFiles()!!.sortedBy { it.name }
        fun tmpl(rate: Int) = Wake.trim(mfcc.compute(wav(File(dir, "poz_PauD_r${rate}_001.wav"))))
        val templates = listOf(-2, 0, 2).map(::tmpl)
        println("SZABLONY: ${templates.map { it.length }} ramek (10 ms) z nagrań 'Hej Bajo' (tempo -2, 0, +2)")
        val templateNames = setOf("poz_PauD_r-2_001.wav", "poz_PauD_r0_001.wav", "poz_PauD_r2_001.wav")
        val posFiles = files.filter { it.name.startsWith("poz_") && it.name !in templateNames }
        val negFiles = files.filter { it.name.startsWith("neg_") }
        val pos = ArrayList<DoubleArray>(); for (f in posFiles) { val x = wav(f); for (s in listOf(0.92, 1.0, 1.08)) pos += pad(Wake.resample(x, s), rnd) }
        val neg = negFiles.map { pad(wav(it), rnd) }
        val hoursNeg = neg.sumOf { it.size } / 16000.0 / 3600.0
        println("DANE: pozytywy ${pos.size} (z ${posFiles.size} nagrań x 3 tempa/wysokości), negatywy ${neg.size} klipów = ${"%.1f".format(hoursNeg * 60)} min")

        val t0 = System.nanoTime()
        val posS = pos.map { scoreClip(templates, it) }; val negS = neg.map { scoreClip(templates, it) }
        val sec = (pos.sumOf { it.size } + neg.sumOf { it.size }) / 16000.0; val cpu = (System.nanoTime() - t0) / 1e9
        println("CZAS: %.1f s CPU (JVM, jeden wątek) na %.0f s audio → RTF %.3f (telefon: inny procesor — NIEZMIERZONE)".format(cpu, sec, cpu / sec))
        fun report(name: String, p: List<Double>, n: List<Double>) {
            println("--- $name: wynik pozytywów min/mediana/maks = %.2f/%.2f/%.2f; negatywów min/mediana = %.2f/%.2f".format(p.min(), p.sorted()[p.size / 2], p.max(), n.min(), n.sorted()[n.size / 2]))
            val r = roc(p, n, hoursNeg)
            println("    próg   pominięcia   fałszywe/godz.")
            r.filterIndexed { i, _ -> i % 2 == 0 }.forEach { println("    %.2f   %5.1f%%      %7.1f".format(it.thr, 100 * it.miss, it.faPerHour)) }
            val ok = r.filter { it.miss <= 0.20 && it.faPerHour <= 2.0 }
            println("    spełnia kryteria wstępne (pominięcia ≤ 20%, fałszywe ≤ 2/godz.): " + if (ok.isEmpty()) "NIE (na tych danych)" else "TAK dla progu ≥ %.2f i < %.2f".format(ok.minOf { it.thr }, ok.maxOf { it.thr }) + "  [rozdzielczość FA przy ${"%.0f".format(hoursNeg * 60)} min audio ≈ ${"%.1f".format(1 / hoursNeg)} /godz. na jedno trafienie]")
        }
        report("czyste", posS, negS)
        val posN = pos.map { addNoise(it, 10.0, rnd) }; val negN = neg.map { addNoise(it, 10.0, rnd) }
        report("biały szum 10 dB SNR", posN.map { scoreClip(templates, it) }, negN.map { scoreClip(templates, it) })
        assertTrue(posS.isNotEmpty() && negS.isNotEmpty() && posS.all { it > 0.0 } )
    }
}
