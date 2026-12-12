package com.bioos.data.products

import com.bioos.domain.dishes.IngredientRef
import com.bioos.domain.kitchen.AiEstimateOutcome
import com.bioos.domain.kitchen.FoodExclusion
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.kitchen.OnlineLookup
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pasek wyboru produktu: otwarcie/zamknięcie, wyszukiwanie jak w Produktach/czacie, wybór zachowuje ilość, nowy produkt, szacunek AI, brak wyników bez internetu. */
class ProductPickerControllerTest {
    private fun community(name: String, brand: String?, code: String) = ProductData(0, name, brand, code, emptyList(), Nutrients100(120.0, 18.0, 4.0, 3.0), ProductSource.OFF, false)

    private fun env(online: Boolean? = false, exclusions: List<FoodExclusion> = emptyList()): Pair<Kit.FakeCatalog, ProductPickerController> {
        val cat = Kit.FakeCatalog(mutableListOf(Kit.product(1, "Serek wiejski naturalny", "Piątnica", Kit.cottage), Kit.product(2, "Ryż", n = Kit.rice)))
        cat.online = online
        cat.communityCountValue = 1
        cat.communityFn = { q -> if (q.lowercase().contains("twar")) listOf(community("Twaróg", "Polmlek", "590001"), community("Twaróg półtłusty", "Piątnica", "590002")) else emptyList() }
        return cat to ProductPickerController(cat, CoroutineScope(Dispatchers.Unconfined)) { exclusions }
    }

    @Test fun `otwarcie pokazuje skladnik, zamkniecie wraca do zwyklego widoku bez zmian`() = runBlocking {
        val (cat, c) = env()
        c.open("Twaróg 250 g")
        assertTrue(c.state.value.open); assertEquals("Twaróg 250 g", c.state.value.targetLabel)
        c.setQuery("ryz"); c.runSearch("ryz")
        assertEquals(listOf("Ryż"), c.state.value.hits.map { it.product.name })
        c.close()
        assertFalse(c.state.value.open); assertEquals("", c.state.value.query); assertTrue(c.state.value.hits.isEmpty())
        assertEquals(2, cat.all().size)                                                        // zamknięcie niczego nie zapisuje
    }

    @Test fun `wyszukiwanie laczy produkty uzytkownika i polska baze, odmiana i brak ogonkow`() = runBlocking {
        val (_, c) = env()
        c.open("składnik"); c.setQuery("twarogu"); c.runSearch("twarogu")
        val hits = c.state.value.hits
        assertEquals(setOf("Twaróg", "Twaróg półtłusty"), hits.map { it.product.name }.toSet())
        assertTrue(hits.all { it.sourceLabel.contains("polska baza") }); assertTrue(hits.all { "do potwierdzenia !" in it.flags })
        c.setQuery("serek wiejski"); c.runSearch("serek wiejski")
        assertEquals("Serek wiejski naturalny", c.state.value.hits.first().product.name); assertEquals("własne produkty", c.state.value.hits.first().sourceLabel)
    }

    @Test fun `wybor produktu zapisuje go w bazie i zwraca z id, a ilosc skladnika zostaje po stronie wywolujacego`() = runBlocking {
        val (cat, c) = env()
        c.open("Ser"); c.setQuery("twarog"); c.runSearch("twarog")
        val line = IngredientRef(null, "twarogu", 250.0)                                           // składnik przed wyborem
        val picked = c.pick(c.state.value.hits.first { it.product.brand == "Polmlek" })!!
        assertNotEquals(0L, picked.id); assertTrue(cat.all().any { it.id == picked.id })
        val after = line.copy(productId = picked.id, name = picked.name)                           // podstawienie produktu NIE rusza gramów
        assertEquals(250.0, after.grams, 0.0); assertEquals(picked.id, after.productId)
        assertFalse(c.state.value.open)                                                            // po wyborze pasek się zamyka
    }

    @Test fun `wykluczenia z profilu usuwaja produkty z wynikow`() = runBlocking {
        val (_, c) = env(exclusions = listOf(FoodExclusion("DISLIKE", "twaróg")))
        c.open("x"); c.setQuery("twarog"); c.runSearch("twarog")
        assertTrue(c.state.value.hits.isEmpty())
    }

    @Test fun `brak wynikow przy wylaczonym internecie pokazuje szukaj w internecie, zgoda wlacza i szuka`() = runBlocking {
        val (cat, c) = env(online = false)
        c.open("x"); c.setQuery("zzzxyz"); c.runSearch("zzzxyz")
        assertTrue(c.state.value.noResults); assertTrue(c.state.value.offerOnline)
        c.searchOnline()
        assertTrue(c.state.value.askOnlineConsent)                                                  // najpierw pytanie o zgodę, nic nie wysłano
        assertTrue(cat.searched.isEmpty())
        cat.webResults["zzzxyz"] = OnlineLookup.Hits(listOf(community("Zzzxyz online", "X", "590009")), "Dane: Open Food Facts")
        c.confirmOnline(true)
        assertEquals(true, cat.online); assertEquals(listOf("Zzzxyz online"), c.state.value.hits.map { it.product.name })
        assertEquals("internet (Open Food Facts)", c.state.value.hits.single().sourceLabel)
    }

    @Test fun `odmowa zgody na internet nie wlacza przelacznika`() = runBlocking {
        val (cat, c) = env(online = null)
        c.open("x"); c.setQuery("zzzxyz"); c.runSearch("zzzxyz"); c.searchOnline(); c.confirmOnline(false)
        assertNull(cat.online); assertFalse(c.state.value.askOnlineConsent); assertTrue(cat.searched.isEmpty())
    }

    @Test fun `szacunek AI zapisuje produkt ze zrodlem AI_ESTIMATE i wykrzyknikiem, bledy sa widoczne`() = runBlocking {
        val (cat, c) = env()
        cat.aiResults["dziwny produkt"] = AiEstimateOutcome.Estimated(ProductData(0, "dziwny produkt", null, null, emptyList(), Nutrients100(300.0, 10.0, 10.0, 40.0), ProductSource.AI_ESTIMATE, false))
        c.open("x"); c.setQuery("dziwny produkt")
        val p = c.estimateAi()!!
        assertEquals(ProductSource.AI_ESTIMATE, p.source); assertFalse(p.confirmed); assertNotEquals(0L, p.id)
        assertEquals(listOf("szacunek AI !"), PickerHit(p, "x").flags)
        // niespójny szacunek: brak produktu, komunikat z powodem, pasek zostaje otwarty
        cat.aiResults["zly"] = AiEstimateOutcome.Inconsistent("kcal nie zgadza się z makro")
        c.open("x"); c.setQuery("zly")
        assertNull(c.estimateAi()); assertTrue(c.state.value.message!!.contains("kcal nie zgadza się z makro")); assertTrue(c.state.value.open)
        // AI wyłączone / zbyt krótka nazwa
        c.setQuery("inny produkt"); assertNull(c.estimateAi()); assertTrue(c.state.value.message!!.contains("niedostępny"))
        c.setQuery("a"); assertNull(c.estimateAi()); assertTrue(c.state.value.message!!.contains("Wpisz nazwę"))
    }

    @Test fun `nowy produkt jest podstawiany od razu`() = runBlocking {
        val (_, c) = env()
        c.open("x")
        val created = ProductData(77, "Mój twaróg", null, null, emptyList(), Nutrients100(110.0, 17.0, 3.0, 3.0), ProductSource.OWN, true)
        assertEquals(created, c.pickCreated(created)); assertFalse(c.state.value.open)
    }

    @Test fun `kolejnosc wynikow wg uzycia i gwiazdka przy Moim domyslnym - tylko oznaczenie, nic nie wybrane`() = runBlocking {
        val a = Kit.product(1, "Mleko 2%", n = Kit.rice); val b = Kit.product(2, "Mleko 3,2%", n = Kit.rice); val cc = Kit.product(3, "Mleko 1,5%", n = Kit.rice)
        val cat = object : Kit.FakeCatalog(mutableListOf(a, b, cc)) {
            override suspend fun orderByUsage(candidates: List<ProductData>, phrase: String) = candidates.sortedBy { if (it.id == 2L) 0 else 1 }
            override fun defaultRefFor(phrase: String) = com.bioos.domain.ingredients.ProductRefs.of(b)
        }
        val c = ProductPickerController(cat, CoroutineScope(Dispatchers.Unconfined))
        c.open("mleko"); c.setQuery("mleko"); c.runSearch("mleko")
        val hits = c.state.value.hits
        assertEquals("Mleko 3,2%", hits.first().product.name); assertTrue(hits.first().isDefault); assertEquals(1, hits.count { it.isDefault })
        assertEquals("nic nie wybrane po cichu", 3, cat.all().size); assertTrue(c.state.value.open)
    }

    @Test fun `wyszukiwanie po przecinku znajduje wiele produktow naraz z tolerancja przestawionych liter i szybki plus nie zamyka wyszukiwarki`() = runBlocking {
        val cat = Kit.FakeCatalog(mutableListOf(
            Kit.product(1, "Masło ekstra 82%", "Mlekovita", Kit.cottage),
            Kit.product(2, "Jajko kurze", null, Kit.rice)
        ))
        cat.online = false
        cat.communityCountValue = 1
        cat.communityFn = { q ->
            if (q.lowercase().contains("twar")) listOf(community("Twaróg półtłusty", "Piątnica", "590002"))
            else emptyList()
        }
        val c = ProductPickerController(cat, CoroutineScope(Dispatchers.Unconfined))
        c.open("Szukaj produktu")
        c.setQuery("twarog, malso, jajko")
        c.runSearch("twarog, malso, jajko")
        val names = c.state.value.hits.map { it.product.name }.toSet()
        assertTrue("powinno znaleźć Twaróg półtłusty: $names", "Twaróg półtłusty" in names)
        assertTrue("powinno znaleźć Masło ekstra 82% mimo 'malso': $names", "Masło ekstra 82%" in names)
        assertTrue("powinno znaleźć Jajko kurze: $names", "Jajko kurze" in names)

        val picked1 = c.pickWithoutClosing(c.state.value.hits.first { it.product.name == "Twaróg półtłusty" })!!
        assertNotEquals(0L, picked1.id)
        assertTrue("po pickWithoutClosing wyszukiwarka zostaje otwarta", c.state.value.open)

        val picked2 = c.pickWithoutClosing(c.state.value.hits.first { it.product.name == "Masło ekstra 82%" })!!
        assertEquals(1L, picked2.id)
        assertTrue(c.state.value.open)
        assertTrue("zapytanie po przecinku oznacza grupy fraz", c.state.value.hits.all { it.termGroup != null })
    }

    @Test fun `searchReference zwraca surowe warzywa przed zupa o marce Pan Pomidor a pickTransient nie zapisuje do bazy`() = runBlocking {
        val tomatoRef = ProductData(
            id = 0L,
            name = "Tomatoes, red, ripe, raw, year round average",
            brand = null,
            barcode = null,
            aliases = listOf("pomidor", "pomidory"),
            nutrients = Nutrients100(18.0, 0.9, 0.2, 3.9),
            source = ProductSource.USDA,
            confirmed = true,
            polishLabel = "Pomidor, surowy"
        )
        val panPomidorSoup = community("Krupnik z ziemniakami", "Pan Pomidor", "590999")
        val cat = object : Kit.FakeCatalog(mutableListOf()) {
            override suspend fun searchReference(query: String, limit: Int): List<ProductData> =
                if (query.lowercase().contains("pomidor")) listOf(tomatoRef) else emptyList()
        }
        cat.online = false
        cat.communityCountValue = 1
        cat.communityFn = { q -> if (q.lowercase().contains("pomidor")) listOf(panPomidorSoup) else emptyList() }

        val c = ProductPickerController(cat, CoroutineScope(Dispatchers.Unconfined))
        c.open("Szukaj produktu")
        c.setQuery("pomidor")
        c.runSearch("pomidor")

        val hits = c.state.value.hits
        assertTrue(hits.isNotEmpty())
        assertEquals("Pomidor, surowy", hits.first().product.displayName)
        assertEquals("baza referencyjna (USDA)", hits.first().sourceLabel)

        val transient = c.pickTransient(hits.first())!!
        assertEquals(0L, transient.id)
        assertEquals("pickTransient nie dodaje produktu do Twoich produktów", 0, cat.all().size)
    }
}

