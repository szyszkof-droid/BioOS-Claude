package com.bioos.domain.kitchen

import com.bioos.domain.products.UsageStat
import org.junit.Assert.*
import org.junit.Test

class IngredientDictationTest {
    @Test fun fullShoppingListWithCorrection() {
        val result = IngredientDictation.parse("200 gram serka wiejskiego protein plus łaciate, 2 banany, 100 gramow kako dekomoreno, 200 mililitrow mleka. lyzeczka majonezu. sol pieprz, lyzka cukru, a nie jednak 100 gram, keczup 3 lyzeczki.")
        assertTrue(result.unrecognized.toString(), result.unrecognized.isEmpty())
        assertNull(result.previousCorrection)
        val items = result.ingredients
        assertEquals(listOf("serka wiejskiego protein plus łaciate", "banany", "kako dekomoreno", "mleka", "majonezu", "sól", "pieprz", "cukru", "keczup"), items.map { it.product })
        assertEquals(listOf(200.0, null, 100.0, null, null, null, null, 100.0, null), items.map { it.quantity.grams })
        assertEquals(2.0, items[1].quantity.pieces)
        assertEquals("200 ml", items[3].quantity.measure)
        assertEquals("1 lyzeczka", items[4].quantity.measure)
        assertEquals("3 lyzeczki", items[8].quantity.measure)
    }

    @Test fun decimalsAndCorrectionsInNextUtterance() {
        val list = IngredientDictation.parse("a nie, jednak 100 gram, 0,2 litra mleka 3,2%")
        assertEquals(Quantity(grams = 100.0), list.previousCorrection)
        assertEquals(ToolCall.AddIngredient("mleka 3,2%", Quantity(measure = "200 ml")), list.ingredients.single())
        assertTrue(list.unrecognized.isEmpty())
    }

    @Test fun speechWithoutPunctuationKeepsPercentWithMilk() {
        val list = IngredientDictation.parse("200 ml mleka 3,2% 2 banany 100 g cukru")
        assertEquals(listOf("mleka 3,2%", "banany", "cukru"), list.ingredients.map { it.product })
        assertTrue(list.unrecognized.isEmpty())
    }

    @Test fun compoundNumberWordsFractionsAndHalves() {
        val chicken = IngredientDictation.parse("dwieście pięćdziesiąt gramów kurczaka")
        assertEquals(listOf(ToolCall.AddIngredient("kurczaka", Quantity(grams = 250.0))), chicken.ingredients)
        assertTrue(chicken.unrecognized.isEmpty())
        assertEquals(Quantity(grams = 150.0), IngredientDictation.parse("sto pięćdziesiąt gram ryżu").ingredients.single().quantity)
        assertEquals(Quantity(grams = 25.0), IngredientDictation.parse("dwadzieścia pięć gram orzechów").ingredients.single().quantity)
        assertEquals(Quantity(grams = 1000.0), IngredientDictation.parse("tysiąc gram ziemniaków").ingredients.single().quantity)
        assertEquals(Quantity(pieces = 12.0), IngredientDictation.parse("dwanaście jajek").ingredients.single().quantity)
        assertEquals(Quantity(pieces = 1.5), IngredientDictation.parse("półtora banana").ingredients.single().quantity)
        assertEquals(Quantity(pieces = 0.5), IngredientDictation.parse("pół cebuli").ingredients.single().quantity)
        val half = IngredientDictation.parse("dwa i pół jajka")
        assertEquals(listOf("jajka"), half.ingredients.map { it.product })
        assertEquals(2.5, half.ingredients.single().quantity.pieces!!, 1e-9)
        assertTrue(half.unrecognized.isEmpty())
        assertEquals("250 gramow", PolishNumberWords.normalize("dwiescie piecdziesiat gramow"))
        assertEquals("2.5", PolishNumberWords.normalize("dwa i pol"))
    }

    @Test fun percentLabelIsNotAnAmountAndDoesNotSplit() {
        val milk = IngredientDictation.parse("200 ml mleka 3,2%").ingredients.single()
        assertEquals("mleka 3,2%", milk.product); assertEquals("200 ml", milk.quantity.measure)
        val list = IngredientDictation.parse("serek 5% 200 g 2 banany")
        assertEquals(listOf("serek 5%", "banany"), list.ingredients.map { it.product })
        assertEquals(listOf(200.0, null), list.ingredients.map { it.quantity.grams })
        assertTrue(list.unrecognized.isEmpty())
    }

    @Test fun kitchenUnitsDkgClovesHandfulSlicesJarsCansCubesPinch() {
        fun q(t: String) = IngredientDictation.parse(t).ingredients.single().quantity
        assertEquals(Quantity(grams = 100.0), q("10 dkg sera"))
        assertEquals(Quantity(grams = 150.0), q("15 deko szynki"))
        assertEquals(Quantity(grams = 200.0), q("20 dekagramów twarogu"))
        // B08: konkretna jednostka (ząbek, garść, słoik, puszka, kostka, plaster) zostaje miarą — gramy liczy MeasureResolver dla produktu
        assertEquals(Quantity(measure = "2 ząbki"), q("2 ząbki czosnku"))
        assertEquals(Quantity(measure = "3 ząbki"), q("trzy ząbki czosnku"))
        assertEquals(Quantity(measure = "1 ząbek"), q("ząbek czosnku"))
        assertEquals(Quantity(measure = "1 garść"), q("garść orzechów"))
        assertEquals(Quantity(measure = "2 plastry"), q("dwa plastry sera"))          // SLICE → MeasureResolver
        assertEquals(Quantity(measure = "1 kromka"), q("kromka chleba"))
        assertEquals(Quantity(measure = "1 słoik"), q("słoik ogórków"))
        assertEquals(Quantity(measure = "2 puszki"), q("2 puszki pomidorów"))
        assertEquals(Quantity(measure = "1 kostka"), q("kostka masła"))
        assertEquals(Quantity(measure = "1 szczypta"), q("szczypta soli"))
        assertEquals(Quantity(pieces = 2.0), q("2 sztuki bułek"))                    // zwykła sztuka nadal liczbą sztuk
        assertEquals(Quantity(pieces = 3.0), q("3 jajka"))
    }

    @Test fun measureResolverB08ClovesCansAndOtherUnitsNeverUseWholePieceWeight() {
        val base = Kit.catalogProducts().first()
        val garlic = base.copy(id = 501, name = "Czosnek", aliases = emptyList(), pieceWeightG = 50.0)       // waga główki w danych
        val cloves = MeasureResolver.resolve("3 ząbki", garlic, "czosnku") as MeasureOutcome.Grams
        assertEquals(15.0, cloves.grams, 1e-9)                                                               // 3 × 5 g, nie 150 g
        assertTrue(cloves.warn)
        assertEquals(50.0, (MeasureResolver.resolve("1 główka", garlic, "czosnku") as MeasureOutcome.Grams).grams, 1e-9)

        val tomato = base.copy(id = 502, name = "Pomidor, surowy", aliases = emptyList(), pieceWeightG = 123.0)
        val can = MeasureResolver.resolve("1 puszka", tomato, "pomidorów")
        assertTrue("wynik: $can", can is MeasureOutcome.Unresolved)                                         // nie 123 g świeżego pomidora
        assertTrue((can as MeasureOutcome.Unresolved).question, "masę netto" in can.question)
        val canned = base.copy(id = 503, name = "Pomidory krojone z puszki", aliases = emptyList(), pieceWeightG = 400.0)
        assertEquals(800.0, (MeasureResolver.resolve("2 puszki", canned, "pomidorów") as MeasureOutcome.Grams).grams, 1e-9)

        val nuts = base.copy(id = 504, name = "Orzechy włoskie", aliases = emptyList(), pieceWeightG = 4.0)
        assertEquals(30.0, (MeasureResolver.resolve("1 garść", nuts, "orzechów") as MeasureOutcome.Grams).grams, 1e-9)
        val butter = base.copy(id = 505, name = "Masło extra", aliases = emptyList(), pieceWeightG = 5.0)
        assertEquals(200.0, (MeasureResolver.resolve("1 kostka", butter, "masła") as MeasureOutcome.Grams).grams, 1e-9)
        val parsley = base.copy(id = 506, name = "Natka pietruszki", aliases = emptyList(), pieceWeightG = 1.0)
        assertTrue(MeasureResolver.resolve("1 pęczek", parsley, "natki") is MeasureOutcome.Unresolved)        // brak wagi pęczka → pytanie o gramy
        assertTrue(MeasureResolver.resolve("1 słoik", base.copy(id = 507, name = "Ogórki konserwowe", aliases = emptyList(), pieceWeightG = 60.0), "ogórków") is MeasureOutcome.Unresolved)
    }

    @Test fun b07HalfAfterConjunctionSplitsOnlyAfterAName() {
        val l = IngredientDictation.parse("200 g ryżu i pół banana")
        assertEquals(listOf(ToolCall.AddIngredient("ryżu", Quantity(grams = 200.0)), ToolCall.AddIngredient("banana", Quantity(pieces = 0.5))), l.ingredients)
        assertTrue(l.unrecognized.isEmpty())
        // „dwa i pół” / „2 i pół” przed nazwą nadal jedną ilością
        assertEquals(2.5, IngredientDictation.parse("dwa i pół jajka").ingredients.single().quantity.pieces!!, 1e-9)
        assertEquals(2.5, IngredientDictation.parse("2 i pół jajka").ingredients.single().quantity.pieces!!, 1e-9)
        assertEquals(listOf("ryżu", "jajka"), IngredientDictation.parse("100 g ryżu i dwa i pół jajka").ingredients.map { it.product })
    }

    @Test fun b07SeparateProductAfterCompleteItemIsNotGluedToIt() {
        val text = "200 ml mleka 3,2% i serek wiejski 5% tłuszczu i 2 plastry sera żółtego"
        val kitchen = IngredientDictation.parse(text)                                 // Kuchnia: produkt bez ilości → do dopytania
        assertEquals(listOf("mleka 3,2%", "sera żółtego"), kitchen.ingredients.map { it.product })
        assertEquals(listOf("200 ml", "2 plastry"), kitchen.ingredients.map { it.quantity.measure })
        assertEquals(listOf("serek wiejski 5% tłuszczu"), kitchen.unrecognized)
        val bare = IngredientDictation.parse(text, allowBareNames = true)             // Dieta: osobny produkt bez gramatury
        assertEquals(listOf("mleka 3,2%", "serek wiejski 5% tłuszczu", "sera żółtego"), bare.ingredients.map { it.product })
        assertEquals(Quantity(), bare.ingredients[1].quantity)

        // bez zmian: wspólna gramatura w dopełniaczu i dodatki w narzędniku po „z”
        assertEquals(listOf("sera i szynki"), IngredientDictation.parse("200 g sera i szynki").ingredients.map { it.product })
        assertEquals(listOf("sera i szynki"), IngredientDictation.parse("200 g sera i szynki", allowBareNames = true).ingredients.map { it.product })
        assertEquals(listOf("owsianki z bananem i miodem"), IngredientDictation.parse("300 g owsianki z bananem i miodem", allowBareNames = true).ingredients.map { it.product })
        // nazwa w mianowniku po pełnej pozycji, gdy dalej stoi kolejna pozycja z ilością
        assertEquals(listOf("ryżu", "chleb żytni", "jajka"), IngredientDictation.parse("200 g ryżu i chleb żytni i 2 jajka", allowBareNames = true).ingredients.map { it.product })
    }

    @Test fun slicesResolveThroughPieceUnitSliceInMeasureResolver() {
        val base = Kit.catalogProducts().first()
        val cheese = base.copy(id = 401, name = "Ser żółty gouda", aliases = emptyList(), pieceWeightG = null)
        val bread = base.copy(id = 402, name = "Chleb żytni", aliases = emptyList(), pieceWeightG = null)
        val pineapple = base.copy(id = 403, name = "Ananas", aliases = emptyList(), pieceWeightG = 25.0)
        assertEquals(40.0, (MeasureResolver.resolve("2 plastry", cheese, "sera") as MeasureOutcome.Grams).grams, 1e-9)
        assertEquals(35.0, (MeasureResolver.resolve("1 kromka", bread, "chleba") as MeasureOutcome.Grams).grams, 1e-9)
        val fallback = MeasureResolver.resolve("2 plastry", pineapple, "ananasa") as MeasureOutcome.Grams
        assertEquals(50.0, fallback.grams, 1e-9); assertTrue(fallback.warn)                   // bez wagi plastra: waga sztuki produktu, z „!”
        assertTrue(MeasureResolver.resolve("2 plastry", base.copy(id = 404, name = "Tofu", aliases = emptyList(), pieceWeightG = null), "tofu") is MeasureOutcome.Unresolved)
    }

    @Test fun trailingAmountsWithAndWithoutConjunction() {
        for (t in listOf("kurczak 200 g i ryż 100 g", "kurczak 200 g ryż 100 g", "kurczak 200 g oraz ryż 100 g")) {
            val l = IngredientDictation.parse(t)
            assertEquals(t, listOf(ToolCall.AddIngredient("kurczak", Quantity(grams = 200.0)), ToolCall.AddIngredient("ryż", Quantity(grams = 100.0))), l.ingredients)
            assertTrue(t, l.unrecognized.isEmpty())
        }
        assertEquals(listOf("kurczaka", "ryż"), IngredientDictation.parse("200 g kurczaka i ryż 100 g").ingredients.map { it.product })
        assertEquals(listOf("czosnek", "oliwa"), IngredientDictation.parse("czosnek 2 ząbki oliwa 1 łyżka").ingredients.map { it.product })
        // nazwa bez własnej ilości po spójniku zostaje w pozycji (jak dotąd)
        assertEquals(listOf("sera i szynki"), IngredientDictation.parse("200 g sera i szynki").ingredients.map { it.product })
    }

    @Test fun timeAndTemperatureDoNotCreateIngredients() {
        val l = IngredientDictation.parse("20 minut w 180 stopniach", allowBareNames = true)
        assertTrue(l.ingredients.toString(), l.ingredients.isEmpty())
        assertEquals(1, l.unrecognized.size)
        val mixed = IngredientDictation.parse("200 g kurczaka, piecz 20 minut w 180 stopniach", allowBareNames = true)
        assertEquals(listOf("kurczaka"), mixed.ingredients.map { it.product })
        assertTrue(mixed.ingredients.none { "minut" in it.product || "stopni" in it.product })
        assertTrue(IngredientDictation.parse("gotuj 2 godziny").ingredients.isEmpty())
    }

    @Test fun freshMilkWinsWithinMatchingVariantsOnly() {
        val base = Kit.catalogProducts().first()
        fun milk(id: Long, name: String, brand: String) = base.copy(id = id, name = name, brand = brand, barcode = null)
        val milks = listOf(milk(1, "Mleko UHT 3,2%", "Mleczna Dolina"), milk(2, "Mleko 2%", "Łaciate"),
            milk(3, "Mleko kokosowe", "X"), milk(4, "Mleko czekoladowe", "Y"))
        val usage = mapOf(1L to UsageStat(1, 30), 2L to UsageStat(20, 10), 3L to UsageStat(2, 80), 4L to UsageStat(3, 90))
        fun choose(name: String) = DictationProductChoice.choose(name, milks, usage, emptyList())?.product?.id
        assertEquals(1L, choose("mleka"))
        assertEquals(2L, choose("mleko 2%"))
        assertNull(choose("mleko Piątnica"))
    }
}
