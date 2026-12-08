package com.bioos.domain.products

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Źródło USDA (sugerowana atrybucja FoodData Central) jest w nagłówku assetu SR Legacy, w stałej pokazywanej w „O aplikacji” i w kopii „Baza produktów”. */
class UsdaAttributionTest {
    private val needed = "U.S. Department of Agriculture, Agricultural Research Service, Beltsville Human Nutrition Research Center, FoodData Central"

    @Test fun `stala atrybucji ma sugerowany zapis USDA`() { assertEquals(needed, UsdaAsset.ATTRIBUTION) }

    @Test fun `naglowek assetu SR Legacy zawiera zrodlo i licencje`() {
        val header = File("src/main/assets/usda_sr_legacy.tsv").useLines(Charsets.UTF_8) { it.first() }
        assertTrue(header, header.startsWith("#") && header.contains(needed) && header.contains("CC0 1.0") && header.contains("kwiecien 2018"))
    }

    @Test fun `ekran O aplikacji uzywa stalej atrybucji`() {
        val about = File("src/main/java/com/bioos/ui/about/AboutSection.kt").readText(Charsets.UTF_8)
        assertTrue(about.contains("UsdaAsset.ATTRIBUTION") && about.contains("CC0 1.0"))
    }

    @Test fun `kopia Baza produktow podaje zrodlo USDA z zapisem sugerowanym`() {
        val usda = com.bioos.domain.micro.ProductsLicenses.entries.single { it.first == "USDA FoodData Central" }
        assertTrue(usda.third, usda.third.contains(needed) && usda.second.contains("CC0 1.0"))
    }
}
