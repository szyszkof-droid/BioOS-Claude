package com.bioos.domain.products

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProductSearchTest {

    private fun p(id: Long, name: String, brand: String? = null, aliases: List<String> = emptyList(), barcode: String? = null, confirmed: Boolean = true) =
        ProductData(id, name, brand, barcode, aliases, Nutrients100(100.0, 10.0, 5.0, 10.0), ProductSource.OWN, confirmed)

    private val serek = p(1, "Serek wiejski naturalny", "Piątnica")
    private val serekLight = p(2, "Serek wiejski light", "Mlekovita")
    private val kakao = p(3, "Kakao ciemne", "Deco Moreno")
    private val maslo = p(4, "Masło extra", "Łaciate", aliases = listOf("masło ekstra"))
    private val jajka = p(5, "Jajka kurze", aliases = listOf("jajko", "jajo"))
    private val mleko = p(6, "Mleko 2%", "Łaciate", barcode = "4006381333931")
    private val all = listOf(serek, serekLight, kakao, maslo, jajka, mleko)

    private fun top(q: String) = ProductSearch.search(q, all).firstOrNull()?.product

    @Test fun `dokladna fraza z ogonkami`() = assertEquals(serek, top("serek wiejski piątnica"))

    @Test fun `bez ogonkow i wielkich liter`() = assertEquals(serek, top("SEREK WIEJSKI PIATNICA"))

    @Test fun `odmiana - serka wiejskiego`() = assertEquals(serek, top("serka wiejskiego piątnica"))

    @Test fun `marka rozstrzyga miedzy podobnymi produktami`() {
        assertEquals(serekLight, top("serek wiejski mlekovita"))
        assertEquals(serek, top("serek wiejski piatnica"))
    }

    @Test fun `literowka w marce - deco morena zamiast moreno`() = assertEquals(kakao, top("kakao deco morena"))

    @Test fun `literowka w nazwie - kako deco moreno`() = assertEquals(kakao, top("kako deco moreno"))

    @Test fun `alias - jajko znajduje jajka`() = assertEquals(jajka, top("jajko"))

    @Test fun `alias z innym zapisem - maslo ekstra`() = assertEquals(maslo, top("maslo ekstra"))

    @Test fun `przedrostek - uzytkownik jeszcze pisze`() = assertEquals(serek, top("serek wiejski piat"))

    @Test fun `gramatura w zapytaniu nie psuje wyniku`() = assertEquals(serek, top("200 g serek wiejski piątnica"))

    @Test fun `nieznany produkt daje pusta liste`() {
        assertTrue(ProductSearch.search("pomidor", all).isEmpty())
        assertTrue(ProductSearch.search("   ", all).isEmpty())
    }

    @Test fun `trzy slowa - jedno pudlo dozwolone, dwa slowa - oba musza trafic`() {
        assertEquals(serek, top("serek wiejski piatnica ziolowy"))
        assertTrue(ProductSearch.search("serek ziolowy", all).isEmpty())
    }

    @Test fun `niepotwierdzony produkt przegrywa z potwierdzonym o tym samym dopasowaniu`() {
        val off = p(10, "Serek wiejski naturalny", "Piątnica", confirmed = false)
        val hits = ProductSearch.search("serek wiejski piatnica", listOf(off, serek))
        assertEquals(serek, hits.first().product)
    }

    @Test fun `kod kreskowy - dokladne dopasowanie po samych cyfrach`() {
        assertEquals(mleko, ProductSearch.byBarcode("4006 3813 33931", all))
        assertEquals(null, ProductSearch.byBarcode("5901234123457", all))
    }

    @Test fun `tokenScore - granice`() {
        assertEquals(1.0, ProductSearch.tokenScore("moreno", "moreno"), 1e-9)
        assertTrue(ProductSearch.tokenScore("morena", "moreno") >= 0.6)
        assertEquals(0.0, ProductSearch.tokenScore("kot", "kit"), 1e-9) // 3 litery: zero błędów
        assertEquals(0.0, ProductSearch.tokenScore("mleko", "mieso"), 1e-9)
    }

    @Test fun `damerau-levenshtein - przestawienie sasiednich liter pasuje (malso do maslo), a falszywe pary jak Spolem i Sol kuchenna nie pasuja`() {
        assertEquals(1, PolishText.levenshtein("malso", "maslo"))
        assertTrue(ProductSearch.tokenScore("malso", "maslo") >= 0.6)
        assertEquals(maslo, top("malso"))

        val sol = p(20, "Sól kuchenna")
        val spolem = p(21, "Majonez Kielecki", "Społem")
        assertTrue(ProductSearch.search("Społem", listOf(sol)).isEmpty())
        assertTrue(ProductSearch.search("Sól kuchenna", listOf(spolem)).isEmpty())
    }

    @Test fun `searchMulti - wyszukiwanie po przecinku znajduje wszystkie wymienione produkty`() {
        val twarog = p(30, "Twaróg półtłusty", "Piątnica")
        val catalog = all + twarog
        val hits = ProductSearch.searchMulti("twarog, malso, jajko", catalog).map { it.product }
        assertTrue(twarog in hits)
        assertTrue(maslo in hits)
        assertTrue(jajka in hits)
    }

    @Test fun `polishLabel jest indeksowany a dopasowanie tylko po marce przegrywa z nazwa produktu`() {
        val tomatoRef = ProductData(
            id = 0L,
            name = "Tomatoes, red, ripe, raw, year round average",
            brand = null,
            barcode = null,
            aliases = listOf("pomidory"),
            nutrients = Nutrients100(18.0, 0.9, 0.2, 3.9),
            source = ProductSource.USDA,
            confirmed = true,
            polishLabel = "Pomidor, surowy"
        )
        val soupBrand = ProductData(
            id = 0L,
            name = "Krupnik z ziemniakami",
            brand = "Pan Pomidor",
            barcode = "590111",
            aliases = emptyList(),
            nutrients = Nutrients100(45.0, 1.5, 1.0, 7.0),
            source = ProductSource.OFF,
            confirmed = false
        )
        val hits = ProductSearch.search("pomidor", listOf(soupBrand, tomatoRef))
        assertEquals(tomatoRef, hits.first().product)
        assertTrue("zupa marki Pan Pomidor nadal znajdowana po marce", ProductSearch.search("Pan Pomidor", listOf(soupBrand, tomatoRef)).first().product == soupBrand)
    }
}
