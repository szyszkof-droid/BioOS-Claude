package com.bioos.domain.voice

import com.bioos.writeNew
import com.bioos.TestLab
import com.bioos.domain.voice.WakeGateMatcher.Rule
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** POMIAR bramki „Hej Bajo” wg `tools/wake-gate/criteria.md` (zamrożone przed pomiarem): czyta transkrypty (`transcribe.py`) i liczy M1–M4 dla reguł R1/R2. Wynik do `wake-gate/wynik_bramka.txt`. */
class WakeGateEvalTest {
    private val dir by lazy { TestLab.current.input("wake-gate") }
    private class T(val name: String, val kind: String, val durMs: Int, val sttMs: Int, val inTok: Int, val outTok: Int, val text: String)
    private fun load(v: String): List<T> = File(dir, "transcripts_$v.tsv").readLines(Charsets.UTF_8).drop(1).filter { it.isNotBlank() }.map { l -> val c = l.split('\t'); T(c[0], c[1], c[2].toInt(), c[3].toInt(), c[4].toInt(), c[5].toInt(), c.getOrElse(6) { "" }) }

    @Test fun `pomiar bramki`() {
        assumeTrue("brak transkryptów", File(dir, "transcripts_gemini.tsv").exists())
        val bgSec = File(dir, "background_seconds.txt").readText().trim().replace(",", ".").toDouble(); val hours = bgSec / 3600.0
        val sb = StringBuilder("BRAMKA „HEJ BAJO” (kryteria zamrożone: tools/wake-gate/criteria.md; nagrania użytkownika, MIC; tło %.0f s = %.1f min)\n".format(bgSec, bgSec / 60))
        for (v in listOf("gemini", "vosk", "vosk-grammar")) {
            val f = File(dir, "transcripts_$v.tsv"); if (!f.exists()) continue
            val all = load(v); val wake = all.filter { it.kind == "W" || it.kind == "WK" }; val bg = all.filter { it.kind == "N" }
            for (rule in Rule.values()) {
                val miss = wake.filterNot { WakeGateMatcher.matches(it.text, rule) }; val fa = bg.filter { WakeGateMatcher.matches(it.text, rule) }
                fun pct(l: List<T>, p: (T) -> Boolean) = l.filter(p).let { s -> if (s.isEmpty()) "—" else "%d z %d (%.0f%%)".format(s.count { x -> x in miss }, s.size, 100.0 * s.count { x -> x in miss } / s.size) }
                val faH = fa.size / hours; val upper = if (fa.isEmpty()) 3 / hours else Double.NaN
                val ok1 = miss.size <= 0.2 * wake.size; val ok2 = faH <= 2.0
                sb.append("\n[$v / $rule] M1 pominięte hasła: ${miss.size} z ${wake.size} (${"%.0f".format(100.0 * miss.size / wake.size)}%) — W ${pct(wake) { it.kind == "W" }}; okap W18–W19 ${pct(wake) { it.name in setOf("W18", "W19") }}; W20 (3 m) ${pct(wake) { it.name == "W20" }}; WK ${pct(wake) { it.kind == "WK" }} => ${if (ok1) "SPEŁNIONE" else "NIESPEŁNIONE"}\n")
                sb.append("   M2 fałszywe aktywacje: ${fa.size} w ${bg.size} segmentach tła => %.1f/h (górna 95%%: %s) => ${if (ok2) "SPEŁNIONE (punkt)" else "NIESPEŁNIONE"}\n".format(faH, if (fa.isEmpty()) "%.0f/h".format(upper) else "n/d"))
                if (fa.isNotEmpty()) sb.append("   fałszywe: " + fa.joinToString(" | ") { "${it.name}: „${it.text.take(60)}”" } + "\n")
                if (miss.isNotEmpty()) sb.append("   pominięte: " + miss.joinToString(" | ") { "${it.name}: „${it.text.take(40)}”" } + "\n")
                sb.append("   DECYZJA (M1 i M2): ${if (ok1 && ok2) "PRZECHODZI" else "bramka WYŁĄCZONA"}\n")
            }
            val lat = (all.map { it.sttMs }.filter { it >= 0 }).sorted(); if (lat.isNotEmpty()) sb.append("[$v] M3 czas STT (komputer): mediana ${lat[lat.size / 2]} ms, P90 ${lat[(lat.size * 0.9).toInt().coerceAtMost(lat.size - 1)]} ms; + cisza kończąca 700 ms => opóźnienie od końca hasła ok. ${lat[lat.size / 2] + 700} ms (mediana)\n")
            if (v == "gemini") {
                val inT = all.sumOf { it.inTok }; val outT = all.sumOf { it.outTok }; val cost = inT * 0.50 / 1e6 + outT * 1.50 / 1e6
                val bgCost = bg.sumOf { it.inTok * 0.50 / 1e6 + it.outTok * 1.50 / 1e6 }
                sb.append("[gemini] M4 koszt: $inT tokenów wejścia + $outT wyjścia = %.4f USD za %d segmentów (%.5f USD/segment); tło: %d segmentów w %.1f min => %.0f segmentów/h => %.2f USD/h tła przy takim natężeniu (model gemini-3.1-flash-lite, audio 0,50 / wyjście 1,50 USD/1 mln tokenów)\n".format(cost, all.size, cost / all.size, bg.size, bgSec / 60, bg.size / hours, bgCost / hours))
                sb.append("[gemini] M5 prywatność: do dostawcy wychodzą WSZYSTKIE segmenty uznane przez VAD za mowę: w tle ${bg.size} segmentów = %.0f s audio z rozmów/telewizora\n".format(bg.sumOf { it.durMs } / 1000.0))
            }
        }
        println(sb); File(TestLab.current.reports("gate"), "wynik_bramka.txt").writeNew(sb.toString(), Charsets.UTF_8)
    }
}
