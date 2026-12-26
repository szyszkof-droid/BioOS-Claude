package com.bioos.domain.voice

import com.bioos.TestLab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.Random
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

/** Detektor mowy śledzący szum (port z laboratorium VAD): granice wypowiedzi, szum, niezależność od rozmiaru paczek, brak fałszywych aktywacji, zgodność z laboratorium na nagraniach TTS. */
class TrackedEndpointDetectorTest {
    private val fs = 16_000

    /** „Mowa”: kilka składowych w paśmie głosu z modulacją amplitudy ok. 4 Hz (sylaby), RMS ≈ [rms]. */
    private fun speech(seconds: Double, rms: Double, seed: Long = 1): ShortArray {
        val n = (seconds * fs).toInt(); val r = Random(seed); val ph = DoubleArray(4) { r.nextDouble() * 2 * PI }; val f = doubleArrayOf(420.0, 870.0, 1530.0, 2650.0)
        val raw = DoubleArray(n) { i -> val t = i.toDouble() / fs; val env = 0.65 + 0.35 * sin(2 * PI * 4.0 * t); env * f.indices.sumOf { k -> sin(2 * PI * f[k] * t + ph[k]) / (k + 1) } }
        val cur = sqrt(raw.sumOf { it * it } / n); return ShortArray(n) { (raw[it] / cur * rms).toInt().coerceIn(-32768, 32767).toShort() }
    }
    private fun white(seconds: Double, rms: Double, seed: Long = 2): ShortArray { val r = Random(seed); return ShortArray((seconds * fs).toInt()) { (r.nextGaussian() * rms).toInt().coerceIn(-32768, 32767).toShort() } }
    /** Szum „brązowy” (energia w niskich częstotliwościach — dudnienie, wentylator): całkowanie białego z upływem. */
    private fun brown(seconds: Double, rms: Double, seed: Long = 3): ShortArray {
        val r = Random(seed); val n = (seconds * fs).toInt(); val x = DoubleArray(n); var y = 0.0
        for (i in 0 until n) { y = 0.995 * y + r.nextGaussian(); x[i] = y }
        val cur = sqrt(x.sumOf { it * it } / n); return ShortArray(n) { (x[it] / cur * rms).toInt().coerceIn(-32768, 32767).toShort() }
    }
    private fun mix(a: ShortArray, b: ShortArray) = ShortArray(maxOf(a.size, b.size)) { ((a.getOrElse(it) { 0 }).toInt() + (b.getOrElse(it) { 0 }).toInt()).coerceIn(-32768, 32767).toShort() }
    private fun concat(vararg parts: ShortArray) = parts.fold(ShortArray(0)) { acc, p -> acc + p }

    private data class Run(val startedAtMs: Double?, val endedAtMs: Double?, val speechEndMs: Double, val events: List<String>)

    private fun run(det: TrackedEndpointDetector, x: ShortArray, chunk: Int): Run {
        val ev = ArrayList<String>(); var started: Double? = null; var ended: Double? = null; var pos = 0
        while (pos < x.size) {
            val n = minOf(chunk, x.size - pos); val e = det.feed(x.copyOfRange(pos, pos + n), n); pos += n
            when (e) { VadEvent.SpeechStarted -> { ev += "start"; started = det.speechStartMs }; is VadEvent.SpeechEnded -> { ev += "end:${e.reason}"; ended = pos * 1000.0 / fs; break }; VadEvent.NoSpeech -> { ev += "nospeech"; break }; VadEvent.None -> Unit }
            if (ended != null) break
        }
        return Run(started, ended, det.speechEndMs, ev)
    }

    @Test fun `mowa zaraz po starcie - od pierwszej ramki, bez gubienia pierwszych slow`() {
        val x = concat(speech(1.5, 2000.0), white(1.6, 20.0, 9))              // mówimy od pierwszej ramki (zaraz po „Start”), mikrofon jeszcze się kalibruje
        val r = run(TrackedEndpointDetector(VadParams()), x, 320)
        assertEquals(listOf("start", "end:SILENCE"), r.events)
        assertTrue("początek wypowiedzi (z oknem głosowania) w pierwszych 0,3 s, a było: ${r.startedAtMs}", r.startedAtMs!! <= 300.0)
        assertEquals("koniec mowy ok. 1,5 s", 1500.0, r.speechEndMs, 150.0)
        // wersja bez progu bezwzględnego (zachowanie sprzed zmiany): szum liczony z mowy zawyża próg i początek ginie albo jest mocno spóźniony
        val old = run(TrackedEndpointDetector(VadParams(speechAbsRms = 1.0e9)), x, 320)
        assertTrue("stare zachowanie: początek ${old.startedAtMs}", old.startedAtMs == null || old.startedAtMs!! > 300.0)
    }

    @Test fun `mowa po cichym poczatku w szumie nadal startuje poprawnie, a szum bez mowy nie startuje`() {
        val r = run(TrackedEndpointDetector(VadParams()), concat(white(0.3, 20.0), speech(1.2, 2500.0), white(1.6, 20.0, 9)), 320)
        assertEquals(listOf("start", "end:SILENCE"), r.events)
        val n = run(TrackedEndpointDetector(VadParams()), white(3.0, 600.0, 4), 320)
        assertTrue("szum głośniejszy niż próg bezwzględny nie jest mową (brak dźwięczności): ${n.events}", "start" !in n.events)
    }

    @Test fun `gotowosc - po kalibracji szumu albo po readyMs przy samych zerach`() {
        val d = TrackedEndpointDetector(VadParams())
        assertFalse(d.ready)
        d.feed(white(0.05, 20.0), (0.05 * fs).toInt()); assertFalse("po 2 ramkach jeszcze nie", d.ready)
        d.feed(white(0.1, 20.0), (0.1 * fs).toInt()); assertTrue("po seedFrames ramek niezerowych gotowe", d.ready)
        val z = TrackedEndpointDetector(VadParams())
        z.feed(ShortArray(fs / 5), fs / 5); assertFalse("200 ms zer: jeszcze nie", z.ready)
        z.feed(ShortArray(fs / 4), fs / 4); assertTrue("po readyMs także przy samych zerach", z.ready)
    }

    @Test fun `czysta wypowiedz - poczatek i koniec w oczekiwanych miejscach`() {
        val x = concat(white(0.5, 20.0), speech(1.5, 2000.0), white(1.6, 20.0, 9))
        val r = run(TrackedEndpointDetector(VadParams()), x, 320)
        assertEquals(listOf("start", "end:SILENCE"), r.events)
        assertEquals("początek ok. 0,5 s", 500.0, r.startedAtMs!!, 200.0)
        assertEquals("koniec mowy ok. 2,0 s", 2000.0, r.speechEndMs, 150.0)
        assertEquals("koniec zgłoszony ok. 700 ms po ostatniej mowie", r.speechEndMs + 700.0, r.endedAtMs!!, 60.0)
    }

    @Test fun `wypowiedz w szumie bialym 10 dB jest wykryta w calosci`() {
        val noise = white(3.6, 950.0); val x = mix(noise, concat(ShortArray((0.5 * fs).toInt()), speech(1.5, 3000.0), ShortArray((1.6 * fs).toInt())))
        val r = run(TrackedEndpointDetector(VadParams()), x, 320)
        assertEquals(listOf("start", "end:SILENCE"), r.events)
        assertTrue("koniec mowy ${r.speechEndMs}", r.speechEndMs in 1850.0..2250.0)
    }

    @Test fun `wypowiedz w szumie brazowym 10 dB jest wykryta`() {
        val x = mix(brown(3.6, 950.0), concat(ShortArray((0.5 * fs).toInt()), speech(1.5, 3000.0), ShortArray((1.6 * fs).toInt())))
        val r = run(TrackedEndpointDetector(VadParams()), x, 320)
        assertEquals(listOf("start", "end:SILENCE"), r.events); assertTrue("koniec mowy ${r.speechEndMs}", r.speechEndMs in 1800.0..2250.0)
    }

    @Test fun `sam szum nie wywoluje mowy - przez minute szumu bialego i brazowego i ciszy zero aktywacji`() {
        for ((name, x) in listOf("biały" to white(60.0, 950.0, 11), "brązowy" to brown(60.0, 950.0, 12), "cisza" to ShortArray(60 * fs))) {
            var starts = 0; var pos = 0
            var det = TrackedEndpointDetector(VadParams())
            while (pos < x.size) {
                val n = minOf(320 * 7, x.size - pos); val e = det.feed(x.copyOfRange(pos, pos + n), n); pos += n
                if (e == VadEvent.SpeechStarted) starts++
                if (e == VadEvent.NoSpeech) det = TrackedEndpointDetector(VadParams())      // jak w aplikacji: kolejne dotknięcie = nowy detektor
            }
            assertEquals("fałszywe aktywacje na szumie '$name'", 0, starts)
        }
    }

    @Test fun `brak mowy po limicie czasu to NoSpeech`() {
        val r = run(TrackedEndpointDetector(VadParams(noSpeechTimeoutMs = 2_000)), white(5.0, 300.0), 320)
        assertEquals(listOf("nospeech"), r.events)
    }

    @Test fun `rozmiar paczek z AudioRecord nie zmienia wyniku`() {
        val x = concat(white(0.5, 30.0), speech(1.2, 2500.0), white(1.6, 30.0, 9))
        val base = run(TrackedEndpointDetector(VadParams()), x, 320)
        for (chunk in listOf(1, 97, 480, 1024, 4096)) {
            val r = run(TrackedEndpointDetector(VadParams()), x, chunk)
            assertEquals("zdarzenia przy paczce $chunk", base.events, r.events)
            assertEquals("początek przy paczce $chunk", base.startedAtMs!!, r.startedAtMs!!, 0.001); assertEquals("koniec mowy przy paczce $chunk", base.speechEndMs, r.speechEndMs, 0.001)
        }
    }

    @Test fun `maksymalna dlugosc wypowiedzi konczy ciagly sygnal`() {
        val r = run(TrackedEndpointDetector(VadParams(maxUtteranceMs = 3_000)), concat(white(0.3, 20.0), speech(8.0, 3000.0)), 320)
        assertTrue(r.events.toString(), r.events == listOf("start", "end:MAX_LENGTH"))
    }

    @Test fun `czulosc przesuwa progi, histereza zostaje (off ponizej on)`() {
        val lo = VadParams.forSettings(700, 0.25); val mid = VadParams.forSettings(700, 1.0); val hi = VadParams.forSettings(700, 4.0)
        assertTrue(hi.trackedMinRms < mid.trackedMinRms && mid.trackedMinRms < lo.trackedMinRms)
        for (p in listOf(lo, mid, hi)) assertTrue("${p.trackedFactorOff} < ${p.trackedFactorOn}", p.trackedFactorOff < p.trackedFactorOn)
        assertEquals(1.7, mid.trackedFactorOn, 1e-9); assertEquals(1.4, mid.trackedFactorOff, 1e-9); assertEquals(10.0, mid.trackedMinRms, 1e-9)
    }

    @Test fun `fabryka - domyslnie detektor sledzacy, RMS na zyczenie`() {
        assertTrue(SpeechDetectors.create(VadParams()) is TrackedEndpointDetector)
        assertTrue(SpeechDetectors.create(VadParams(engine = VadEngine.RMS)) is EndpointDetector)
    }

    // ---------- zgodność z laboratorium (Python): te same nagrania TTS, warianty szumu; test pomijany, gdy pliki laboratorium nie są dostępne ----------
    private val labRoot by lazy { TestLab.current.input("live-spike") }
    private fun wav(f: File): ShortArray { val b = f.readBytes(); val off = 44; return ShortArray((b.size - off) / 2) { ((b[off + 2 * it].toInt() and 0xFF) or (b[off + 2 * it + 1].toInt() shl 8)).toShort() } }
    private fun truth(nr: Int): Pair<Double, Double> {
        val x = wav(File(labRoot, "audio/%02d.wav".format(nr))); val fr = 320; var first = -1; var last = -1
        for (i in 0 until x.size / fr) { var s = 0.0; for (j in 0 until fr) { val v = x[i * fr + j].toDouble(); s += v * v }; if (sqrt(s / fr) > 150.0) { if (first < 0) first = i; last = i } }
        return 0.5 + first * 0.02 to 0.5 + (last + 1) * 0.02
    }

    private fun evalVariant(variant: String, tracked: Boolean): Triple<Int, Int, Int> {
        var hit = 0; var good = 0; var cut = 0
        for (nr in 1..21) {
            val x = wav(File(labRoot, "variants/$variant/%02d.wav".format(nr))); val (ts, te) = truth(nr)
            val det: SpeechDetector = if (tracked) TrackedEndpointDetector(VadParams()) else EndpointDetector(VadParams(engine = VadEngine.RMS))
            var pos = 0; var s = -1.0; var end = -1.0; var done = false
            while (pos < x.size && !done) {
                val n = minOf(320, x.size - pos); val e = det.feed(x.copyOfRange(pos, pos + n), n); pos += n
                when (e) {
                    VadEvent.SpeechStarted -> s = if (det is TrackedEndpointDetector) det.speechStartMs / 1000.0 else pos / 16000.0 - 0.15
                    is VadEvent.SpeechEnded -> { end = if (det is TrackedEndpointDetector) det.speechEndMs / 1000.0 else pos / 16000.0 - 0.7; done = true }
                    else -> Unit
                }
            }
            if (s < 0 || end < 0) continue
            if (s <= te - 0.2 && end >= ts) hit++
            if (s <= ts + 0.6 && end >= te - 0.3 && end <= te + 1.5) good++
            if (end < te - 0.3) cut++
        }
        return Triple(hit, good, cut)
    }

    @Test fun `zgodnosc z laboratorium na nagraniach TTS - czyste i szum`() {
        assumeTrue("brak plików laboratorium VAD", File(labRoot, "variants/clean/01.wav").exists() && File(labRoot, "audio/01.wav").exists())
        val lines = ArrayList<String>()
        for (v in listOf("clean", "pink10", "pink5", "white10")) {
            val (h, g, c) = evalVariant(v, tracked = true); val (h0, g0, c0) = evalVariant(v, tracked = false)
            lines += "  %-7s śledzący: wykryte %2d/21, poprawne granice %2d/21, ucięte %d | RMS (poprzedni): wykryte %2d/21, poprawne %2d/21, ucięte %d".format(v, h, g, c, h0, g0, c0)
            assertTrue("$v: poprawne granice $g/21 (laboratorium: 20/21 w szumie)", g >= 18)
        }
        println("VAD na nagraniach TTS (21 wypowiedzi na wariant):\n" + lines.joinToString("\n"))
    }
}
