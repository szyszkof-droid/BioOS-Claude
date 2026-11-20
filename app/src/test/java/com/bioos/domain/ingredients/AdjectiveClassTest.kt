package com.bioos.domain.ingredients

import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Przymiotniki rozmiaru, jakości, temperatury i przygotowania jako KLASA reguł (nie pod konkretne frazy): „średnie jajko” = „jajko”, „dojrzały banan” = „banan” itd.,
 * we wszystkich odmianach. Testy na syntetycznej liście produktów (bez zbiorów złotych i kontrolnych). Stany istotne dla produktu zostają i zmieniają wynik.
 */
class AdjectiveClassTest {
    private val morph: PolishMorphology by lazy { File("src/main/assets/lexicon_pl.tsv").inputStream().use { l -> File("src/main/assets/words_pl.txt").inputStream().use { w -> PolishMorphology.fromStreams(l, w) } } }
    private fun p(name: String, vararg aliases: String) = ProductData(0, name, null, null, aliases.toList(), Nutrients100(100.0, 5.0, 5.0, 10.0), ProductSource.USDA, confirmed = true)
    private val products = listOf(
        p("Jajko kurze, surowe", "jajko", "jajka", "egg"), p("Cebula", "cebula", "onion"), p("Marchew", "marchew", "marchewka", "carrot"), p("Pomidor", "pomidor", "tomato"),
        p("Banan", "banan", "banana"), p("Jabłko", "jabłko", "apple"), p("Ziemniak", "ziemniak", "potato"), p("Papryka czerwona", "papryka czerwona", "red bell pepper"),
        p("Jajko ugotowane", "jajko ugotowane", "boiled egg"), p("Bazylia", "bazylia", "basil")
    )
    private val idx by lazy { IngredientRecognizer(morph).index(products) }

    private fun decide(phrase: String): Decision = idx.decide(phrase)
    private fun sameAs(base: String, withAdj: String) {
        val a = decide(base); val b = decide(withAdj)
        assertEquals("'$withAdj' powinno dawać to samo co '$base'", a::class, b::class)
        if (a is Decision.Sure && b is Decision.Sure) assertEquals("'$withAdj'", a.product.name, b.product.name)
    }

    private val plNouns = listOf("jajko", "cebula", "marchewka", "pomidor", "banan", "jabłko", "ziemniak")
    private val plAdjectives = listOf(
        // rozmiar (rodzaj i przypadki)
        "średnie", "średnia", "średni", "średniego", "średniej", "duże", "duża", "duży", "dużego", "dużej", "małe", "mała", "mały", "małego", "małej", "wielki", "wielka",
        // jakość / dojrzałość
        "świeże", "świeża", "świeży", "świeżego", "świeżych", "dojrzałe", "dojrzała", "dojrzały", "dojrzałego", "dojrzałych", "młode", "młoda", "młody",
        // temperatura / przygotowanie
        "ciepłe", "zimne", "zimna", "posiekana", "posiekany", "drobno posiekana", "pokrojony", "pokrojona", "starty", "obrany", "umyte"
    )

    @Test fun `polskie przymiotniki w klasach nie zmieniaja wyniku`() {
        for (n in plNouns) for (a in plAdjectives) sameAs(n, "$a $n")
    }

    @Test fun `angielskie przymiotniki w klasach nie zmieniaja wyniku`() {
        val nouns = listOf("egg", "onion", "carrot", "tomato", "banana", "apple", "potato")
        val adjectives = listOf("large", "small", "medium", "big", "ripe", "fresh", "chopped", "diced", "sliced", "grated", "peeled", "very ripe", "finely chopped")
        for (n in nouns) for (a in adjectives) sameAs(n, "$a $n")
    }

    @Test fun `przymiotniki po przecinku i w nawiasach tez sa ignorowane`() {
        sameAs("cebula", "cebula, posiekana"); sameAs("onion", "onion, finely chopped"); sameAs("jajko", "jajko (średnie)"); sameAs("banana", "banana (very ripe)")
    }

    @Test fun `stan istotny dla produktu zostaje i zmienia wynik`() {
        val raw = decide("jajko") as Decision.Sure; val boiled = decide("jajko ugotowane")
        assertTrue(boiled is Decision.Sure && boiled.product.name == "Jajko ugotowane")
        assertTrue("surowe ≠ ugotowane", raw.product.name != (boiled as Decision.Sure).product.name)
        // czerwony to część nazwy produktu, nie opis: „papryka czerwona” ≠ „papryka”
        assertEquals("Papryka czerwona", (decide("czerwona papryka") as Decision.Sure).product.name)
    }

    @Test fun `klasy przymiotnikow sa rozlaczne z nazwami produktow stanu`() {
        val states = setOf("surowy", "ugotowany", "gotowany", "mrozony", "suszony", "mielony", "kiszony", "wedzony", "zielony", "czarny", "czerwony", "raw", "cooked", "frozen", "dried", "ground", "smoked", "green", "black", "red")
        val overlap = IngredientRecognizer.Adjectives.ALL.intersect(states)
        assertTrue("klasa przymiotników zawiera stany istotne: $overlap", overlap.isEmpty())
    }
}
