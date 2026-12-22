package com.bioos.domain

import com.bioos.domain.kitchen.AiEstimateOutcome
import com.bioos.domain.kitchen.FoodExclusion
import com.bioos.domain.kitchen.OnlineLookup
import com.bioos.domain.kitchen.ProductCatalog
import com.bioos.domain.kitchen.SharedResolution
import com.bioos.domain.nutrition.DietaVoiceMatcher
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase16DietaVoiceLocalMatchTest {

    private class TrackingCatalog(
        private val local: List<ProductData> = emptyList(),
        private val community: List<ProductData> = emptyList(),
        private val reference: List<ProductData> = emptyList(),
        private val shared: Map<String, SharedResolution> = emptyMap()
    ) : ProductCatalog {
        var onlineCalls = 0
        var aiEstimateCalls = 0

        override suspend fun all(): List<ProductData> = local
        override suspend fun setPieceWeight(id: Long, grams: Double): Result<ProductData> =
            Result.failure(UnsupportedOperationException())

        override suspend fun searchCommunity(query: String): List<ProductData> = community

        override suspend fun searchReference(query: String, limit: Int): List<ProductData> = reference.take(limit)

        override suspend fun resolveShared(phrase: String): SharedResolution =
            shared[phrase.lowercase()] ?: SharedResolution.Unknown

        override suspend fun searchOnline(query: String): OnlineLookup {
            onlineCalls++
            return OnlineLookup.Off
        }

        override suspend fun estimateAi(name: String): AiEstimateOutcome {
            aiEstimateCalls++
            return AiEstimateOutcome.Off
        }
    }

    private fun serekPiatnica(id: Long, source: String = ProductSource.OFF) = ProductData(
        id = id,
        name = "Serek wiejski",
        brand = "Piątnica",
        barcode = "5900512320102",
        nutrients = Nutrients100(kcal = 97.0, proteinG = 11.0, fatG = 5.0, carbsG = 2.0),
        source = source,
        confirmed = id != 0L
    )

    private fun serekGeneric(id: Long = 1L) = ProductData(
        id = id,
        name = "Serek wiejski",
        brand = null,
        nutrients = Nutrients100(kcal = 98.0, proteinG = 11.0, fatG = 5.0, carbsG = 2.5),
        source = ProductSource.OWN,
        confirmed = true
    )

    private fun eggProduct(id: Long = 2L) = ProductData(
        id = id,
        name = "Egg, whole, raw, fresh",
        brand = null,
        aliases = listOf("jajko", "jajka"),
        nutrients = Nutrients100(kcal = 143.0, proteinG = 12.6, fatG = 9.5, carbsG = 0.7),
        source = ProductSource.USDA,
        confirmed = true,
        pieceWeightG = 55.0,
        polishLabel = "Jajko kurze"
    )

    private fun coronaExtraOff() = ProductData(
        id = 0L,
        name = "Corona Extra",
        brand = "Corona",
        barcode = "7501064191459",
        nutrients = Nutrients100(kcal = 42.0, proteinG = 0.3, fatG = 0.0, carbsG = 3.9),
        source = ProductSource.OFF,
        confirmed = false,
        categories = listOf("en:beers", "en:pale-lagers")
    )

    @Test fun `serek wiejski piatnica dopasowuje sie z lokalnej bazy Room bez internetu i AI`() = runBlocking {
        val roomPiatnica = serekPiatnica(id = 10L, source = ProductSource.OFF)
        val catalog = TrackingCatalog(local = listOf(roomPiatnica))

        val parsed = DietaVoiceMatcher.parseVoiceItems("serek wiejski piątnica")
        assertEquals(1, parsed.size)

        val matched = DietaVoiceMatcher.matchAll(parsed, catalog)
        assertEquals(1, matched.size)
        assertEquals(roomPiatnica, matched.first().product)
        assertTrue(matched.first().localCandidates.isEmpty())
        assertEquals(0, catalog.onlineCalls)
        assertEquals(0, catalog.aiEstimateCalls)
    }

    @Test fun `200 g serka wiejskiego piatnica wybiera markowa Piatnice z lokalnej bazy OFF zamiast generycznego z Room`() = runBlocking {
        val generic = serekGeneric(id = 1L)
        val offPiatnica = serekPiatnica(id = 0L, source = ProductSource.OFF)
        val catalog = TrackingCatalog(local = listOf(generic), community = listOf(offPiatnica))

        val parsed = DietaVoiceMatcher.parseVoiceItems("200 g serka wiejskiego piątnica")
        assertEquals(1, parsed.size)

        val matched = DietaVoiceMatcher.matchAll(parsed, catalog)
        assertEquals(1, matched.size)
        assertEquals(offPiatnica, matched.first().product)
        assertEquals("200", matched.first().gramsText)
        assertEquals("polska baza OFF", DietaVoiceMatcher.sourceLabel(offPiatnica))
        assertEquals(0, catalog.onlineCalls)
        assertEquals(0, catalog.aiEstimateCalls)
    }

    @Test fun `wieloskladnikowe dyktowanie dzieli pozycje i przelicza gramy oraz sztuki z bazy`() = runBlocking {
        val offPiatnica = serekPiatnica(id = 0L, source = ProductSource.OFF)
        val egg = eggProduct(id = 2L)
        val catalog = TrackingCatalog(local = listOf(egg), community = listOf(offPiatnica))

        val parsed = DietaVoiceMatcher.parseVoiceItems("dodaj 200 g serka wiejskiego piątnica i 2 jajka")
        assertEquals(2, parsed.size)

        val matched = DietaVoiceMatcher.matchAll(parsed, catalog)
        assertEquals(2, matched.size)

        assertEquals(offPiatnica, matched[0].product)
        assertEquals("200", matched[0].gramsText)

        assertEquals(egg, matched[1].product)
        assertEquals("110", matched[1].gramsText) // 2 × 55 g z pieceWeightG

        assertEquals(0, catalog.onlineCalls)
        assertEquals(0, catalog.aiEstimateCalls)
    }

    @Test fun `150 ml corona extra dopasowuje sie z lokalnej bazy OFF i przelicza ml na gramy`() = runBlocking {
        val corona = coronaExtraOff()
        val catalog = TrackingCatalog(community = listOf(corona))

        val parsed = DietaVoiceMatcher.parseVoiceItems("wypiłem 150 ml corona extra")
        assertEquals(1, parsed.size)

        val matched = DietaVoiceMatcher.matchAll(parsed, catalog)
        assertEquals(1, matched.size)
        assertEquals(corona, matched.first().product)
        assertEquals("150", matched.first().gramsText)
        assertEquals(0, catalog.onlineCalls)
        assertEquals(0, catalog.aiEstimateCalls)
    }

    @Test fun `niejednoznaczne lokalne dopasowanie nie zgaduje tylko podaje kandydatow do wyboru`() = runBlocking {
        val mun = ProductData(
            id = 20L,
            name = "Grzyby suszone Mun",
            nutrients = Nutrients100(kcal = 284.0, proteinG = 9.0, fatG = 0.7, carbsG = 73.0),
            source = ProductSource.OWN
        )
        val shiitake = ProductData(
            id = 21L,
            name = "Grzyby suszone Shiitake",
            nutrients = Nutrients100(kcal = 296.0, proteinG = 9.6, fatG = 1.0, carbsG = 75.0),
            source = ProductSource.OWN
        )
        val catalog = TrackingCatalog(local = listOf(mun, shiitake))

        val parsed = DietaVoiceMatcher.parseVoiceItems("grzyby suszone")
        val matched = DietaVoiceMatcher.matchAll(parsed, catalog)
        assertEquals(1, matched.size)
        assertNull(matched.first().product)
        assertEquals(2, matched.first().localCandidates.size)
        assertTrue(matched.first().localCandidates.containsAll(listOf(mun, shiitake)))
        assertEquals(0, catalog.onlineCalls)
        assertEquals(0, catalog.aiEstimateCalls)
    }

    @Test fun `nieznane danie domowe nie dostaje falszywego dopasowania i nie wola sieci`() = runBlocking {
        val soup = ProductData(
            id = 30L,
            name = "Zupa pomidorowa",
            nutrients = Nutrients100(kcal = 45.0, proteinG = 1.2, fatG = 1.8, carbsG = 6.0),
            source = ProductSource.OWN
        )
        val catalog = TrackingCatalog(local = listOf(soup))

        val parsed = DietaVoiceMatcher.parseVoiceItems("zupa babci krysi 300 g")
        val matched = DietaVoiceMatcher.matchAll(parsed, catalog)
        assertEquals(1, matched.size)
        assertNull(matched.first().product)
        assertTrue(matched.first().localCandidates.isEmpty())
        assertEquals("300", matched.first().gramsText)
        assertEquals(0, catalog.onlineCalls)
        assertEquals(0, catalog.aiEstimateCalls)
    }

    @Test fun `wykluczenia z profilu blokuja automatyczne dopasowanie lokalne`() = runBlocking {
        val roomPiatnica = serekPiatnica(id = 10L, source = ProductSource.OFF)
        val catalog = TrackingCatalog(local = listOf(roomPiatnica))

        val parsed = DietaVoiceMatcher.parseVoiceItems("serek wiejski piątnica")
        val matched = DietaVoiceMatcher.matchAll(
            parsed,
            catalog,
            exclusions = listOf(FoodExclusion("alergia", "serek"))
        )
        assertEquals(1, matched.size)
        assertNull(matched.first().product)
        assertTrue(matched.first().localCandidates.isEmpty())
        assertEquals(0, catalog.onlineCalls)
        assertEquals(0, catalog.aiEstimateCalls)
    }

    @Test fun `dopasowanie z lokalnej bazy referencyjnej gdy brak w Room i OFF`() = runBlocking {
        val refEgg = eggProduct(id = 0L)
        val catalog = TrackingCatalog(reference = listOf(refEgg))

        val parsed = DietaVoiceMatcher.parseVoiceItems("3 jajka")
        val matched = DietaVoiceMatcher.matchAll(parsed, catalog)
        assertEquals(1, matched.size)
        assertNotNull(matched.first().product)
        assertEquals(refEgg, matched.first().product)
        assertEquals("165", matched.first().gramsText)
        assertEquals(0, catalog.onlineCalls)
        assertEquals(0, catalog.aiEstimateCalls)
    }

    private fun food(id: Long, name: String, kcal: Double) = ProductData(
        id = id, name = name, brand = null, aliases = emptyList(),
        nutrients = Nutrients100(kcal = kcal, proteinG = 20.0, fatG = 10.0, carbsG = 1.0), source = ProductSource.OWN, confirmed = true
    )

    @Test fun `Dieta - liczebnik zlozony nie jest rozcinany, plastry i kromki licza sie przez PieceUnit SLICE, czas i temperatura nie dziela`() {
        // trailingNumWord: „dwieście | pięćdziesiąt gramów” nigdy nie jest rozcinane, a przed całym liczebnikiem — tak
        assertEquals(listOf("dwieście pięćdziesiąt gramów kurczaka"), DietaVoiceMatcher.splitInlineQuantities("dwieście pięćdziesiąt gramów kurczaka"))
        assertEquals(listOf("ryż", "dwieście pięćdziesiąt gramów kurczaka"), DietaVoiceMatcher.splitInlineQuantities("ryż dwieście pięćdziesiąt gramów kurczaka"))
        assertEquals(listOf("dwadzieścia pięć gram orzechów"), DietaVoiceMatcher.splitInlineQuantities("dwadzieścia pięć gram orzechów"))
        assertEquals(listOf("dwa i pół jajka"), DietaVoiceMatcher.splitInlineQuantities("dwa i pół jajka"))

        val items = DietaVoiceMatcher.parseVoiceItems("dwieście pięćdziesiąt gramów kurczaka i dwa plastry sera")
        assertEquals(listOf("250 g kurczaka", "2 plastry sera"), items.map { it.rawText })
        assertEquals("250", items[0].gramsText)
        // PieceUnit.SLICE: plaster sera 20 g, kromka pieczywa 35 g (założenia kulinarne), bez wagi plastra — waga sztuki produktu
        assertEquals("40", DietaVoiceMatcher.resolveGramsText(items[1].rawText, items[1].gramsText, food(301, "Ser żółty gouda", 350.0)))
        assertEquals("70", DietaVoiceMatcher.resolveGramsText("2 kromki chleba", "", food(302, "Chleb żytni", 250.0)))
        assertEquals("50", DietaVoiceMatcher.resolveGramsText("2 plastry ananasa", "", food(303, "Ananas", 50.0).copy(pieceWeightG = 25.0)))

        // czas i temperatura: brak podziału na „20 minut” / „180 stopniach” i brak pozycji z tych słów
        val roast = "pierś z kurczaka pieczona 20 minut w 180 stopniach"
        assertEquals(listOf(roast), DietaVoiceMatcher.splitInlineQuantities(roast))
        val roastItems = DietaVoiceMatcher.parseVoiceItems(roast)
        assertEquals(roastItems.toString(), 1, roastItems.size)
        assertTrue(roastItems.none { it.rawText.trim().startsWith("180") || it.rawText.trim().startsWith("20 minut") })
        // zwykłe dyktowanie bez przecinków nadal się dzieli
        assertEquals(listOf("banan", "2 jajka"), DietaVoiceMatcher.splitInlineQuantities("banan 2 jajka"))
    }

    @Test fun `B19 - przecinek dziesietny nie dzieli produktu, przecinek miedzy produktami nadal tak`() {
        val potatoes = DietaVoiceMatcher.parseVoiceItems("2,5 kg ziemniaków")
        assertEquals(listOf("2500 g ziemniaków"), potatoes.map { it.rawText })
        assertEquals("2500", potatoes.single().gramsText)

        val milkGlass = DietaVoiceMatcher.parseVoiceItems("1,5 szklanki mleka").single()
        assertTrue(milkGlass.rawText, milkGlass.rawText.endsWith("szklanki mleka"))
        assertEquals(1.5, com.bioos.domain.dishes.QuantityParser.parse(milkGlass.rawText).houseCount!!, 1e-9)

        assertEquals(listOf("200 ml mleka 3,2%"), DietaVoiceMatcher.parseVoiceItems("200 ml mleka 3,2%").map { it.rawText })

        val both = DietaVoiceMatcher.parseVoiceItems("2,5 kg ziemniaków, 200 ml mleka 3,2%")
        assertEquals(listOf("2500 g ziemniaków", "200 ml mleka 3,2%"), both.map { it.rawText })
        assertTrue(both.joinToString { it.rawText }, both.none { it.rawText.trim() == "2%" || it.rawText.startsWith("5 ") })
    }

    @Test fun `B20 - szyk z iloscia na koncu - ilosc zostaje przy swoim produkcie, a oliwa liczy sie gestoscia`() {
        assertEquals(listOf("kurczak 200 g", "ryż 100 g", "oliwa 15 ml"), DietaVoiceMatcher.splitTrailingAmountChain("kurczak 200 g ryż 100 g oliwa 15 ml"))
        assertNull(DietaVoiceMatcher.splitTrailingAmountChain("banan 2 jajka 100 ml mleka"))
        assertNull(DietaVoiceMatcher.splitTrailingAmountChain("zupa babci krysi 300 g"))

        val items = DietaVoiceMatcher.parseVoiceItems("kurczak 200 g ryż 100 g oliwa 15 ml")
        assertEquals(listOf("200 g kurczak", "100 g ryż", "15 ml oliwa"), items.map { it.rawText })
        assertEquals(listOf("200", "100"), items.take(2).map { it.gramsText })
        val oil = food(304, "Oliwa z oliwek extra virgin", 884.0)
        assertEquals("13.8", DietaVoiceMatcher.resolveGramsText(items[2].rawText, items[2].gramsText, oil)) // 15 ml × 0,92 g/ml, nie 100 g

        // szyk mieszany bez jednostki wagi — bez zmian
        assertEquals(listOf("banan", "2 jajka", "100 ml mleka"), DietaVoiceMatcher.parseVoiceItems("banan 2 jajka 100 ml mleka").map { it.rawText })
    }

    @Test fun `B21 - korekta nie, jednak 150 g poprawia ilosc poprzedniej pozycji`() {
        val items = DietaVoiceMatcher.parseVoiceItems("200 g ryżu, nie, jednak 150 g")
        assertEquals(listOf("150 g ryżu"), items.map { it.rawText })
        assertEquals("150", items.single().gramsText)
        assertEquals(listOf("150 g ryżu"), DietaVoiceMatcher.parseVoiceItems("200 g ryżu, jednak 150 g").map { it.rawText })
        assertEquals(listOf("2 jajka", "150 g ryżu"), DietaVoiceMatcher.parseVoiceItems("2 jajka, 200 g ryżu, a nie, jednak 150 g").map { it.rawText })
    }

    @Test fun `B08 - puszka nie podstawia surowego pomidora, a zabki nie mnoza wagi glowki czosnku`() = runBlocking {
        val rawTomato = food(305, "Pomidor, surowy", 18.0).copy(pieceWeightG = 123.0)
        assertEquals("", DietaVoiceMatcher.resolveGramsText("1 puszka pomidorów", "100", rawTomato)) // pole puste: trzeba wpisać masę netto
        val parsed = DietaVoiceMatcher.parseVoiceItems("1 puszka pomidorów")
        assertEquals(listOf("1 puszka pomidorów"), parsed.map { it.rawText })
        val matched = DietaVoiceMatcher.matchAll(parsed, TrackingCatalog(reference = listOf(rawTomato))).single()
        assertNull(matched.toString(), matched.product)                    // surowy pomidor najwyżej jako kandydat do wyboru
        assertTrue(matched.gramsText != "123")

        val garlic = food(306, "Czosnek", 149.0).copy(pieceWeightG = 50.0, aliases = listOf("czosnek"))
        val cloves = DietaVoiceMatcher.parseVoiceItems("3 ząbki czosnku").single()
        assertEquals("3 ząbki czosnku", cloves.rawText)
        assertEquals("15", DietaVoiceMatcher.resolveGramsText(cloves.rawText, cloves.gramsText, garlic)) // 3 × 5 g, nie 3 × 50 g
        val m = DietaVoiceMatcher.matchAll(listOf(cloves), TrackingCatalog(reference = listOf(garlic))).single()
        assertEquals(garlic, m.product)
        assertEquals("15", m.gramsText)
    }
}
