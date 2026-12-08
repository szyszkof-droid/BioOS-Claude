package com.bioos.data.voice

import com.bioos.domain.voice.AudioClip
import com.bioos.domain.voice.AudioLossReason
import com.bioos.domain.voice.CaptureEvent
import com.bioos.domain.voice.CaptureSource
import com.bioos.domain.voice.ClipNormalizer
import com.bioos.domain.voice.DiagKind
import com.bioos.domain.voice.DiagPlan
import com.bioos.domain.voice.MicCapture
import com.bioos.domain.voice.VadParams
import com.bioos.domain.voice.VoiceSettings
import com.bioos.domain.voice.Wav
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.math.sin

/** Nagrywanie testowe do pliku: plan zgodny z listą do nagrania, ta sama ścieżka audio co rozmowa, dwa warianty pliku + opis, bez wysyłania, usuwanie. */
class DiagRecorderTest {
    @get:Rule val tmp = TemporaryFolder()

    private class FakeCapture : MicCapture {
        var refuse: AudioLossReason? = null
        var clip: AudioClip? = null
        var timeline: List<String> = emptyList()
        var lastVad: VadParams? = null; var lastSource: CaptureSource? = null; var lastContinuous: Boolean? = null
        var onEvent: ((CaptureEvent) -> Unit)? = null
        var stops = 0
        override fun start(vad: VadParams, source: CaptureSource, continuous: Boolean, onEvent: (CaptureEvent) -> Unit): AudioLossReason? {
            lastVad = vad; lastSource = source; lastContinuous = continuous
            if (refuse != null) return refuse
            this.onEvent = onEvent; return null
        }
        override fun stop() { stops++ }
        override fun takeClip(): AudioClip? = null
        override fun stopAndTake(): AudioClip? { stops++; return clip }
        override fun takeTimeline(): List<String> = timeline.also { timeline = emptyList() }
    }

    private fun tone(amp: Double, ms: Int = 1000): AudioClip {
        val n = 16 * ms; val b = ByteArray(n * 2)
        for (i in 0 until n) { val v = (amp * sin(i * 0.3)).toInt(); b[2 * i] = (v and 0xFF).toByte(); b[2 * i + 1] = ((v shr 8) and 0xFF).toByte() }
        return AudioClip(b, 16_000)
    }

    private val dir get() = File(tmp.root, "diag")
    private fun rig(settings: VoiceSettings = VoiceSettings(), cap: FakeCapture = FakeCapture()): Pair<DiagRecorder, FakeCapture> =
        DiagRecorder(cap, DiagFiles(dir), { settings }, { 5_000L }, { 1_700_000_000_000L }) to cap

    // ---------- plan ----------

    @Test fun `plan ma 29 nagran w kolejnosci sesji`() {
        val names = DiagPlan.items.map { it.name }
        assertEquals((1..20).map { "W%02d".format(it) } + (1..5).map { "WK%02d".format(it) } + listOf("N03", "N04", "N05", "C01"), names)
        assertEquals(29, names.size); assertEquals(names.size, names.toSet().size)
        assertEquals(20, DiagPlan.items.count { it.kind == DiagKind.WAKE }); assertEquals(5, DiagPlan.items.count { it.kind == DiagKind.COMMAND })
        assertEquals(3, DiagPlan.items.count { it.kind == DiagKind.NOISE }); assertEquals(1, DiagPlan.items.count { it.kind == DiagKind.CONTINUOUS })
    }

    @Test fun `opisy zawieraja tekst odleglosc i warunek`() {
        val w1 = DiagPlan.byName("W01")!!.instruction
        assertTrue(w1, w1.contains("Hej Bajo") && w1.contains("0,5 m") && w1.contains("okap wyłączony"))
        assertTrue(DiagPlan.byName("W18")!!.instruction.contains("okap WŁĄCZONY"))
        assertTrue(DiagPlan.byName("W20")!!.instruction.contains("3 m") && DiagPlan.byName("W20")!!.instruction.contains("CICHO"))
        assertTrue(DiagPlan.byName("WK01")!!.instruction.contains("dodaj dwa jajka"))
        assertTrue(DiagPlan.byName("N03")!!.instruction.contains("telewizor WŁĄCZONY"))
        assertNull(DiagPlan.byName("L01")); assertNull(DiagPlan.byName("X01"))
    }

    // ---------- ta sama ścieżka audio ----------

    @Test fun `nagrywanie uzywa tych samych parametrow VAD i zrodla co rozmowa, w trybie ciaglym`() {
        val s = VoiceSettings(audioSource = CaptureSource.VOICE_COMMUNICATION, sensitivity = 2.0, silenceMs = 1100)
        val (rec, cap) = rig(s)
        assertNull(rec.start(DiagPlan.byName("W01")!!))
        assertEquals(CaptureSource.VOICE_COMMUNICATION, cap.lastSource); assertEquals(true, cap.lastContinuous)
        assertEquals(VadParams.forSettings(1100, 2.0), cap.lastVad)       // dokładnie to, co silnik rozmowy przekazuje do przechwytywania
    }

    // ---------- zapis ----------

    @Test fun `stop zapisuje plik surowy, przetworzony i opis, a przetworzony to wyrownanie surowego`() {
        val (rec, cap) = rig(VoiceSettings(audioSource = CaptureSource.MIC))
        val raw = tone(1000.0, 1200); cap.clip = raw
        cap.timeline = listOf("300\tPOCZĄTEK MOWY\tpoziom -40 dBFS, próg -45 dBFS, szum -60 dBFS", "900\tKONIEC MOWY (SILENCE)\tpoziom -55 dBFS, próg -45 dBFS, szum -60 dBFS")
        assertNull(rec.start(DiagPlan.byName("W05")!!))
        val msg = rec.stop()
        assertTrue(msg, msg.startsWith("Zapisano W05"))
        val rawBack = Wav.decode(File(dir, "W05_surowy.wav").readBytes())!!
        val procBack = Wav.decode(File(dir, "W05_przetworzony.wav").readBytes())!!
        assertTrue("surowy = to, co dało źródło", raw.pcm.contentEquals(rawBack.pcm))
        assertTrue("przetworzony = wyrównana głośność jak w rozmowie", ClipNormalizer.normalize(raw).clip.pcm.contentEquals(procBack.pcm))
        val info = File(dir, "W05_opis.txt").readText(Charsets.UTF_8)
        assertTrue(info, info.contains("źródło dźwięku: MIC") && info.contains("W05") && info.contains("1200 ms") && info.contains("POCZĄTEK MOWY") && info.contains("KONIEC MOWY"))
        assertEquals(setOf("W05"), rec.state.value.saved); assertNull(rec.state.value.recording)
    }

    @Test fun `opis bez wykrytej mowy to jawna informacja, nie pusta lista`() {
        val (rec, cap) = rig(); cap.clip = tone(500.0)
        rec.start(DiagPlan.byName("N03")!!); rec.stop()
        assertTrue(File(dir, "N03_opis.txt").readText(Charsets.UTF_8).contains("brak wykrytej mowy"))
    }

    @Test fun `brak dzwieku to komunikat i brak plikow`() {
        val (rec, cap) = rig(); cap.clip = null
        rec.start(DiagPlan.byName("W02")!!)
        val msg = rec.stop()
        assertTrue(msg, msg.contains("Nie nagrano dźwięku")); assertTrue(rec.state.value.messageIsError)
        assertTrue(rec.state.value.saved.isEmpty()); assertTrue((dir.listFiles() ?: emptyArray()).isEmpty())
    }

    @Test fun `anulowanie nie zapisuje niczego, a drugie nagrywanie naraz jest odrzucone`() {
        val (rec, cap) = rig(); cap.clip = tone(1000.0)
        assertNull(rec.start(DiagPlan.byName("W06")!!))
        assertNotNull("trwa nagrywanie — kolejne odrzucone", rec.start(DiagPlan.byName("W07")!!))
        rec.cancel()
        assertTrue(rec.state.value.saved.isEmpty()); assertNull(rec.state.value.recording); assertTrue((dir.listFiles() ?: emptyArray()).isEmpty())
        assertNull("po anulowaniu można zacząć od nowa", rec.start(DiagPlan.byName("W07")!!))
    }

    @Test fun `odmowa mikrofonu daje komunikat z powodem i nie ustawia nagrywania`() {
        val cap = FakeCapture().also { it.refuse = AudioLossReason.MIC_TAKEN }
        val (rec, _) = rig(cap = cap)
        val err = rec.start(DiagPlan.byName("W01")!!)
        assertEquals(AudioLossReason.MIC_TAKEN.message, err); assertNull(rec.state.value.recording); assertTrue(rec.state.value.messageIsError)
    }

    @Test fun `utrata dzwieku w trakcie nagrywania - komunikat, a Stop zapisuje to co jest`() {
        val (rec, cap) = rig(); cap.clip = tone(1000.0)
        rec.start(DiagPlan.byName("C01")!!)
        cap.onEvent!!.invoke(CaptureEvent.Lost(AudioLossReason.PHONE_CALL))
        assertTrue(rec.state.value.message!!.contains("Dotknij Stop"))
        assertTrue(rec.stop().startsWith("Zapisano C01"))
    }

    @Test fun `poziom na zywo trafia do stanu`() {
        val (rec, cap) = rig()
        rec.start(DiagPlan.byName("W01")!!)
        cap.onEvent!!.invoke(CaptureEvent.Meter(-42.0, -46.0, -61.0))
        assertEquals(-42.0, rec.state.value.levelDb!!, 0.0)
    }

    // ---------- kasowanie ----------

    @Test fun `usuwanie pojedynczego i wszystkich nagran testowych`() {
        val (rec, cap) = rig(); cap.clip = tone(1000.0)
        for (n in listOf("W01", "W02", "W03")) { rec.start(DiagPlan.byName(n)!!); rec.stop() }
        assertEquals(setOf("W01", "W02", "W03"), rec.state.value.saved)
        rec.delete("W02")
        assertEquals(setOf("W01", "W03"), rec.state.value.saved); assertFalse(File(dir, "W02_surowy.wav").exists() || File(dir, "W02_przetworzony.wav").exists() || File(dir, "W02_opis.txt").exists())
        assertEquals(2, rec.deleteAll())
        assertTrue(rec.state.value.saved.isEmpty()); assertTrue((dir.listFiles() ?: emptyArray()).isEmpty())
    }

    @Test fun `nagrania sa odzyskiwane z dysku po ponownym otwarciu ekranu`() {
        val (rec, cap) = rig(); cap.clip = tone(1000.0)
        rec.start(DiagPlan.byName("N03")!!); rec.stop()
        val (again, _) = rig()
        assertEquals(setOf("N03"), again.state.value.saved)
    }

    @Test fun `zwolnienie ekranu w trakcie nagrywania zwalnia mikrofon bez zapisu`() {
        val (rec, cap) = rig(); cap.clip = tone(1000.0)
        rec.start(DiagPlan.byName("W08")!!)
        rec.release()
        assertNull(rec.state.value.recording); assertTrue(rec.state.value.saved.isEmpty()); assertTrue(cap.stops >= 1)
    }

    @Test fun `komplet plikow wymaga wszystkich trzech - polowiczny zapis nie liczy sie jako zapisany`() {
        val store = DiagFiles(dir)
        dir.mkdirs(); File(dir, "W01_surowy.wav").writeBytes(Wav.encode(ByteArray(64), 16_000))
        assertTrue(store.saved().isEmpty())
    }
}
