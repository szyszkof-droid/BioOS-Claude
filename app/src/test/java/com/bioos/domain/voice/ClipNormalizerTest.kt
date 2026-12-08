package com.bioos.domain.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sin

/** Programowe wyrównanie głośności: cel szczytu −3 dBFS, max +30 dB, bez ściszania, bez przepełnienia, cisza i puste nagranie bez zmian. */
class ClipNormalizerTest {
    private fun tone(amp: Double, ms: Int = 1000): AudioClip {
        val n = 16 * ms; val b = ByteArray(n * 2)
        for (i in 0 until n) { val v = (amp * sin(i * 0.3)).toInt(); b[2 * i] = (v and 0xFF).toByte(); b[2 * i + 1] = ((v shr 8) and 0xFF).toByte() }
        return AudioClip(b, 16_000)
    }
    private fun peakDb(c: AudioClip): Double {
        var p = 0
        for (i in 0 until c.pcm.size / 2) p = maxOf(p, abs(((c.pcm[2 * i + 1].toInt() shl 8) or (c.pcm[2 * i].toInt() and 0xFF)).toShort().toInt()))
        return 20 * log10(p / 32768.0)
    }

    @Test fun `cicha mowa jest wzmocniona do szczytu minus 3 dBFS`() {
        val quiet = tone(1000.0)                                  // szczyt ok. −30,3 dBFS: do celu brakuje ok. 27 dB (< 30 dB)
        val r = ClipNormalizer.normalize(quiet)
        assertTrue(r.applied); assertEquals(ClipNormalizer.TARGET_PEAK_DBFS, peakDb(r.clip), 0.6)
        assertEquals(r.peakAfterDbfs, peakDb(r.clip), 0.6); assertTrue(r.gainDb in 25.0..30.0)
    }

    @Test fun `wzmocnienie nigdy nie przekracza 30 dB`() {
        val veryQuiet = tone(40.0)                                // szczyt ok. −58 dBFS: do celu brakuje ponad 50 dB
        val r = ClipNormalizer.normalize(veryQuiet)
        assertEquals(ClipNormalizer.MAX_GAIN_DB, r.gainDb, 1e-9)
        assertTrue("nie osiąga celu, bo wzmocnienie jest ograniczone", peakDb(r.clip) < -20.0)
    }

    @Test fun `glosne nagranie nie jest sciszane ani zmieniane`() {
        val loud = tone(30000.0)
        val r = ClipNormalizer.normalize(loud)
        assertFalse(r.applied); assertTrue(loud.pcm.contentEquals(r.clip.pcm)); assertEquals(0.0, r.gainDb, 0.0)
    }

    @Test fun `wzmocnienie ponizej 1 dB jest pomijane`() {
        // szczyt −3,5 dBFS → brakuje 0,5 dB < MIN_GAIN_DB
        val almost = tone(32768 * Math.pow(10.0, -3.5 / 20))
        assertFalse(ClipNormalizer.normalize(almost).applied)
    }

    @Test fun `po wzmocnieniu nie ma przepelnienia, a dlugosc i czestotliwosc zostaja`() {
        val c = tone(2000.0, 500)
        val r = ClipNormalizer.normalize(c)
        assertEquals(c.pcm.size, r.clip.pcm.size); assertEquals(c.sampleRate, r.clip.sampleRate)
        assertTrue(peakDb(r.clip) <= 0.0)
    }

    @Test fun `pojedynczy trzask nie decyduje o wzmocnieniu (99,9 percentyl)`() {
        val c = tone(300.0, 2000)
        // jeden próbkowy trzask na pełnej skali w 32000 próbkach (0,003% próbek)
        c.pcm[100] = 0xFF.toByte(); c.pcm[101] = 0x7F.toByte()
        val r = ClipNormalizer.normalize(c)
        assertTrue("wzmocnienie liczone z mowy, nie z trzasku: ${r.gainDb}", r.gainDb > 20.0)
    }

    @Test fun `cisza i puste nagranie bez zmian`() {
        val silent = AudioClip(ByteArray(3200), 16_000)
        assertFalse(ClipNormalizer.normalize(silent).applied)
        val empty = AudioClip(ByteArray(0), 16_000)
        val r = ClipNormalizer.normalize(empty); assertFalse(r.applied); assertEquals(0, r.clip.pcm.size)
    }

    @Test fun `opis poziomu dla diagnostyki`() {
        val r = ClipNormalizer.normalize(tone(300.0))
        assertTrue(r.text(), r.text().contains("szczyt") && r.text().contains("wzmocniono"))
        assertTrue(ClipNormalizer.normalize(tone(30000.0)).text().contains("bez zmiany"))
    }
}
