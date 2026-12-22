package com.bioos.data.dishes

import com.bioos.domain.dishes.LineQuantity
import com.bioos.domain.dishes.ParsedIngredient
import com.bioos.domain.ingredients.ChoiceMemory
import com.bioos.domain.ingredients.ChoiceStore
import com.bioos.domain.ingredients.IngredientRecognizer
import com.bioos.domain.ingredients.PieceUnit
import com.bioos.domain.ingredients.PolishMorphology
import com.bioos.domain.ingredients.ProductRefs
import com.bioos.domain.ingredients.RememberedChoice
import com.bioos.domain.ingredients.UsdaTestData
import com.bioos.domain.kitchen.FoodExclusion
import com.bioos.domain.products.ProductData
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Tryb ścisły importu: pewne → produkt, do wyboru → kandydaci bez domyślnego, nieznane → bez produktu, alternatywy jako jedna pozycja, pamięć wyborów, wykluczenia, wagi sztuk, „puszka” z ilości. */
class StrictIngredientMatcherTest {
    private val morph: PolishMorphology by lazy { File("src/main/assets/lexicon_pl.tsv").inputStream().use { l -> File("src/main/assets/words_pl.txt").inputStream().use { w -> PolishMorphology.fromStreams(l, w) } } }
    private val recognizer by lazy { IngredientRecognizer(morph) }
    private val index by lazy { recognizer.index(UsdaTestData.catalog(), UsdaTestData.chooseGroups()) }

    private class MemStore : ChoiceStore {
        val m = LinkedHashMap<String, RememberedChoice>()
        override fun all() = m.values.toList(); override fun put(choice: RememberedChoice) { m[choice.phraseKey] = choice }
        override fun remove(phraseKey: String) { m.remove(phraseKey) }; override fun clear() = m.clear()
    }
    private var nextId = 100L
    private val adopted = ArrayList<ProductData>()

    private fun matcher(store: MemStore = MemStore(), exclusions: List<FoodExclusion> = emptyList()) = StrictIngredientMatcher(
        index = { index }, memory = ChoiceMemory(store) { recognizer.phraseKey(it) },
        adopt = { p -> p.copy(id = nextId++).also { adopted += it } }, savedLookup = { _, _ -> null }, exclusions = { exclusions }
    )
    private fun ing(name: String, grams: Double? = null, pieces: Double? = null, qty: LineQuantity = LineQuantity(), alts: List<String> = emptyList(), en: String? = null) =
        ParsedIngredient(name = name, grams = grams, pieces = pieces, qty = qty, alternatives = alts, originalName = en)

    @Test fun `B15 - plastry i kromki licza sie waga plastra, nie waga calej sztuki - 2 plastry szynki ok 30 g, 2 kromki chleba ok 70 g`() = runBlocking {
        val ham = ProductData(501, "Szynka konserwowa", nutrients = com.bioos.domain.products.Nutrients100(110.0, 18.0, 4.0, 1.0), source = "OWN", pieceWeightG = 300.0)
        val bread = ProductData(502, "Chleb wiejski", nutrients = com.bioos.domain.products.Nutrients100(250.0, 8.0, 2.0, 50.0), source = "OWN", pieceWeightG = 600.0)
        val store = MemStore()
        val memory = ChoiceMemory(store) { recognizer.phraseKey(it) }
        memory.remember("szynki", ProductRefs.of(ham), ham.name, explicit = true)
        memory.remember("chleba", ProductRefs.of(bread), bread.name, explicit = true)
        val m = StrictIngredientMatcher(index = { index }, memory = memory, adopt = { it }, savedLookup = { _, key -> listOf(ham, bread).firstOrNull { it.name == key } }, exclusions = { emptyList() })

        val slices = m.match(ParsedIngredient("szynki", null, 2.0, text = "2 plastry szynki", qty = LineQuantity(pieces = 2.0, pieceUnit = PieceUnit.SLICE)))
        assertEquals(ham, slices.product)
        assertEquals(30.0, slices.grams!!, 1e-9)                                                        // 2 × 15 g, nie 2 × 300 g
        assertTrue(slices.note.orEmpty(), "!" in slices.note.orEmpty())
        val kromki = m.match(ParsedIngredient("chleba", null, 2.0, text = "2 kromki chleba", qty = LineQuantity(pieces = 2.0, pieceUnit = PieceUnit.SLICE)))
        assertEquals(70.0, kromki.grams!!, 1e-9)                                                         // 2 × 35 g, nie 1200 g
    }

    @Test fun `pewne dopasowanie daje widoczny produkt z gramami`() = runBlocking {
        val l = matcher().match(ing("mąki pszennej", grams = 250.0))
        assertEquals(LineStatus.MATCHED, l.status); assertTrue(l.product!!.name.contains("wheat flour", true)); assertEquals(250.0, l.grams!!, 0.01); assertTrue(l.product!!.id >= 100)
    }

    @Test fun `do wyboru zwraca kandydatow bez domyslnego produktu`() = runBlocking {
        val l = matcher().match(ing("budyń", grams = 40.0))
        assertEquals(LineStatus.AMBIGUOUS, l.status); assertNull(l.product); assertTrue(l.candidates.size in 2..3)
        assertTrue("kandydaci USDA mają id 0 (formularz adoptuje po wyborze)", l.candidates.all { it.id == 0L })
        assertTrue(!l.ready)
    }

    @Test fun `nieznany nie dostaje produktu`() = runBlocking {
        val l = matcher().match(ing("xyzzyx plugh", grams = 10.0))
        assertEquals(LineStatus.UNKNOWN, l.status); assertNull(l.product)
    }

    @Test fun `sam rzeczownik fasola jest do wyboru, a puszka w ilosci rozstrzyga stan`() = runBlocking {
        val bare = matcher().match(ing("fasola biała", grams = 200.0))
        assertEquals(LineStatus.AMBIGUOUS, bare.status)
        val can = matcher().match(ing("fasola biała", grams = 400.0, qty = LineQuantity(pieces = 1.0, pieceUnit = PieceUnit.CAN)))
        assertEquals(LineStatus.MATCHED, can.status); assertTrue(can.product!!.name.contains("canned", true))
    }

    @Test fun `bialko i zoltko jaja to osobne produkty z waga sztuki`() = runBlocking {
        val y = matcher().match(ing("żółtka", pieces = 3.0)); val w = matcher().match(ing("białka jaj", pieces = 2.0))
        assertTrue(y.product!!.name.contains("yolk", true)); assertEquals(51.0, y.grams!!, 0.01)
        assertTrue(w.product!!.name.contains("white", true)); assertEquals(66.0, w.grams!!, 0.01)
        assertTrue(y.product!!.name != w.product!!.name)
    }

    @Test fun `samo bialko bez dopowiedzenia jest do wyboru`() = runBlocking {
        val l = matcher().match(ing("białko", grams = 30.0))
        assertTrue(l.status == LineStatus.AMBIGUOUS || l.status == LineStatus.UNKNOWN); assertNull(l.product)
    }

    @Test fun `alternatywy lub to jedna pozycja z obowiazkowym wyborem bez domyslnej`() = runBlocking {
        val l = matcher().match(ing("masło", grams = 30.0, alts = listOf("olej rzepakowy")))
        assertEquals(LineStatus.AMBIGUOUS, l.status); assertNull(l.product); assertTrue(l.candidates.size >= 2)
        assertTrue(l.candidates.any { it.name.contains("butter", true) }); assertTrue(l.candidates.any { it.name.contains("canola", true) })
        assertTrue(l.parsedName.contains(" lub "))
    }

    @Test fun `alternatywa bez produktu nie znika`() = runBlocking {
        val l = matcher().match(ing("masło", grams = 30.0, alts = listOf("xyzzyx plugh")))
        assertTrue(l.alternatives.any { it.parsedName == "xyzzyx plugh" && it.product == null })
    }

    @Test fun `pamiec wyborow przypisuje zapamietany produkt z oznaczeniem`() = runBlocking {
        val store = MemStore(); val m = matcher(store)
        val first = m.match(ing("budyń", grams = 40.0)); assertEquals(LineStatus.AMBIGUOUS, first.status)
        val pick = first.candidates.first()
        ChoiceMemory(store) { recognizer.phraseKey(it) }.remember("budyń", ProductRefs.of(pick), pick.name)
        val second = m.match(ing("budyniu", grams = 40.0))                        // inna odmiana tej samej frazy
        assertEquals(LineStatus.MATCHED, second.status); assertTrue(second.remembered); assertEquals(pick.name, second.product!!.name); assertTrue(second.note!!.contains("twoje domyślne"))
    }

    @Test fun `wykluczenie z profilu blokuje przypisanie`() = runBlocking {
        val l = matcher(exclusions = listOf(FoodExclusion("DISLIKE", "mąka"))).match(ing("mąki pszennej", grams = 100.0))
        assertEquals(LineStatus.EXCLUDED, l.status); assertNull(l.product)
    }

    @Test fun `brak ilosci daje status brak ilosci mimo pewnego produktu`() = runBlocking {
        val l = matcher().match(ing("cukru"))
        assertEquals(LineStatus.NO_AMOUNT, l.status); assertNotNull(l.product); assertNull(l.grams)
    }

    @Test fun `przymiotnik uniwersalna nie blokuje dopasowania maki`() = runBlocking {
        val l = matcher().match(ing("mąka pszenna uniwersalna", grams = 200.0))
        assertEquals(LineStatus.MATCHED, l.status); assertTrue(l.product!!.name.contains("wheat flour", true))
    }
}
