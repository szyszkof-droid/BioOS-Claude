package com.bioos.spike.wake

import com.bioos.TestLab
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * SPIKE A „Hej Bajo” na PRAWDZIWYCH nagraniach użytkownika (sesja 2026-11-24, źródło MIC, pliki `*_przetworzony.wav` = to, co dostaje rozpoznawanie).
 * Szablony: W01–W03 (0,5 m). Pozytywy: W04–W20 i WK01–WK05 (klip zawiera „Hej Bajo” + komendę). Negatywy: N03, N04, N05, C01 (bez hasła).
 * Wyniki tylko do raportu (brak asercji o jakości); wydruk z `--info`. Rozdzielczość fałszywych aktywacji: ok. 5 min tła = jedno trafienie to ok. 12/godz.
 */
class WakeRealTest {
    private val dir by lazy { TestLab.current.input("live-spike/nagrania_uzytkownika_3") }
    private val mfcc = Mfcc()
    private fun wav(f: File): DoubleArray { val b = f.readBytes(); var off = 12; var data = 44
        while (off + 8 <= b.size) { val id = String(b, off, 4); val sz = (b[off + 4].toInt() and 0xFF) or ((b[off + 5].toInt() and 0xFF) shl 8) or ((b[off + 6].toInt() and 0xFF) shl 16) or ((b[off + 7].toInt() and 0xFF) shl 24); if (id == "data") { data = off + 8; break }; off += 8 + sz }
        return DoubleArray((b.size - data) / 2) { ((b[data + 2 * it].toInt() and 0xFF) or (b[data + 2 * it + 1].toInt() shl 8)).toShort().toDouble() } }
    private fun clip(n: String) = wav(File(dir, "${n}_przetworzony.wav"))
    private fun score(t: List<Template>, x: DoubleArray): Double {
        val m = WakeMatcher(mfcc, t); var best = Double.MAX_VALUE; var p = 0
        while (p < x.size) { val k = minOf(1600, x.size - p); m.push(x.copyOfRange(p, p + k)).forEach { best = minOf(best, it.second) }; p += k }
        return best
    }

    @Test fun `spike A na nagraniach uzytkownika`() {
        assumeTrue("brak nagrań", File(dir, "W01_przetworzony.wav").exists())
        val tn = listOf("W01", "W02", "W03")
        fun tmpl(n: String) = Wake.trim(mfcc.compute(clip(n)))
        val templates = tn.map(::tmpl)
        println("SZABLONY ${tn}: ${templates.map { it.length }} ramek")
        val pos = (4..20).map { "W%02d".format(it) } + (1..5).map { "WK%02d".format(it) }
        val negs = listOf("N03", "N04", "N05", "C01")
        val ps = pos.associateWith { score(templates, clip(it)) }
        val ns = negs.associateWith { score(templates, clip(it)) }
        println("POZYTYWY (mniejszy = lepsze dopasowanie):"); ps.forEach { (k, v) -> println("  $k %.2f".format(v)) }
        println("NEGATYWY (min wyniku w całym nagraniu):"); ns.forEach { (k, v) -> println("  $k %.2f".format(v)) }
        // samoocena szablonów leave-one-out: każdy z W01–W03 przeciw pozostałym dwóm
        for (h in tn) println("LOO $h: %.2f".format(score(tn.filter { it != h }.map(::tmpl), clip(h))))
        val negMin = ns.values.min(); val negMinutes = negs.sumOf { clip(it).size } / 16000.0 / 60
        println("DANE: negatywy %.1f min".format(negMinutes))
        println("próg   pominięcia(W04–W20, W)  pominięcia(WK)   fałszywe w negatywach (liczba nagrań / godz. ~)")
        val cand = (ps.values + ns.values).sorted().distinct()
        for (t in cand.filterIndexed { i, _ -> i % 2 == 0 }) {
            val w = (4..20).map { ps["W%02d".format(it)]!! }; val wk = (1..5).map { ps["WK%02d".format(it)]!! }
            val fa = ns.values.count { it < t }
            println("%.2f   %5.1f%%   %5.1f%%   %d z %d (%.0f/godz. przy rozdzielczości 1 trafienie na nagranie)".format(t, 100.0 * w.count { it >= t } / w.size, 100.0 * wk.count { it >= t } / wk.size, fa, ns.size, fa / (negMinutes / 60)))
        }
        println("najniższy wynik negatywu: %.2f; pozytywy powyżej tego progu: %d z %d".format(negMin, ps.values.count { it >= negMin }, ps.size))
    }
}
