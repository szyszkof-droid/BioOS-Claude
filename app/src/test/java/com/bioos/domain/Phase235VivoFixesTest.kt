package com.bioos.domain

import com.bioos.domain.kitchen.AiEstimateOutcome
import com.bioos.domain.kitchen.IngredientDictation
import com.bioos.domain.kitchen.OnlineLookup
import com.bioos.domain.kitchen.PolishNumberWords
import com.bioos.domain.kitchen.ProductCatalog
import com.bioos.domain.kitchen.Quantity
import com.bioos.domain.kitchen.SharedResolution
import com.bioos.domain.nutrition.DietaVoiceMatcher
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.PolishText
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSearch
import com.bioos.domain.products.ProductSource
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Etap 23.5 — odchylenia z testu na vivo (22.12.2026): poprawka „nie jednak” bez przecinków (systemowe rozpoznawanie mowy ich nie wstawia),
 * liczebnik słowny przed miarą („jedna puszka”) nie jest osobną pozycją, „kurczak” nie trafia w „Przyprawę do kurczaka”.
 */
class Phase235VivoFixesTest {

    private val corrections = listOf(
        "200 g ryżu nie jednak 150 g",
        "200 g ryżu a nie jednak 150 g",
        "200 g ryżu jednak 150 g",
        "200 g ryżu poprawka 150 g",
        "200 g ryżu, nie, jednak 150 g"
    )

    // ---------- 2. korekta bez przecinków ----------

    @Test fun `Dieta - korekta bez przecinkow poprawia ilosc tej samej pozycji`() {
        for (p in corrections) {
            val items = DietaVoiceMatcher.parseVoiceItems(p)
            assertEquals(p, listOf("150 g ryżu"), items.map { it.rawText })
            assertEquals(p, "150", items.single().gramsText)
        }
        assertEquals(listOf("2 jajka", "150 g ryżu"), DietaVoiceMatcher.parseVoiceItems("2 jajka 200 g ryżu nie jednak 150 g").map { it.rawText })
        assertEquals(listOf("2 jajka", "150 g ryżu"), DietaVoiceMatcher.parseVoiceItems("2 jajka, 200 g ryżu, a nie, jednak 150 g").map { it.rawText })
    }

    @Test fun `Kuchnia - ta sama korekta bez przecinkow daje jedna pozycje 150 g`() {
        for (p in corrections) {
            val list = IngredientDictation.parse(p, allowBareNames = true)
            assertEquals(p, listOf("ryżu" to Quantity(grams = 150.0)), list.ingredients.map { it.product to it.quantity })
            assertTrue(p, list.unrecognized.isEmpty())
            assertNull(p, list.previousCorrection)
        }
        // poprawka na początku wypowiedzi dotyczy poprzedniego dyktowania — także bez przecinka i bez „a”
        assertEquals(Quantity(grams = 100.0), IngredientDictation.parse("nie jednak 100 gram").previousCorrection)
        assertEquals(Quantity(grams = 100.0), IngredientDictation.parse("jednak 100 gram").previousCorrection)
    }

    @Test fun `korekta tylko przed sama iloscia - jednak w innym zdaniu niczego nie zmienia`() {
        for (t in listOf("kasza jednak lepsza", "200 g ryżu, jednak bez soli", "nie jem jednak ryżu", "ryż jednak 2 jajka"))
            assertEquals(t, t, IngredientDictation.canonicalCorrections(t))
        assertEquals("200 g ryżu, a nie jednak 150 g", IngredientDictation.canonicalCorrections("200 g ryżu nie jednak 150 g"))
        assertEquals("200 g ryżu, a nie jednak 150 g, 2 jajka", IngredientDictation.canonicalCorrections("200 g ryżu jednak 150 g, 2 jajka"))
    }

    // ---------- 3. liczebnik słowny przed miarą ----------

    private fun isBareNumber(text: String) = PolishText.fold(text.trim()) in PolishNumberWords.ALL

    @Test fun `Dieta - liczebnik slowny przed miara nie jest osobna pozycja`() {
        val cases = linkedMapOf(
            "jedna puszka pomidorów" to listOf("1 puszka pomidorów"),
            "jedna szklanka mleka" to listOf("1 szklanka mleka"),
            "jeden słoik dżemu" to listOf("1 słoik dżemu"),
            "jeden ząbek czosnku" to listOf("1 ząbek czosnku"),
            "jedna łyżka oliwy" to listOf("1 łyżka oliwy"),
            "jedna kostka masła" to listOf("1 kostka masła"),
            "jeden plaster sera" to listOf("1 plaster sera"),
            "jedna kromka chleba" to listOf("1 kromka chleba"),
            "jedno opakowanie twarogu" to listOf("1 opakowanie twarogu"),
            "jedna garść orzechów" to listOf("1 garść orzechów"),
            "banan jedna puszka pomidorów" to listOf("banan", "1 puszka pomidorów"),
            "dwie łyżki oliwy i jeden ząbek czosnku" to listOf("2 łyżki oliwy", "1 ząbek czosnku"),
            "dwa jajka jedna szklanka mleka" to listOf("2 jajka", "1 szklanka mleka")
        )
        for ((phrase, expected) in cases) {
            val rows = DietaVoiceMatcher.parseVoiceItems(phrase).map { it.rawText }
            assertEquals(phrase, expected, rows)
            assertTrue(phrase, rows.none(::isBareNumber))
        }
        // podpowiedź gramów z miary domowej w pisowni z wypowiedzi (nie „2 lyzki” → domyślne 100)
        assertEquals("15", DietaVoiceMatcher.parseVoiceItems("jedna łyżka oliwy").single().gramsText)
        assertEquals("30", DietaVoiceMatcher.parseVoiceItems("dwie łyżki oliwy").single().gramsText)
        assertEquals("250", DietaVoiceMatcher.parseVoiceItems("jedna szklanka mleka").single().gramsText)
    }

    @Test fun `Dieta - dotychczasowe rozdzielanie bez zmian`() {
        assertEquals(listOf("banan", "2 jajka"), DietaVoiceMatcher.parseVoiceItems("banan dwa jajka").map { it.rawText })
        assertEquals(listOf("2 jajka", "100 ml mleka"), DietaVoiceMatcher.parseVoiceItems("2 jajka 100 ml mleka").map { it.rawText })
        assertEquals(listOf("250 g kurczaka"), DietaVoiceMatcher.parseVoiceItems("dwieście pięćdziesiąt gramów kurczaka").map { it.rawText })
        assertEquals(listOf("banan", "2 jajka", "100 ml mleka"), DietaVoiceMatcher.parseVoiceItems("banan 2 jajka 100 ml mleka").map { it.rawText })
        assertEquals(listOf("200 g kurczak", "100 g ryż", "15 ml oliwa"), DietaVoiceMatcher.parseVoiceItems("kurczak 200 g ryż 100 g oliwa 15 ml").map { it.rawText })
        assertEquals(listOf("1 banan", "100 g jogurtu"), DietaVoiceMatcher.parseVoiceItems("banan jeden 100 g jogurtu").map { it.rawText }) // po liczebniku cyfra = nowa pozycja
    }

    @Test fun `Kuchnia - liczebnik przed miara zostaje przy produkcie`() {
        fun items(t: String) = IngredientDictation.parse(t, allowBareNames = true).ingredients.map { it.product to it.quantity.measure }
        assertEquals(listOf("pomidorów" to "1 puszka"), items("jedna puszka pomidorów"))
        assertEquals(listOf("mleka" to "1 szklanka"), items("jedna szklanka mleka"))
        assertEquals(listOf("dżemu" to "1 słoik"), items("jeden słoik dżemu"))
        assertEquals(listOf("oliwy" to "2 łyżki", "czosnku" to "1 ząbek"), items("dwie łyżki oliwy i jeden ząbek czosnku"))
        assertEquals(listOf("jajka" to null, "mleka" to "1 szklanka"), items("dwa jajka jedna szklanka mleka"))
        for (t in listOf("jedna puszka pomidorów", "banan jedna puszka pomidorów", "jedna łyżka oliwy", "jedna kostka masła", "jedno opakowanie twarogu"))
            assertTrue(t, IngredientDictation.parse(t, allowBareNames = true).ingredients.none { isBareNumber(it.product) })
    }

    // ---------- 4. „kurczak” nie trafia w przeznaczenie „do kurczaka” ----------

    private fun product(id: Long, name: String, brand: String?, kcal: Double, source: String = ProductSource.OFF) = ProductData(
        id = id, name = name, brand = brand, aliases = emptyList(),
        nutrients = Nutrients100(kcal = kcal, proteinG = 20.0, fatG = 5.0, carbsG = 1.0), source = source, confirmed = true
    )

    private val seasoning = product(1, "Przyprawa do kurczaka", "Prymat", 174.0)
    private val fillet = product(2, "Filet z piersi kurczaka", "Pikok", 110.0)
    private val coffeeMilk = product(3, "Mleko do kawy", "Łaciate", 120.0)
    private val pastaSauce = product(4, "Sos do makaronu", "Pudliszki", 60.0)

    @Test fun `wyszukiwarka - slowa od do to przeznaczenie, chyba ze zapytanie samo ma do`() {
        val all = listOf(seasoning, fillet, coffeeMilk, pastaSauce)
        fun names(q: String) = ProductSearch.search(q, all).map { it.product.name }
        assertEquals(listOf("Filet z piersi kurczaka"), names("kurczak"))
        assertEquals(listOf("Filet z piersi kurczaka"), names("kurczaka"))
        assertEquals("Przyprawa do kurczaka", names("przyprawa do kurczaka").first())
        assertEquals("Przyprawa do kurczaka", names("przyprawa").first())
        assertTrue(names("kawa").isEmpty())
        assertEquals(listOf("Mleko do kawy"), names("mleko"))
        assertTrue(names("makaron").isEmpty())
        assertEquals("Sos do makaronu", names("sos do makaronu").first())
        // „w” jak dotąd
        assertEquals(listOf("szprot"), ProductSearch.headNoun(listOf("szprot", "w", "oleju")))
        assertEquals(listOf("przyprawa", "do", "kurczaka"), ProductSearch.headNoun(listOf("przyprawa", "do", "kurczaka"), cutDo = false))
    }

    @Test fun `rozpoznawacz - czosnku i czosnek to pewne Garlic raw (USDA 169230), nie produkt z bazy PL`() {
        // przyczyna duplikatu na telefonie NIE leżała w rozpoznawaczu: dyktowanie w Kuchni brało wariant z bazy PL, zanim zapytało rozstrzygacz
        // (do rozpoznawacza trafia sama nazwa z dyktowania: „3 ząbki czosnku” → „czosnku” + miara „3 ząbki”)
        val morph = java.io.File("src/main/assets/lexicon_pl.tsv").inputStream().use { l -> java.io.File("src/main/assets/words_pl.txt").inputStream().use { w -> com.bioos.domain.ingredients.PolishMorphology.fromStreams(l, w) } }
        val index = com.bioos.domain.ingredients.UsdaTestData.index(com.bioos.domain.ingredients.IngredientRecognizer(morph))
        val garlicRaw = index.byKey("U169230")
        assertTrue("brak 169230 w indeksie", garlicRaw != null)
        for (phrase in listOf("czosnku", "czosnek")) {
            val d = index.decide(phrase)
            assertTrue("$phrase: $d", d is com.bioos.domain.ingredients.Decision.Sure)
            assertEquals(phrase, garlicRaw, (d as com.bioos.domain.ingredients.Decision.Sure).product)
        }
    }

    private class LocalCatalog(private val local: List<ProductData>) : ProductCatalog {
        override suspend fun all() = local
        override suspend fun setPieceWeight(id: Long, grams: Double): Result<ProductData> = Result.failure(UnsupportedOperationException())
        override suspend fun resolveShared(phrase: String): SharedResolution = SharedResolution.Unknown
        override suspend fun searchOnline(query: String): OnlineLookup = OnlineLookup.Off
        override suspend fun estimateAi(name: String): AiEstimateOutcome = AiEstimateOutcome.Off
    }

    @Test fun `Dieta - kurczak 200 g trafia w filet, nie w przyprawe do kurczaka z bazy uzytkownika`() = runBlocking {
        val rows = DietaVoiceMatcher.parseVoiceItems("kurczak 200 g ryż 100 g oliwa 15 ml")
        val chicken = DietaVoiceMatcher.matchAll(rows.take(1), LocalCatalog(listOf(seasoning, fillet))).single()
        assertEquals(fillet, chicken.product)
        assertEquals("200", chicken.gramsText)
        // sama przyprawa w bazie: nie jest podpinana do „kurczak”
        val onlySeasoning = DietaVoiceMatcher.matchAll(rows.take(1), LocalCatalog(listOf(seasoning))).single()
        assertNotEquals(seasoning, onlySeasoning.product)
        assertTrue(onlySeasoning.localCandidates.none { it == seasoning })
        // o przyprawę zapytaną wprost — dalej trafia
        val asked = DietaVoiceMatcher.matchAll(DietaVoiceMatcher.parseVoiceItems("10 g przyprawy do kurczaka"), LocalCatalog(listOf(seasoning, fillet))).single()
        assertEquals(seasoning, asked.product)
    }
}
