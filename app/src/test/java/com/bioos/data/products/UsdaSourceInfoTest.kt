package com.bioos.data.products

import com.bioos.domain.products.FdcImporter
import com.bioos.domain.products.ProductSource
import com.bioos.domain.products.UsdaSourceInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Przy produkcie z bazy startowej widać pełny opis pozycji źródłowej USDA i wydanie zbioru: jajko surowe, na twardo i jajecznica to RÓŻNE pozycje (143 / 155 / 149 kcal/100 g w pliku). */
class UsdaSourceInfoTest {
    private fun res(name: String) = checkNotNull(javaClass.getResourceAsStream("/fdc/$name")) { name }.bufferedReader().readLines()
    private val built by lazy { FdcImporter.build(res("food.csv").asSequence(), res("food_nutrient.csv").asSequence(), portionLines = res("food_portion.csv").asSequence()) }

    @Test fun `jajko surowe, na twardo i jajecznica wskazuja rozne pozycje zrodlowe z wartosciami z pliku`() {
        val raw = built.products.first { it.name == "Jajko kurze, całe, surowe" }
        val hard = built.products.first { it.name == "Jajko kurze ugotowane na twardo" }
        val scrambled = built.products.first { it.name == "Jajecznica (jajka smażone na patelni)" }
        assertEquals("Egg, whole, raw, fresh", UsdaSourceInfo.description(raw))
        assertEquals("Egg, whole, cooked, hard-boiled", UsdaSourceInfo.description(hard))
        assertEquals("Egg, whole, cooked, scrambled", UsdaSourceInfo.description(scrambled))
        assertEquals(143.0, raw.nutrients.kcal, 0.5); assertEquals(155.0, hard.nutrients.kcal, 0.5); assertEquals(149.0, scrambled.nutrients.kcal, 0.5)
        val t = UsdaSourceInfo.text(hard)!!
        assertTrue(t, t.contains("USDA FoodData Central, SR Legacy") && t.contains("kwiecień 2018") && t.contains("„Egg, whole, cooked, hard-boiled”"))
    }

    @Test fun `produkty spoza USDA nie maja opisu zrodla USDA`() {
        val own = built.products.first().copy(source = ProductSource.OWN)
        assertNull(UsdaSourceInfo.text(own)); assertNull(UsdaSourceInfo.description(own))
    }

    @Test fun `kazdy produkt z bazy startowej ma opis pozycji zrodlowej`() {
        assertTrue(built.products.isNotEmpty()); assertTrue(built.products.all { UsdaSourceInfo.description(it) != null })
    }
}
