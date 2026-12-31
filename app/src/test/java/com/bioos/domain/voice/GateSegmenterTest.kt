package com.bioos.domain.voice

import com.bioos.writeNew
import com.bioos.TestLab
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** NARZĘDZIE pomiaru bramki (tools/wake-gate/criteria.md): dzieli nagrania tła na segmenty mowy TYM SAMYM detektorem co aplikacja (tryb ciągły, domyślne VadParams); zapis do `wake-gate\segments.tsv`. */
class GateSegmenterTest {
    private val root by lazy { TestLab.current.input("live-spike") }
    private fun readWav(f: File): ShortArray {
        val b = f.readBytes(); var p = 12; var off = 44; var n = b.size - 44
        while (p + 8 <= b.size) { val id = String(b, p, 4, Charsets.US_ASCII); val len = (b[p + 4].toInt() and 255) or ((b[p + 5].toInt() and 255) shl 8) or ((b[p + 6].toInt() and 255) shl 16) or ((b[p + 7].toInt() and 255) shl 24); if (id == "data") { off = p + 8; n = minOf(len, b.size - off); break }; p += 8 + len + (len and 1) }
        return ShortArray(n / 2) { ((b[off + 2 * it].toInt() and 255) or (b[off + 2 * it + 1].toInt() shl 8)).toShort() }
    }

    @Test fun `segmenty nagran`() {
        val d3 = File(root, "nagrania_uzytkownika_3"); assumeTrue("brak nagrań", d3.isDirectory)
        val out = StringBuilder("name\tset\tkind\tstart_ms\tend_ms\n"); val fs = 16000
        for (n in (1..20).map { "W%02d".format(it) } + (1..5).map { "WK%02d".format(it) }) { val x = readWav(File(d3, "${n}_przetworzony.wav")); out.append("$n\t3\t${if (n.startsWith("WK")) "WK" else "W"}\t0\t${x.size * 1000 / fs}\n") }
        val bg = listOf("N03" to d3, "N04" to d3, "N05" to d3, "C01" to d3, "N01" to File(root, "nagrania_uzytkownika_2"), "N02" to File(root, "nagrania_uzytkownika_2"))
        var totalSec = 0.0
        for ((n, dir) in bg) {
            val x = readWav(File(dir, "${n}_surowy.wav")); totalSec += x.size.toDouble() / fs
            var det = TrackedEndpointDetector(VadParams()); var base = 0.0; var pos = 0; var started = false; var startMs = 0.0; var k = 0
            fun emit(a: Double, b: Double) { val s = maxOf(0.0, a - 300); val e = minOf(x.size * 1000.0 / fs, b + 300); out.append("$n#${++k}\t${if (dir == d3) 3 else 2}\tN\t${Math.round(s)}\t${Math.round(e)}\n") }
            while (pos + 320 <= x.size) {
                val ev = det.feed(x.copyOfRange(pos, pos + 320), 320); pos += 320; val t = pos * 1000.0 / fs
                when (ev) {
                    VadEvent.SpeechStarted -> { started = true; startMs = base + det.speechStartMs }
                    is VadEvent.SpeechEnded -> { emit(startMs, base + det.speechEndMs); started = false; det = TrackedEndpointDetector(VadParams()); base = t }
                    VadEvent.NoSpeech -> { det = TrackedEndpointDetector(VadParams()); base = t }
                    VadEvent.None -> Unit
                }
            }
            if (started) emit(startMs, base + det.speechEndMs)
        }
        val dir = TestLab.current.reports("segments"); File(dir, "segments.tsv").writeNew(out.toString()); File(dir, "background_seconds.txt").writeNew("%.1f".format(totalSec))
        println("SEGMENTY: " + out.lines().drop(1).filter { it.isNotBlank() }.groupBy { it.split('\t')[2] }.mapValues { it.value.size } + "; tło %.0f s".format(totalSec))
    }
}
