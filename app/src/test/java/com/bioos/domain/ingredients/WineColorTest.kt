package com.bioos.domain.ingredients

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Kolor wina to cecha jak zielone/czarne (błąd z użycia 2026-11-24: „dry white wine” → „wine, table, red”): kandydat z kolorem niewymienionym we frazie
 * (red / white / rosé) nie może być „pewny”, gdy istnieje wariant tego samego produktu o innym kolorze. Dotyczy wina — kolor w nazwach innych produktów (czerwona cebula, białe fasole) nie jest tu stanem.
 */
class WineColorTest {
    private val morph: PolishMorphology by lazy { File("src/main/assets/lexicon_pl.tsv").inputStream().use { l -> File("src/main/assets/words_pl.txt").inputStream().use { w -> PolishMorphology.fromStreams(l, w) } } }
    private val idx by lazy {
        val dict = UsdaTestData.dict
        IngredientRecognizer(morph).index(UsdaTestData.catalog(), IngredientDict.chooseGroups(dict), null, IngredientDict.defaults(dict), IngredientDict.spiceIds(dict), UsdaTestData.typical)
    }

    private fun names(d: Decision): List<String> = when (d) { is Decision.Sure -> listOf(d.product.name); is Decision.Choose -> d.options.map { it.name }; Decision.Unknown -> emptyList() }
    private fun describe(d: Decision) = when (d) { is Decision.Sure -> "S:" + d.product.name; is Decision.Choose -> "C:" + d.options.joinToString { it.name }; Decision.Unknown -> "U" }
    private fun has(n: String, word: String) = Regex("""(?i)\b$word\b""").containsMatchIn(n)

    @Test fun `samo wino nie jest pewne z zadnym kolorem`() {
        val d = idx.decide("wine")
        if (d is Decision.Sure) assertFalse("„wine” → pewne z kolorem: ${describe(d)}", has(d.product.name, "red") || has(d.product.name, "white"))
    }

    @Test fun `white wine i dry white wine nigdy pewne czerwone`() {
        for (p in listOf("white wine", "dry white wine", "white wine dry")) {
            val d = idx.decide(p)
            if (d is Decision.Sure) assertFalse("'$p' → pewne czerwone: ${describe(d)}", has(d.product.name, "red"))
            // jeśli są opcje, wśród nich ma być wariant biały
            if (d is Decision.Choose) assertTrue("'$p': wśród opcji brak białego: ${describe(d)}", names(d).any { has(it, "white") })
        }
    }

    @Test fun `red wine nigdy pewne biale`() {
        for (p in listOf("red wine", "dry red wine")) {
            val d = idx.decide(p)
            if (d is Decision.Sure) assertFalse("'$p' → pewne białe: ${describe(d)}", has(d.product.name, "white"))
            if (d is Decision.Choose) assertTrue("'$p': wśród opcji brak czerwonego: ${describe(d)}", names(d).any { has(it, "red") })
        }
    }

    @Test fun `rose wine nigdy pewne czerwone ani biale`() {
        for (p in listOf("rosé wine", "rose wine")) {
            val d = idx.decide(p)
            if (d is Decision.Sure) assertFalse("'$p' → pewne z innym kolorem: ${describe(d)}", has(d.product.name, "red") || has(d.product.name, "white"))
        }
    }

    @Test fun `bez frazy wine - bez wyboru - dwie opcje czerwone i biale`() {
        val d = idx.decide("wine"); val n = names(d)
        assertTrue("wine → ${describe(d)}", d is Decision.Choose && n.any { has(it, "red") } && n.any { has(it, "white") })
    }

    @Test fun `dopasowany kolor daje pewny wynik w tym kolorze`() {
        assertTrue(describe(idx.decide("white wine")), has(names(idx.decide("white wine")).first(), "white") && idx.decide("white wine") is Decision.Sure)
        assertTrue(describe(idx.decide("dry white wine")), has(names(idx.decide("dry white wine")).first(), "white") && idx.decide("dry white wine") is Decision.Sure)
        assertTrue(describe(idx.decide("red wine")), has(names(idx.decide("red wine")).first(), "red") && idx.decide("red wine") is Decision.Sure)
        for (p in listOf("białe wino wytrawne", "wino białe", "czerwone wino")) {
            val d = idx.decide(p); val color = if ("czerwone" in p) "red" else "white"
            assertTrue("'$p' → ${describe(d)}", d is Decision.Sure && has(d.product.name, color))
        }
    }

    @Test fun `kolor w nazwie innych produktow nie psuje wyniku - czerwona cebula, biale fasole, pomidory`() {
        // zachowanie identyczne jak przed wprowadzeniem koloru wina (decyzja 90)
        assertTrue(describe(idx.decide("red onion")), idx.decide("red onion").let { it is Decision.Sure && it.product.name == "Onions, raw" })
        assertTrue(describe(idx.decide("white beans")), idx.decide("white beans") is Decision.Choose)
        assertTrue(describe(idx.decide("tomatoes")), idx.decide("tomatoes").let { it is Decision.Sure && it.product.name.startsWith("Tomatoes, red, ripe, raw") })
    }
}
