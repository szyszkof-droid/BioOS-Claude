package com.bioos.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Teksty widoczne w UI mają polskie znaki: test skanuje literały tekstowe w `modules/` i `ui/` pod kątem typowych słów bez ogonków
 * (np. „Cel na dzis”, „Bialko”, „Wegle”, „Tluszcze” — zgłoszenie z telefonu 2026-11-23). Prompty AI i kod (identyfikatory) nie są skanowane.
 */
class PolishDiacriticsTest {
    private val roots = listOf("src/main/java/com/bioos/modules", "src/main/java/com/bioos/ui", "src/main/java/com/bioos/MainActivity.kt", "src/main/java/com/bioos/sensors")
    // słowa bez ogonków, które w poprawnej polszczyźnie mają ogonki; dopasowanie całego słowa, bez rozróżniania wielkości liter
    private val bad = listOf(
        "dzis", "bialko", "wegle", "tluszcz\\w*", "posilek", "posilki", "posilkow", "wlasn\\w*", "skladnik\\w*", "sklad", "calosc", "calego", "laczna", "zdjecie", "zdjecia",
        "ponizej", "zjadles", "wypiles", "utworz", "srednia", "jadlospis", "miesny", "gramature", "podglad", "uzupelniajacy", "oczekujace",
        "glowny", "pelny", "cialo", "sila", "glosowy", "glosowe", "glosowego", "glosu", "wlacz", "tetna", "wyslaniem", "sprawdzic", "rozpoczeto", "terenowa", "dzien", "tydzien"
    )
    private val regex = Regex("\\b(" + bad.joinToString("|") + ")\\b", RegexOption.IGNORE_CASE)
    private val literal = Regex("\"((?:[^\"\\\\\\n]|\\\\.)*)\"")

    @Test fun `teksty UI nie zawieraja typowych slow bez polskich znakow`() {
        val offenders = mutableListOf<String>()
        for (root in roots) File(root).walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { f ->
            f.readLines(Charsets.UTF_8).forEachIndexed { i, line ->
                if (line.trimStart().startsWith("//") || line.trimStart().startsWith("*") || line.trimStart().startsWith("/*")) return@forEachIndexed
                for (m in literal.findAll(line)) {
                    val text = m.groupValues[1]
                    // pomiń identyfikatory i klucze (bez spacji, jednowyrazowe w cudzysłowie to zwykle klucze/tagi)
                    regex.find(text)?.let { offenders += "${f.path.replace('\\', '/')}:${i + 1}: „${it.value}” w \"${text.take(60)}\"" }
                }
            }
        }
        assertTrue("Teksty UI bez polskich znaków (${offenders.size}):\n" + offenders.joinToString("\n"), offenders.isEmpty())
    }

    @Test fun `karta Cel na dzis w Diecie ma polskie znaki`() {
        // 2c0: karta „Cel na dziś” została wydzielona z NutritionModule do TodayCards.kt — skanujemy oba pliki
        val src = listOf("modules/nutrition/NutritionModule.kt", "ui/nutrition/TodayCards.kt").joinToString("\n") { File("src/main/java/com/bioos/$it").readText(Charsets.UTF_8) }
        for (t in listOf("Cel na dziś", "Białko:", "Węgle:", "Tłuszcze:")) assertTrue("brak „$t”", src.contains(t))
    }
}
