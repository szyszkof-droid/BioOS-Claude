package com.bioos.domain.dishes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Klasy reguł wydobycia nazwy składnika — testy syntetyczne (po jednej klasie), niezależne od zbiorów kontrolnych. */
class IngredientNameRulesTest {
    private fun n(line: String) = IngredientLine.nameOf(line)

    // 1. przypisy
    @Test fun `przypisy i gwiazdki sa usuwane`() {
        assertEquals("mąka pszenna", n("200 g mąka pszenna [1]"))
        assertEquals("cukier", n("100 g cukier*"))
        assertEquals("masło", n("2 łyżki masło †"))
    }

    // 2. ceny i waluty
    @Test fun `ceny i waluty nie wchodza do nazwy`() {
        assertEquals("bacon", n("5 slices bacon ($1.41)"))
        assertEquals("rice", n("2 cups rice $0.89"))
        assertEquals("ser", n("200 g ser 5,99 zł"))
        assertEquals("flour", n("1 cup flour £1.20)"))
    }

    // 3. nawiasy i uwagi
    @Test fun `nawiasy zagniezdzone i niedomkniete`() {
        assertEquals("bacon", n("5 slices bacon (diced, (4 oz.) $1.41)"))
        assertEquals("sugar", n("1 cup sugar (see note (1))"))
        assertEquals("mleko", n("250 ml mleko (ciepłe"))
        assertEquals("tomatoes", n("2 tomatoes)"))
    }

    // 4. uwagi po przecinku, np., plus
    @Test fun `uwagi po przecinku np plus i plus znak`() {
        assertEquals("mąka pszenna", n("370 g mąka pszenna np. tortowa lub krupczatka"))
        assertEquals("parsley", n("25 g parsley, plus whole leaves to serve"))
        assertEquals("butter", n("2 tbsp butter plus extra for greasing"))
        assertEquals("flour", n("1 cup flour + 2 tbsp for dusting"))
        assertEquals("sól", n("1 łyżeczka sól; więcej do smaku"))
    }

    // 5. przeznaczenie: do smaku, do smażenia ..., to taste, for frying ...
    @Test fun `przeznaczenie nie jest nazwa`() {
        assertEquals("sól", n("sól do smaku"))
        assertEquals("oleju", n("1–2 łyżki oleju do smażenia"))
        assertEquals("pieprz", n("pieprz do smaku"))
        assertEquals("salt", n("salt to taste"))
        assertEquals("olive oil", n("2 tbsp olive oil for frying"))
        assertEquals("cukru pudru", n("2 łyżki cukru pudru do posypania"))
    }

    @Test fun `do pieczenia jest czescia nazwy proszku`() {
        assertEquals("proszku do pieczenia", n("1 płaska łyżeczka proszku do pieczenia"))
        assertEquals("sody oczyszczonej", n("1/2 łyżeczki sody oczyszczonej"))
    }

    // 6. opisy przygotowania na końcu
    @Test fun `opisy przygotowania na koncu sa usuwane`() {
        assertEquals("walnuts", n("50g walnuts roughly chopped"))
        assertEquals("onion", n("1 onion finely diced"))
        assertEquals("garlic", n("2 garlic cloves roughly chopped"))
        assertEquals("carrots", n("3 carrots peeled and sliced"))
        assertEquals("masło", n("100 g masło roztopione"))
        assertEquals("cebula", n("1 cebula drobno posiekana"))
    }

    @Test fun `przymiotnik przed nazwa zostaje`() {
        assertEquals("chopped tomatoes", n("400 g chopped tomatoes"))
        assertEquals("grated cheese", n("100 g grated cheese"))
        assertEquals("sliced almonds", n("30 g sliced almonds"))
    }

    // 7. początek: liczby, zakresy, zlepione, miary
    @Test fun `zakresy i zlepione jednostki na poczatku`() {
        assertEquals("extra virgin olive oil", n("125-150ml extra virgin olive oil"))
        assertEquals("sosu sojowego", n("3–4 łyżki sosu sojowego"))
        assertEquals("flour", n("2 to 3 cups flour"))
        assertEquals("mleka", n("2 do 3 szklanki mleka"))
        assertEquals("ginger", n("10g ginger"))
        assertEquals("ziemniaki", n("1,5 kg ziemniaki"))
    }

    @Test fun `miary opisowe na poczatku`() {
        assertEquals("soku z cytryny", n("kilka kropli soku z cytryny"))
        assertEquals("cynamonu", n("1 płaska łyżeczka cynamonu"))
        assertEquals("miodu", n("1 czubata łyżka miodu"))
        assertEquals("bacon", n("5 slices bacon"))
        assertEquals("soli", n("odrobina soli"))
        assertEquals("kakao", n("opcjonalnie kilka łyżek kakao"))
    }

    @Test fun `zwykle nazwy nie sa psute`() {
        assertEquals("Liść laurowy", n("1 Sztuka Liść laurowy"))
        assertEquals("kasza gryczana", n("100 g kasza gryczana"))
        assertEquals("pieprz czarny", n("pieprz czarny"))
        assertEquals("ziele angielskie", n("3 ziarenka ziele angielskie"))
    }

    // 9. opakowanie puszka/can to STAN produktu, nie tylko jednostka
    @Test fun `puszka i can zostaja jako stan produktu`() {
        assertEquals("canned chopped tomatoes", n("400g can chopped tomatoes"))
        assertEquals("pomidorów z puszki", n("1 puszka pomidorów"))
        assertEquals("canned beans", n("2 cans of beans"))
        assertEquals("pomidory z puszki", n("2 puszki pomidory z puszki"))
        assertEquals("tomatoes", n("2 tomatoes"))
    }

    // 8. dwa składniki w jednej linii
    @Test fun `lista po etykiecie i each A and B`() {
        assertEquals(listOf("cukier puder", "sok z cytryny"), IngredientNameRules.listParts("lukier: cukier puder, sok z cytryny"))
        assertEquals(listOf("salt", "pepper"), IngredientNameRules.listParts("each salt and pepper"))
    }

    @Test fun `linia z ilosciami i alternatywa to nie lista`() {
        assertNull(IngredientNameRules.listParts("2 jajka"))
        assertNull(IngredientNameRules.listParts("masło lub margaryna"))
        assertNull(IngredientNameRules.listParts("mąka"))
        assertNull(IngredientNameRules.listParts("mąka, przesiana"))
    }

    @Test fun `ingredientsOf rozdziela liste na dwie pozycje`() {
        val r = RecipeParser.ingredientsOf("lukier: cukier puder, sok z cytryny")
        assertEquals(listOf("cukier puder", "sok z cytryny"), r.map { it.name })
        val e = RecipeParser.ingredientsOf("each salt and pepper")
        assertEquals(listOf("salt", "pepper"), e.map { it.name })
    }

    @Test fun `pusta lub liczbowa linia nie daje pustej nazwy`() {
        assertEquals("200", n("200"))
        assertEquals("sól", n("sól"))
    }

    // ===== E3 (2026-11-24): separator myślnik/półpauza, ilość PO nazwie, cel w nazwie, twarde spacje, liczebniki słowne =====

    @Test fun `spacjowany myslnik - opis po myslniku jest odcinany`() {
        assertEquals("mąki pszennej tortowej", n("250 g mąki pszennej tortowej - około 1,5 szklanki"))
        assertEquals("sernik", n("sernik – klasyczny"))
        assertEquals("tort", n("tort — czekoladowy"))
        assertEquals("flour", n("2 cups flour - sifted"))
    }

    @Test fun `myslnik - ilosc po nazwie albo przed nazwa`() {
        assertEquals("mąka", n("mąka - 200 g"))
        assertEquals("mąka", n("200 g - mąka"))
        assertEquals("cukru", n("1 - 3 łyżki cukru"))
    }

    @Test fun `myslnik bez spacji jest czescia nazwy`() {
        assertEquals("all-purpose flour", n("2 cups all-purpose flour"))
        assertEquals("coca-cola", n("1 szklanka coca-cola"))
    }

    @Test fun `ilosc po nazwie - liczba z jednostka na koncu`() {
        assertEquals("oliwa", n("oliwa 4 łyżki"))
        assertEquals("sól", n("sól 1/2 łyżeczki"))
        assertEquals("zimne masło", n("zimne masło 30 g"))
        assertEquals("białe wino wytrawne", n("białe wino wytrawne 100 ml"))
        assertEquals("gałka muszkatołowa", n("gałka muszkatołowa spora szczypta"))
    }

    @Test fun `liczba bez jednostki na koncu zostaje - typ mak i procenty`() {
        assertEquals("mąka pszenna typ 500", n("mąka pszenna typ 500"))
        assertEquals("śmietana 30%", n("śmietana 30%"))
        assertEquals("mleko 3,2%", n("mleko 3,2%"))
    }

    @Test fun `cel i przeznaczenie w nazwie`() {
        assertEquals("ryż Arborio", n("ryż Arborio do risotto 250 g - waga suchego"))
        assertEquals("woda", n("woda do moczenia suchej fasoli"))
        assertEquals("fresh parsley", n("fresh parsley for serving"))
        assertEquals("Whipped cream", n("Whipped cream for topping"))
        assertEquals("starta skórka z cytryny", n("starta skórka z cytryny z 1 sztuki"))
        assertEquals("dynia", n("dynia 700 g po obraniu"))
        assertEquals("cebula", n("cebula około 160 g"))
    }

    @Test fun `twarde spacje i liczebniki slowne z jednostka laczona myslnikiem`() {
        assertEquals("all-purpose flour", n("½\u00a0cup all-purpose flour"))
        assertEquals("all-purpose flour", n("½  cup all-purpose flour"))
        assertEquals("canned tomato paste", n("one 6-oz. can tomato paste"))
        assertEquals("canned tomatoes", n("two 14-oz. cans tomatoes"))
    }

    @Test fun `liczebnik slowny bez ilosci obok nie jest wycinany`() {
        assertEquals("one pot pasta", n("one pot pasta"))
    }

    @Test fun `czesci listy przechodza przez reguly nazwy i same modyfikatory odpadaja`() {
        assertEquals(listOf("Red onions"), RecipeParser.ingredientsOf("Red onions, sliced").map { it.name })
        assertEquals(listOf("Cilantro"), RecipeParser.ingredientsOf("Cilantro, chopped").map { it.name })
        assertEquals(listOf("Whipped cream"), RecipeParser.ingredientsOf("Whipped cream for topping, optional").map { it.name })
        assertEquals(listOf("Parmesan", "fresh parsley"), RecipeParser.ingredientsOf("Parmesan and fresh parsley for serving").map { it.name })
        assertEquals(listOf("sól", "pieprz"), RecipeParser.ingredientsOf("sól, pieprz").map { it.name })
    }

    @Test fun `kwalifikatory miary packed i heaping na poczatku`() {
        assertEquals("light brown sugar", n("1/2 cup packed light brown sugar"))
        assertEquals("flour", n("2 heaping cups flour"))
    }
}
