package com.bioos.domain

import com.bioos.data.products.ProductPickerController
import com.bioos.domain.kitchen.AiEstimateOutcome
import com.bioos.domain.kitchen.FoodExclusion
import com.bioos.domain.kitchen.OnlineLookup
import com.bioos.domain.kitchen.ProductCatalog
import com.bioos.domain.kitchen.SharedResolution
import com.bioos.domain.nutrition.DietaVoiceMatcher
import com.bioos.domain.products.AutoPick
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.Pick
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase17PickerAndMultiVoiceTest {

    private class FakeCatalog(
        private val local: List<ProductData> = emptyList(),
        private val community: List<ProductData> = emptyList(),
        private val reference: List<ProductData> = emptyList(),
        private val shared: Map<String, SharedResolution> = emptyMap()
    ) : ProductCatalog {
        var onlineCalls = 0
        var aiCalls = 0

        override suspend fun all(): List<ProductData> = local
        override suspend fun setPieceWeight(id: Long, grams: Double): Result<ProductData> =
            Result.failure(UnsupportedOperationException())
        override suspend fun searchCommunity(query: String): List<ProductData> = community
        override suspend fun searchReference(query: String, limit: Int): List<ProductData> = reference.take(limit)
        override suspend fun resolveShared(phrase: String): SharedResolution = shared[phrase.lowercase()] ?: SharedResolution.Unknown
        override suspend fun searchOnline(query: String): OnlineLookup {
            onlineCalls++
            return OnlineLookup.Off
        }
        override suspend fun estimateAi(name: String): AiEstimateOutcome {
            aiCalls++
            return AiEstimateOutcome.Off
        }
    }

    private val piatnica = ProductData(
        id = 0L,
        name = "Serek wiejski",
        brand = "Piątnica",
        barcode = "5900512320102",
        nutrients = Nutrients100(97.0, 11.0, 5.0, 2.0),
        source = ProductSource.OFF,
        confirmed = false
    )

    private val banana = ProductData(
        id = 11L,
        name = "Banan",
        nutrients = Nutrients100(89.0, 1.1, 0.3, 23.0),
        source = ProductSource.OWN,
        pieceWeightG = 120.0
    )

    private val ryeBread = ProductData(
        id = 12L,
        name = "Chleb żytni",
        nutrients = Nutrients100(259.0, 8.5, 1.7, 48.0),
        source = ProductSource.OWN
    )

    private val apple = ProductData(
        id = 13L,
        name = "Jabłko",
        nutrients = Nutrients100(52.0, 0.3, 0.2, 14.0),
        source = ProductSource.OWN,
        pieceWeightG = 150.0
    )

    private val egg = ProductData(
        id = 14L,
        name = "Egg, whole, raw, fresh",
        aliases = listOf("jajko", "jajka"),
        nutrients = Nutrients100(143.0, 12.6, 9.5, 0.7),
        source = ProductSource.USDA,
        pieceWeightG = 55.0,
        polishLabel = "Jajko kurze"
    )

    private val corona = ProductData(
        id = 0L,
        name = "Corona Extra",
        brand = "Corona",
        barcode = "7501064191459",
        nutrients = Nutrients100(42.0, 0.3, 0.0, 3.9),
        source = ProductSource.OFF,
        confirmed = false,
        categories = listOf("en:beers")
    )

    @Test fun `dyktowanie wielu produktow bez ilosci rozbija po i oraz przecinku i dopasowuje z lokalnych baz`() = runBlocking {
        val cat = FakeCatalog(local = listOf(banana, ryeBread, apple), community = listOf(piatnica))

        val items = DietaVoiceMatcher.parseVoiceItems("dodaj jabłko i serek wiejski piątnica i chleb żytni")
        assertEquals(3, items.size)

        val matched = DietaVoiceMatcher.matchAll(items, cat)
        assertEquals(listOf(apple, piatnica, ryeBread), matched.map { it.product })
        assertEquals(0, cat.onlineCalls)
        assertEquals(0, cat.aiCalls)
    }

    @Test fun `dyktowanie mieszane z iloscia i bez ilosci rozbija i przelicza poprawnie`() = runBlocking {
        val cat = FakeCatalog(local = listOf(banana), community = listOf(piatnica, corona))

        val items1 = DietaVoiceMatcher.parseVoiceItems("200 g serka wiejskiego piątnica i banan")
        assertEquals(2, items1.size)
        val matched1 = DietaVoiceMatcher.matchAll(items1, cat)
        assertEquals(piatnica, matched1[0].product)
        assertEquals("200", matched1[0].gramsText)
        assertEquals(banana, matched1[1].product)

        val items2 = DietaVoiceMatcher.parseVoiceItems("zjadłem 200 g serka wiejskiego piątnica i wypiłem 150 ml corona extra")
        assertEquals(2, items2.size)
        val matched2 = DietaVoiceMatcher.matchAll(items2, cat)
        assertEquals(piatnica, matched2[0].product)
        assertEquals("200", matched2[0].gramsText)
        assertEquals(corona, matched2[1].product)
        assertEquals("150", matched2[1].gramsText)

        assertEquals(0, cat.onlineCalls)
        assertEquals(0, cat.aiCalls)
    }

    @Test fun `nazwy zlozone z dwoma dodatkami po z lub ze oraz ulamki mieszane nie sa rozrywane`() = runBlocking {
        assertEquals(
            listOf("serek ze szczypiorkiem i rzodkiewką"),
            DietaVoiceMatcher.splitConjunctions("serek ze szczypiorkiem i rzodkiewką")
        )
        assertEquals(
            listOf("owsianka z bananem i miodem"),
            DietaVoiceMatcher.splitConjunctions("owsianka z bananem i miodem")
        )
        assertEquals(
            listOf("jogurt z truskawkami i jagodami"),
            DietaVoiceMatcher.splitConjunctions("jogurt z truskawkami i jagodami")
        )
        assertEquals(
            listOf("pierś z kurczaka", "ryż"),
            DietaVoiceMatcher.splitConjunctions("pierś z kurczaka i ryż")
        )
        assertEquals(
            listOf("chleb z masłem i szynką", "pomidor"),
            DietaVoiceMatcher.splitConjunctions("chleb z masłem i szynką i pomidor")
        )

        val cat = FakeCatalog(local = listOf(egg))
        val halfEgg = DietaVoiceMatcher.parseVoiceItems("2 i pół jajka")
        assertEquals(1, halfEgg.size)
        val matchedEgg = DietaVoiceMatcher.matchAll(halfEgg, cat)
        assertEquals(egg, matchedEgg.single().product)
        assertEquals("137.5", matchedEgg.single().gramsText)
        assertEquals(0, cat.onlineCalls)
        assertEquals(0, cat.aiCalls)
    }

    @Test fun `ProductPickerController matchDictatedProducts dodaje pewne lokalne trafienia i zostawia niejednoznaczne`() = runBlocking {
        val mun = ProductData(20L, "Grzyby suszone Mun", nutrients = Nutrients100(284.0, 9.0, 0.7, 73.0), source = ProductSource.OWN)
        val shiitake = ProductData(21L, "Grzyby suszone Shiitake", nutrients = Nutrients100(296.0, 9.6, 1.0, 75.0), source = ProductSource.OWN)
        val cat = FakeCatalog(local = listOf(banana, mun, shiitake), community = listOf(piatnica))
        val ctrl = ProductPickerController(cat, CoroutineScope(Dispatchers.Unconfined))

        val full = ctrl.matchDictatedProducts("serek wiejski piątnica i banan")
        assertEquals(listOf(piatnica, banana), full.matched)
        assertTrue(full.remainingQueries.isEmpty())

        val partial = ctrl.matchDictatedProducts("serek wiejski piątnica i grzyby suszone")
        assertEquals(listOf(piatnica), partial.matched)
        assertEquals(listOf("grzyby suszone"), partial.remainingQueries)

        assertEquals(0, cat.onlineCalls)
        assertEquals(0, cat.aiCalls)
    }

    @Test fun `ProductPickerController matchDictatedProducts respektuje wykluczenia z profilu`() = runBlocking {
        val cat = FakeCatalog(local = listOf(banana), community = listOf(piatnica))
        val ctrl = ProductPickerController(
            cat,
            CoroutineScope(Dispatchers.Unconfined),
            exclusions = { listOf(FoodExclusion("alergia", "serek")) }
        )

        val res = ctrl.matchDictatedProducts("serek wiejski piątnica i banan")
        assertEquals(listOf(banana), res.matched)
        assertEquals(listOf("serek wiejski piątnica"), res.remainingQueries)
        assertEquals(0, cat.onlineCalls)
        assertEquals(0, cat.aiCalls)
    }

    @Test fun `banan dwa jajka i 100 ml mleka bez przecinka dzieli na 3 pozycje i dopasowuje przez slownik nawet przy szumie w OFF`() = runBlocking {
        val milk2 = ProductData(0L, "Milk, reduced fat, 2%", nutrients = Nutrients100(50.0, 3.3, 2.0, 4.8), source = ProductSource.USDA, polishLabel = "Mleko półtłuste")
        val milkWhole = ProductData(0L, "Milk, whole, 3.25%", nutrients = Nutrients100(61.0, 3.2, 3.3, 4.8), source = ProductSource.USDA, polishLabel = "Mleko pełnotłuste")
        val noisyOff = listOf(
            ProductData(0L, "Banan BIO", brand = "SklepA", nutrients = Nutrients100(89.0, 1.1, 0.3, 23.0), source = ProductSource.OFF, confirmed = false),
            ProductData(0L, "Banan suszony", brand = "SklepB", nutrients = Nutrients100(346.0, 3.9, 1.8, 88.0), source = ProductSource.OFF, confirmed = false),
            ProductData(0L, "Jajka ściółkowe L", brand = "FarmaA", nutrients = Nutrients100(143.0, 12.6, 9.5, 0.7), source = ProductSource.OFF, confirmed = false),
            ProductData(0L, "Jajka ekologiczne M", brand = "FarmaB", nutrients = Nutrients100(143.0, 12.6, 9.5, 0.7), source = ProductSource.OFF, confirmed = false)
        )
        val cat = FakeCatalog(
            community = noisyOff,
            shared = mapOf(
                "banan" to SharedResolution.Sure(banana),
                "jajka" to SharedResolution.Sure(egg),
                "mleka" to SharedResolution.Choose(listOf(milkWhole, milk2))
            )
        )

        val items = DietaVoiceMatcher.parseVoiceItems("banan dwa jajka i 100 ml mleka")
        assertEquals(3, items.size)

        val matched = DietaVoiceMatcher.matchAll(items, cat)
        assertEquals(banana, matched[0].product)
        assertEquals(egg, matched[1].product)
        assertEquals("110", matched[1].gramsText)
        assertEquals(null, matched[2].product)
        assertEquals(listOf(milkWhole, milk2), matched[2].localCandidates)
        assertEquals(0, cat.onlineCalls)
        assertEquals(0, cat.aiCalls)

        val ctrl = ProductPickerController(cat, CoroutineScope(Dispatchers.Unconfined))
        val pickerRes = ctrl.matchDictatedProducts("banan dwa jajka i 100 ml mleka")
        assertEquals(listOf(banana, egg), pickerRes.matched)
        assertEquals(listOf("mleka"), pickerRes.remainingQueries)
    }

    @Test fun `splitInlineQuantities nie rozrywa procentow ani gramatury na koncu`() {
        assertEquals(listOf("banan", "dwa jajka"), DietaVoiceMatcher.splitInlineQuantities("banan dwa jajka"))
        assertEquals(listOf("banan", "2 jajka", "100 ml mleka"), DietaVoiceMatcher.splitInlineQuantities("banan 2 jajka 100 ml mleka"))
        assertEquals(listOf("zupa babci krysi 300 g"), DietaVoiceMatcher.splitInlineQuantities("zupa babci krysi 300 g"))
        assertEquals(listOf("banan 2 sztuki"), DietaVoiceMatcher.splitInlineQuantities("banan 2 sztuki"))
        assertEquals(listOf("banan", "2 sztuki jabłka"), DietaVoiceMatcher.splitInlineQuantities("banan 2 sztuki jabłka"))
        assertEquals(listOf("mleko 3,2% łaciate"), DietaVoiceMatcher.splitInlineQuantities("mleko 3,2% łaciate"))
        assertEquals(listOf("mleko 2 procent łaciate"), DietaVoiceMatcher.splitInlineQuantities("mleko 2 procent łaciate"))
        assertEquals(listOf("sok 100% jabłkowy"), DietaVoiceMatcher.splitInlineQuantities("sok 100% jabłkowy"))

        val verbsAfterConj = DietaVoiceMatcher.parseVoiceItems("dodaj banan i weź dwa jajka i wypiłem 100 ml mleka")
        assertEquals(3, verbsAfterConj.size)
    }

    @Test fun `remis w OFF nie blokuje jednoznacznego trafienia z bazy referencyjnej i respektuje twoje domyslne`() = runBlocking {
        val off1 = ProductData(0L, "Banan BIO", brand = "A", nutrients = Nutrients100(89.0, 1.1, 0.3, 23.0), source = ProductSource.OFF, confirmed = false)
        val off2 = ProductData(0L, "Banan suszony", brand = "B", nutrients = Nutrients100(346.0, 3.9, 1.8, 88.0), source = ProductSource.OFF, confirmed = false)
        assertTrue(AutoPick.best("banan", listOf(off1, off2)) is Pick.Ambiguous)

        val catRef = FakeCatalog(community = listOf(off1, off2), reference = listOf(banana))
        val resRef = DietaVoiceMatcher.matchAll(DietaVoiceMatcher.parseVoiceItems("banan"), catRef)
        assertEquals(banana, resRef.single().product)

        val genericSerek = ProductData(0L, "Serek wiejski", nutrients = Nutrients100(98.0, 11.0, 5.0, 2.5), source = ProductSource.USDA)
        val catBranded = FakeCatalog(community = listOf(piatnica), reference = listOf(genericSerek))
        val resBranded = DietaVoiceMatcher.matchAll(DietaVoiceMatcher.parseVoiceItems("200 g serka wiejskiego piątnica"), catBranded)
        assertEquals(piatnica, resBranded.single().product)
        assertEquals("200", resBranded.single().gramsText)

        val milk2 = ProductData(77L, "Mleko 2%", nutrients = Nutrients100(50.0, 3.3, 2.0, 4.8), source = ProductSource.OWN)
        val catMem = FakeCatalog(shared = mapOf("mleka" to SharedResolution.Sure(milk2, note = "twoje domyślne")))
        val resMem = DietaVoiceMatcher.matchAll(DietaVoiceMatcher.parseVoiceItems("100 ml mleka"), catMem)
        assertEquals(milk2, resMem.single().product)
        assertEquals("103", resMem.single().gramsText)
    }
}
