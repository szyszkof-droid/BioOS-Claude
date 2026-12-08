package com.bioos.domain.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest

/**
 * Odtworzenie 43 nagrań z telefonu (zestaw 1: VOICE_COMMUNICATION, 36 nagrań; zestaw 2: MIC, 7 nagrań) przez TEN SAM detektor co w aplikacji ([TrackedEndpointDetector]) i przez poprzedni ([LegacyTrackedDetector]).
 * Kryteria zamrożone w `tools/vad-replay/criteria.md` (hash w `criteria.sha256`) PRZED pomiarem w Kotlinie. Test pomija się bez nagrań (poza repozytorium; `BIOOS_VAD_DIR`).
 * Tabela per nagranie trafia do `C:\Gry\BioOS-eval\raport_vad_tabela.tsv`. Asercje to STRAŻE REGRESJI na zmierzonych wartościach, nie ocena kryteriów (kryteria niespełnione są w raporcie jawnie).
 */
class VadReplayTest {
    private val fs = 16_000
    private val root = File(System.getenv("BIOOS_VAD_DIR") ?: "C:/Gry/BioOS-eval/live-spike")
    private val critDir = File("../tools/vad-replay")

    private class Seg(val start: Double, val end: Double)
    private class Result(val segs: List<Seg>, val noSpeech: Int)

    private fun readWav(f: File): ShortArray {
        val b = f.readBytes(); var p = 12; var dataOff = 44; var dataLen = b.size - 44
        while (p + 8 <= b.size) {
            val id = String(b, p, 4, Charsets.US_ASCII); val len = (b[p + 4].toInt() and 255) or ((b[p + 5].toInt() and 255) shl 8) or ((b[p + 6].toInt() and 255) shl 16) or ((b[p + 7].toInt() and 255) shl 24)
            if (id == "data") { dataOff = p + 8; dataLen = minOf(len, b.size - dataOff); break }
            p += 8 + len + (len and 1)
        }
        return ShortArray(dataLen / 2) { ((b[dataOff + 2 * it].toInt() and 255) or (b[dataOff + 2 * it + 1].toInt() shl 8)).toShort() }
    }

    /** Tryb ciągły jak w nagrywaniu testowym: po końcu wypowiedzi / braku mowy detektor powstaje od nowa. */
    private fun replay(x: ShortArray, make: () -> SpeechDetector, startOf: (SpeechDetector) -> Double, endOf: (SpeechDetector) -> Double): Result {
        val segs = ArrayList<Seg>(); var noSpeech = 0; var det = make(); var baseMs = 0.0; var pos = 0; var started = false; var startMs = 0.0
        while (pos + 320 <= x.size) {
            val ev = det.feed(x.copyOfRange(pos, pos + 320), 320); pos += 320
            val tMs = pos * 1000.0 / fs
            when (ev) {
                VadEvent.SpeechStarted -> { started = true; startMs = baseMs + startOf(det) }
                is VadEvent.SpeechEnded -> { segs += Seg(startMs, baseMs + endOf(det)); started = false; det = make(); baseMs = tMs }
                VadEvent.NoSpeech -> { noSpeech++; det = make(); baseMs = tMs }
                VadEvent.None -> Unit
            }
        }
        if (started) segs += Seg(startMs, baseMs + endOf(det))
        return Result(segs, noSpeech)
    }

    private fun newDet() = TrackedEndpointDetector(VadParams(silenceMs = 1000))
    private fun oldDet() = LegacyTrackedDetector(LEGACY_PARAMS.copy(silenceMs = 1000))

    /** Wzorzec dla zestawu 1: ramki 20 ms o RMS pełnego pasma > 4, luki < 600 ms scalone, odcinki < 200 ms odrzucone. */
    private fun refFromZeros(x: ShortArray): List<Seg> {
        val n = x.size / 320; val act = BooleanArray(n) { f -> var s = 0.0; for (i in 0 until 320) { val v = x[f * 320 + i].toDouble(); s += v * v }; Math.sqrt(s / 320) > 4 }
        val out = ArrayList<Seg>(); var i = 0
        while (i < n) {
            if (!act[i]) { i++; continue }
            var j = i; var last = i
            while (j < n && (j - last) * 20 < 600) { if (act[j]) last = j; j++ }
            if ((last + 1 - i) * 20 >= 200) out += Seg(i * 20.0, (last + 1) * 20.0)
            i = last + 1
        }
        return out
    }

    private val manual = mapOf("2/L01" to listOf(Seg(200.0, 2400.0)), "2/W17" to listOf(Seg(200.0, 800.0)), "2/W18" to listOf(Seg(100.0, 700.0)))
    private val noSpeechSet = setOf("N01", "N02", "N05")

    @Test fun `kryteria sa zamrozone hashem`() {
        val md = File(critDir, "criteria.md"); val sha = File(critDir, "criteria.sha256")
        assertTrue("brak plików kryteriów", md.exists() && sha.exists())
        val text = md.readText(Charsets.UTF_8).replace("\r\n", "\n")
        val h = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
        assertEquals("kryteria zmienione po zamrożeniu", sha.readText().trim(), h)
    }

    @Test fun `odtworzenie 43 nagran z telefonu - tabela i straze regresji`() {
        val dirs = listOf(1 to File(root, "nagrania_uzytkownika"), 2 to File(root, "nagrania_uzytkownika_2"))
        assumeTrue("brak nagrań (poza repozytorium)", dirs.all { it.second.isDirectory })
        val rows = StringBuilder("zestaw\tnazwa\tdlugosc_s\twzorzec_ms\tnowy_ms\tstary_ms\tstart_nowy\tstart_stary\tkoniec_nowy_err_ms\tuwaga\n")
        var falseNew = 0; var falseOld = 0; var hitNew = 0; var hitOld = 0; var total = 0; var endOk = 0; var endTotal = 0; var n3 = 0; var n4 = 0; var files = 0
        val endBad = ArrayList<String>()
        fun fmt(l: List<Seg>) = l.joinToString(" ") { "${Math.round(it.start)}-${Math.round(it.end)}" }
        for ((set, dir) in dirs) for (f in dir.listFiles { _, nm -> nm.endsWith("_surowy.wav") }!!.sortedBy { it.name }) {
            files++
            val name = f.name.removeSuffix("_surowy.wav"); val x = readWav(f)
            val rn = replay(x, ::newDet, { (it as TrackedEndpointDetector).speechStartMs }, { (it as TrackedEndpointDetector).speechEndMs })
            val ro = replay(x, ::oldDet, { (it as LegacyTrackedDetector).speechStartMs }, { (it as LegacyTrackedDetector).speechEndMs })
            var note = ""; var startN = "-"; var startO = "-"; var endErr = ""
            val key = "$set/$name"
            if (name in noSpeechSet) {
                falseNew += rn.segs.size; falseOld += ro.segs.size; note = "bez mowy: fałszywe starty nowy=${rn.segs.size} stary=${ro.segs.size}"
            } else if (name == "N03" || name == "N04") {
                if (rn.segs.isNotEmpty()) { if (name == "N03") n3++ else n4++ }; note = "TV/rozmowa: starty nowy=${rn.segs.size} stary=${ro.segs.size}"
            } else if (key == "2/W20") {
                note = "granica fizyczna (brak wzorca)"
            } else {
                val ref = manual[key] ?: refFromZeros(x)
                if (ref.isNotEmpty() && (name[0] in "LWC")) {
                    total++
                    fun overlaps(s: List<Seg>, r: Seg) = s.any { it.start <= r.end + 500 && it.end >= r.start - 500 }
                    val okN = overlaps(rn.segs, ref.first()); val okO = overlaps(ro.segs, ref.first())
                    if (okN) hitNew++; if (okO) hitOld++
                    startN = if (okN) "OK" else "BRAK"; startO = if (okO) "OK" else "BRAK"
                    val last = ref.last(); val d = rn.segs.lastOrNull { it.start <= last.end + 500 && it.end >= last.start - 500 }
                    if (d != null) { endTotal++; val e = d.end - last.end; endErr = Math.round(e).toString(); if (Math.abs(e) <= 500) endOk++ else { endBad += "$key($endErr)"; note = "koniec poza ±500 ms (wzorzec niepewny: ogony/echa zestawu 1)" } }
                }
            }
            rows.append("$set\t$name\t${"%.1f".format(x.size / fs.toDouble())}\t${manual[key]?.let { fmt(it) } ?: if (set == 1 && name[0] in "LWC") fmt(refFromZeros(x)) else "-"}\t${fmt(rn.segs)}\t${fmt(ro.segs)}\t$startN\t$startO\t$endErr\t$note\n")
        }
        File("C:/Gry/BioOS-eval/raport_vad_tabela.tsv").takeIf { it.parentFile?.isDirectory == true }?.writeText(rows.toString(), Charsets.UTF_8)
        val summary = "pliki=$files; fałszywe starty (N01,N02,N05): nowy=$falseNew stary=$falseOld; starty L/W/C trafione: nowy=$hitNew stary=$hitOld z $total; koniec ±500 ms: $endOk z $endTotal (poza: $endBad); N03 start=$n3 N04 start=$n4"
        println("VAD_REPLAY $summary")
        File("C:/Gry/BioOS-eval/raport_vad_podsumowanie.txt").takeIf { it.parentFile?.isDirectory == true }?.writeText(summary + "\n", Charsets.UTF_8)
        assertEquals(43, files)
        // STRAŻE REGRESJI na zmierzonych wartościach (kryteria K1–K5 oceniane w raporcie, nie tutaj)
        assertTrue("fałszywe starty w N01/N02/N05: $falseNew (zmierzone 1, poprzedni 7)", falseNew <= 1)
        assertTrue("starty L/W/C trafione: $hitNew z $total (zmierzone 32 z 34)", hitNew >= 32)
        assertTrue("koniec ±500 ms: $endOk z $endTotal (zmierzone 32 z 33)", endOk >= 32)
        assertTrue("nowy detektor nie może mieć więcej fałszywych startów niż poprzedni ($falseNew vs $falseOld)", falseNew <= falseOld)
        assertTrue("nowy detektor nie może trafiać mniej startów niż poprzedni ($hitNew vs $hitOld)", hitNew >= hitOld)
        assertEquals("N03 wykryte jako mowa", 1, n3); assertEquals("N04 wykryte jako mowa", 1, n4)
    }
}
