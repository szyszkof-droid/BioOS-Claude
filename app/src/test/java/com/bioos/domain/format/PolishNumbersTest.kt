package com.bioos.domain.format

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Liczby dziesiętne w nowym interfejsie z przecinkiem (Dziś, Dieta, Produkty, Edycja wpisu). */
class PolishNumbersTest {
    @Test fun dokladnieJednaCyfraPoPrzecinku() {
        assertEquals("78,0", PolishNumbers.dec1(78.0)); assertEquals("77,6", PolishNumbers.dec1(77.55)); assertEquals("0,6", PolishNumbers.dec1(0.6)); assertEquals("-1,5", PolishNumbers.dec1(-1.5))
    }

    @Test fun waga() { assertEquals("78,0 kg", PolishNumbers.kg(78f)); assertEquals("80,5 kg", PolishNumbers.kg(80.5f)) }

    @Test fun calkowiteBezMiejscPoPrzecinku() {
        assertEquals("100", PolishNumbers.trimmed(100.0)); assertEquals("12,5", PolishNumbers.trimmed(12.5)); assertEquals("206", PolishNumbers.trimmed(206.0)); assertEquals("0,3", PolishNumbers.trimmed(0.25 + 0.05))
    }

    @Test fun kropkaDziesietnaWTekscieNaPrzecinek() {
        assertEquals("Zn:0,6mg Se:15ug", PolishNumbers.commaDecimals("Zn:0.6mg Se:15ug"))
        assertEquals("Ostatni wpis: 78,0 kg | średnia 7 dni: 77,5 kg", PolishNumbers.commaDecimals("Ostatni wpis: 78.0 kg | średnia 7 dni: 77.5 kg"))
        assertEquals("Zapisano wagę 78,0 kg na dziś.", PolishNumbers.commaDecimals("Zapisano wagę 78.0 kg na dziś."))
        assertEquals("Cel na dziś (Masa, 196 cm, 80,0 -> 88,0 kg, 416 kr.):", PolishNumbers.commaDecimals("Cel na dziś (Masa, 196 cm, 80.0 -> 88.0 kg, 416 kr.):"))
    }

    @Test fun datyINumeryWersjiZostajaBezZmian() {
        for (t in listOf("14.11.2026", "Ostatni wpis: 78,0 kg (14.11.2026)", "wersja 1.2.3", "27.11.2026, 16:04", "tekst bez liczb", "1500 kcal")) assertEquals(t, PolishNumbers.commaDecimals(t))
        assertEquals("14.11.2026", PolishNumbers.commaDecimals("14.11.2026")); assertEquals("1.2.3", PolishNumbers.commaDecimals("1.2.3"))
        assertEquals("waga 78,0 kg (14.11.2026)", PolishNumbers.commaDecimals("waga 78.0 kg (14.11.2026)"))
    }

    /** Pilnuje źródeł nowego interfejsu: żadnego `Locale.US` ani formatowania `%.Nf` (N ≥ 1) bez polskiej lokalizacji albo zamiany kropki na przecinek. */
    @Test fun zrodlaNowegoInterfejsuNieFormatujaKropkaDziesietna() {
        val files = listOf("src/main/java/com/bioos/ui/newui", "src/main/java/com/bioos/domain/format", "src/main/java/com/bioos/domain/products/ProductCardModel.kt", "src/main/java/com/bioos/domain/nutrition/LogEditInputs.kt")
            .flatMap { File(it).let { f -> if (f.isDirectory) f.walkTopDown().filter { x -> x.isFile && x.extension == "kt" }.toList() else listOf(f) } }
        assertTrue("brak plików do skanu", files.size > 10)
        val bad = mutableListOf<String>()
        for (f in files) f.readLines().forEachIndexed { i, line ->
            if (line.trimStart().startsWith("//") || line.trimStart().startsWith("*")) return@forEachIndexed
            if ("Locale.US" in line && "SimpleDateFormat" !in line) bad += "${f.name}:${i + 1} Locale.US"
            if (Regex("""%\.[1-9]f""").containsMatchIn(line) && "Locale" !in line && "PL" !in line && "replace('.', ',')" !in line) bad += "${f.name}:${i + 1} %.Nf bez lokalizacji: ${line.trim().take(90)}"
        }
        assertTrue("kropka dziesiętna w nowym interfejsie: $bad", bad.isEmpty())
        assertFalse(files.isEmpty())
    }
}
