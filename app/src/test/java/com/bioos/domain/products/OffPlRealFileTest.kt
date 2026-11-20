package com.bioos.domain.products

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.zip.GZIPInputStream

/** Opcjonalnie: sprawdza, że plik z tools/build_off_pl.py (tools/out/off_pl.tsv.gz) przechodzi przez parser importu aplikacji bez odrzuceń. */
class OffPlRealFileTest {
    /** Plik zbudowany starszą wersją skryptu może zawierać wpisy z niespójną energią (import je odrzuca i liczy w skippedInconsistent); plik z obecnego skryptu — już nie. */
    @Test fun `plik ze skryptu tools jest przyjmowany przez import aplikacji, odrzucone sa tylko niespojne`() {
        val f = File("../tools/out/off_pl.tsv.gz")
        assumeTrue("brak pliku ${f.absolutePath}", f.exists())
        val out = mutableListOf<CommunityProduct>()
        val st = GZIPInputStream(f.inputStream()).bufferedReader(Charsets.UTF_8).use { OffPlParser.parse(it.lineSequence(), { p -> out += p }) }
        assertEquals(0, st.skippedIncomplete); assertEquals(0L, st.skippedOtherCountry)
        assertEquals(st.rowsRead, out.size.toLong() + st.skippedInconsistent); assertTrue("niespójnych: ${st.skippedInconsistent}", st.skippedInconsistent < st.rowsRead / 20); assertEquals(out.size, out.map { it.code }.distinct().size)
        assertTrue(out.size > 10_000)
    }
}
