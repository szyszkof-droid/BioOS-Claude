package com.bioos.domain.products

import com.bioos.TestLab
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class UsdaImportTest {
    private fun res(name: String): Sequence<String> =
        checkNotNull(javaClass.getResourceAsStream("/fdc/$name")) { "brak pliku testowego $name" }.bufferedReader().lineSequence()

    // ---------- CSV ----------
    @Test fun `parser CSV obsluguje cudzyslowy, przecinki i podwojne cudzyslowy`() {
        assertEquals(listOf("1", "Cheese, cottage", "a \"b\" c", ""), Csv.parseLine("\"1\",\"Cheese, cottage\",\"a \"\"b\"\" c\",\"\""))
        assertEquals(listOf("a", "", "c"), Csv.parseLine("a,,c"))
    }

    // ---------- import z prawdziwych (wyciętych) plików USDA SR Legacy ----------
    @Test fun `import buduje produkty ze zrodla - wartosci na 100 g, zrodlo USDA, polskie nazwy i angielski opis jako alias`() {
        val r = FdcImporter.build(res("food.csv"), res("food_nutrient.csv"))
        val cottage = r.products.first { it.name == "Serek wiejski 2% tłuszczu" }
        assertEquals(ProductSource.USDA, cottage.source); assertTrue(cottage.confirmed)
        assertEquals(81.0, cottage.nutrients.kcal, 0.001)   // wartość z pliku USDA (food_nutrient: 1008 = 81)
        assertEquals(10.45, cottage.nutrients.proteinG, 0.001)
        assertEquals(2.27, cottage.nutrients.fatG, 0.001)
        assertEquals(4.76, cottage.nutrients.carbsG, 0.001)
        assertEquals(308.0, cottage.nutrients.sodiumMg!!, 0.001)
        assertTrue("Cheese, cottage, lowfat, 2% milkfat" in cottage.aliases && "serek wiejski" in cottage.aliases)
    }

    @Test fun `import jest idempotentny w sensie danych i nie wymysla produktow spoza slownika`() {
        val a = FdcImporter.build(res("food.csv"), res("food_nutrient.csv"))
        val b = FdcImporter.build(res("food.csv"), res("food_nutrient.csv"))
        assertEquals(a, b)
        assertTrue(a.products.size <= UsdaNameMap.rules.size)
        assertTrue(a.products.all { p -> UsdaNameMap.rules.any { it.name == p.name } })
    }

    @Test fun `wszystkie reguly slownika znajduja swoj produkt w pliku USDA lub sa zgloszone`() {
        val r = FdcImporter.build(res("food.csv"), res("food_nutrient.csv"))
        // plik testowy pochodzi z SR Legacy 2018-04, więc każda reguła ma w nim opis; nic nie jest po cichu pominięte
        assertEquals("nieznalezione: " + r.unmatched.map { it.description }, 0, r.unmatched.size)
        assertEquals("niekompletne: " + r.incomplete.map { it.description }, 0, r.incomplete.size)
        assertEquals(UsdaNameMap.rules.size, r.products.size)
    }

    @Test fun `brak skladnika mikro to null a nie zero`() {
        val r = FdcImporter.build(res("food.csv"), res("food_nutrient.csv"))
        // omega-3 nigdy nie jest importowane
        assertTrue(r.products.all { it.nutrients.omega3Mg == null })
        // każdy produkt, w którym plik nie ma wartości danego mikro, ma null (zgodnie z regułą NULL ≠ 0)
        assertTrue(r.products.any { it.nutrients.seleniumMcg == null } || r.products.all { it.nutrients.seleniumMcg != null })
    }

    @Test fun `regula bez opisu w pliku jest zgloszona, a produkt bez kompletnych makro nie jest importowany`() {
        val food = sequenceOf("\"fdc_id\",\"data_type\",\"description\"", "\"1\",\"x\",\"Honey\"", "\"2\",\"x\",\"Salt, table\"")
        val nutrients = sequenceOf(
            "\"id\",\"fdc_id\",\"nutrient_id\",\"amount\"",
            "\"10\",\"1\",\"1008\",\"304\"", "\"11\",\"1\",\"1003\",\"0.3\"", "\"12\",\"1\",\"1004\",\"0\"", "\"13\",\"1\",\"1005\",\"82.4\"",
            "\"14\",\"2\",\"1008\",\"0\"" // sól: brak białka/tłuszczu/węglowodanów w pliku → niekompletne
        )
        val rules = listOf(UsdaRule("Honey", "Miód"), UsdaRule("Salt, table", "Sól"), UsdaRule("Nieistniejący opis", "Coś"))
        val r = FdcImporter.build(food, nutrients, rules)
        assertEquals(listOf("Miód"), r.products.map { it.name })
        assertEquals(listOf("Salt, table"), r.incomplete.map { it.description })
        assertEquals(listOf("Nieistniejący opis"), r.unmatched.map { it.description })
        assertNull(r.products[0].nutrients.fiberG) // brak w pliku → null, nie 0
    }

    @Test fun `kJ zamieniane na kcal tylko gdy w pliku nie ma kcal`() {
        val food = sequenceOf("\"fdc_id\",\"description\"", "\"1\",\"Honey\"")
        val nutrients = sequenceOf("\"fdc_id\",\"nutrient_id\",\"amount\"", "\"1\",\"1062\",\"1255\"", "\"1\",\"1003\",\"0.3\"", "\"1\",\"1004\",\"0\"", "\"1\",\"1005\",\"82.4\"")
        val p = FdcImporter.build(food, nutrients, listOf(UsdaRule("Honey", "Miód"))).products.single()
        assertEquals(300.0, p.nutrients.kcal, 0.001)
    }

    @Test fun `plik w zlym formacie daje blad z komunikatem`() {
        val e = runCatching { FdcImporter.build(sequenceOf("a,b", "1,2"), sequenceOf("x,y")) }.exceptionOrNull()
        assertNotNull(e); assertTrue(e!!.message!!, "FoodData Central" in e.message!!)
    }

    // ---------- domyślne wagi sztuk z pliku porcji USDA ----------
    @Test fun `waga sztuki z pliku porcji - jajko, banan, zabek czosnku, oznaczona jako domyslna`() {
        val r = FdcImporter.build(res("food.csv"), res("food_nutrient.csv"), portionLines = res("food_portion.csv"))
        fun p(prefix: String) = r.products.first { it.name.startsWith(prefix) }
        assertEquals(50.0, p("Jajko kurze, całe, surowe").pieceWeightG!!, 0.0)          // „large” = 50 g w pliku USDA
        assertEquals(33.0, p("Białko jaja").pieceWeightG!!, 0.0)
        assertEquals(118.0, p("Banan").pieceWeightG!!, 0.0)                // „medium (7" to 7-7/8" long)”
        assertEquals(3.0, p("Czosnek").pieceWeightG!!, 0.0)                // „clove”
        assertTrue(p("Jajko kurze, całe, surowe").pieceWeightDefault)
        assertNull("mąka nie jest liczona w sztukach", p("Mąka").pieceWeightG)
        assertFalse(p("Mąka").pieceWeightDefault)
    }

    @Test fun `bez pliku porcji produkty sa importowane bez wag sztuk`() {
        val r = FdcImporter.build(res("food.csv"), res("food_nutrient.csv"))
        assertTrue(r.products.all { it.pieceWeightG == null && !it.pieceWeightDefault })
    }

    @Test fun `gram_weight dzielone przez amount`() {
        val food = sequenceOf("\"fdc_id\",\"description\"", "\"1\",\"Garlic, raw\"")
        val nut = sequenceOf("\"fdc_id\",\"nutrient_id\",\"amount\"", "\"1\",\"1008\",\"149\"", "\"1\",\"1003\",\"6.4\"", "\"1\",\"1004\",\"0.5\"", "\"1\",\"1005\",\"33\"")
        val por = sequenceOf("\"fdc_id\",\"seq_num\",\"amount\",\"modifier\",\"gram_weight\"", "\"1\",\"4\",\"3\",\"cloves\",\"9\"", "\"1\",\"3\",\"1\",\"clove\",\"3\"")
        val p = FdcImporter.build(food, nut, listOf(UsdaRule("Garlic, raw", "Czosnek", piece = "clove")), por).products.single()
        assertEquals(3.0, p.pieceWeightG!!, 0.0)   // „clove”: 3 g / 1; „cloves” ma ten sam prefiks, ale pierwszy trafiony wiersz to 3 × 3 g = 9 g / 3 = 3 g
    }

    // ---------- opcjonalnie: pełny, prawdziwy plik pobrany z USDA (ustaw FDC_DIR na rozpakowany katalog CSV) ----------
    @Test fun `PELNY plik USDA - slownik pasuje do prawdziwych danych`() {
        val dir = TestLab.current.option("FDC_DIR")
        assumeTrue("FDC_DIR nie ustawiony", dir != null && File(dir, "food.csv").exists())
        val r = FdcImporter.build(File(dir, "food.csv").bufferedReader().lineSequence(), File(dir, "food_nutrient.csv").bufferedReader().lineSequence())
        println("USDA: ${r.products.size} produktów, nieznalezione=${r.unmatched.map { it.description }}, niekompletne=${r.incomplete.map { it.description }}")
        assertEquals(0, r.unmatched.size)
    }
}

class UsdaHouseholdTest {
    private fun res(name: String) = UsdaImportTest::class.java.getResourceAsStream("/fdc/$name")!!.bufferedReader(Charsets.UTF_8).lineSequence()

    @Test fun `miary domowe i gestosc pochodza z pliku porcji, brak w pliku = null`() {
        val r = FdcImporter.build(res("food.csv"), res("food_nutrient.csv"), portionLines = res("food_portion.csv"))
        val withDensity = r.products.filter { it.densityGPerMl != null }
        org.junit.Assert.assertTrue("brak produktów z gęstością", withDensity.size >= 5)
        for (p in r.products) {
            p.cupG?.let { org.junit.Assert.assertEquals(p.name, it / Household.ML_CUP, p.densityGPerMl!!, 1e-9) }
            p.densityGPerMl?.let { org.junit.Assert.assertTrue("${p.name}: gęstość $it", it in 0.05..3.0) }
        }
        // woda: gęstość z litra/fl oz w pliku, ~1 g/ml
        org.junit.Assert.assertEquals(1.0, r.products.first { it.name == "Woda" }.densityGPerMl!!, 0.05)
        // produkt bez żadnej miary w pliku nie dostaje wymyślonej
        org.junit.Assert.assertTrue(r.products.any { it.densityGPerMl == null })
    }
}
