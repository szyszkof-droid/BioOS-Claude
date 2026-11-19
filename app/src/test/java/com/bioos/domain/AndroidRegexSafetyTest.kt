package com.bioos.domain

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Testy jednostkowe chodzą na JVM, a aplikacja na Androidzie (silnik ICU), gdzie część konstrukcji regex NIE działa mimo zielonych testów
 * (np. flaga `(?U)` → PatternSyntaxException i crash przy „Gotuj”). Test przegląda cały kod produkcyjny i odrzuca konstrukcje niedostępne w ICU.
 */
class AndroidRegexSafetyTest {
    private val root = listOf(File("src/main/java"), File("app/src/main/java")).first { it.exists() }
    private val sources = root.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()

    private fun scan(pattern: Regex, ok: (MatchResult) -> Boolean = { false }): List<String> = sources.flatMap { f ->
        f.readLines().mapIndexedNotNull { i, line ->
            pattern.findAll(line).firstOrNull { !ok(it) }?.let { "${f.name}:${i + 1}: ${it.value}" }
        }
    }

    @Test fun inlineFlagsAreOnlyAndroidSafe() {
        // dozwolone: i, m, s, x (oraz wyłączanie po „-”); zakazane m.in. U (UNICODE_CHARACTER_CLASS), d, u, c
        val bad = scan(Regex("""\(\?([a-zA-Z]*)(?:-[a-zA-Z]*)?[:)]""")) { m -> m.groupValues[1].all { it in "imsx" } }
        assertTrue("Flagi regex niedostępne na Androidzie: $bad", bad.isEmpty())
    }

    @Test fun noUnsupportedRegexOptionsOrClasses() {
        val bad = scan(Regex("""UNICODE_CHARACTER_CLASS|RegexOption\.CANON_EQ|\\p\{java\w*\}|\\p\{Is\w+\}|\\X\b"""))
        assertTrue("Konstrukcje regex niedostępne na Androidzie: $bad", bad.isEmpty())
    }

    @Test fun lookbehindIsBounded() {
        // lookbehind musi mieć ograniczoną długość (bez *, +, {n,})
        val bad = scan(Regex("""\(\?<[=!]([^)]*)\)""")) { m -> !Regex("""[*+]|\{\d*,\s*\}""").containsMatchIn(m.groupValues[1]) }
        assertTrue("Nieograniczony lookbehind: $bad", bad.isEmpty())
    }

    @Test fun scannerSeesTheSources() {
        assertTrue("za mało plików: ${sources.size}", sources.size > 100)
    }
}
