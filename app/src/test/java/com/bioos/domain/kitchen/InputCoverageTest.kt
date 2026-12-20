package com.bioos.domain.kitchen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InputCoverageTest {
    private val recipe = """
        - 1 szklanka mąki pszennej
        - 1 szklanka mleka
        - ¾ szklanki wody (np. gazowanej)
        - 2 jajka
        - 3 łyżki oleju roślinnego lub roztopionego masła
        - Szczypta soli
    """.trimIndent()

    @Test fun `przepis to szesc pozycji bez punktorow`() {
        val items = InputCoverage.items(recipe)
        assertEquals(6, items.size)
        assertEquals("1 szklanka mąki pszennej", items[0])
    }

    @Test fun `lista po przecinkach z iloscia przy kazdej pozycji jest rozdzielana, zwykle zdanie nie`() {
        assertEquals(3, InputCoverage.items("2 jajka, 100 g mąki, szczypta soli").size)
        assertEquals(1, InputCoverage.items("dodaj mąkę, mleko i jajka").size)
        assertEquals(2, InputCoverage.items("1,5 kg mąki, 2 łyżki oleju").size)           // przecinek dziesiętny nie dzieli
    }

    @Test fun `nic nie znika - pozycje bez pokrycia w poleceniach modelu dodaje kod`() {
        val modelCalls = listOf<ParsedCall>(ParsedCall.Ok(ToolCall.AddIngredient("mąka pszenna", Quantity(measure = "1 szklanka"))), ParsedCall.Ok(ToolCall.AddIngredient("mleko", Quantity(measure = "1 szklanka"))))
        val r = InputCoverage.check(recipe, modelCalls, emptyList())
        assertEquals(6, r.total)
        assertEquals(4, r.missing.size)
        assertEquals(listOf("wody", "jajka"), r.missing.take(2).map { it.product })
        assertTrue(r.missing[2].product, r.missing[2].product.contains("lub"))              // „lub” zostaje w nazwie: wykonawca zamienia je na wybór
        assertTrue(r.missing[3].product, r.missing[3].product.contains("soli") || r.missing[3].product.contains("sól"))
    }

    @Test fun `ilosc odczytana kodem - ulamek, miara, sztuki, szczypta, nawias nie zmienia produktu`() {
        assertEquals(0.75, com.bioos.domain.dishes.QuantityParser.parse("¾ szklanki wody").houseCount!!, 1e-9)
        assertEquals("¾ szklanki wody", InputCoverage.quantityOf("¾ szklanki wody (np. gazowanej)").measure)
        assertEquals(2.0, InputCoverage.quantityOf("2 jajka").pieces!!, 1e-9)
        assertEquals(200.0, InputCoverage.quantityOf("200 g masła").grams!!, 1e-9)
        assertEquals("Szczypta soli", InputCoverage.quantityOf("Szczypta soli").measure)
        assertEquals("wody", InputCoverage.nameOf("¾ szklanki wody (np. gazowanej)"))
    }

    @Test fun `pozycje pokryte przez zignorowane z powodem nie sa dublowane`() {
        val r = InputCoverage.check(recipe, emptyList(), listOf("mąki", "mleka", "wody", "jajka", "oleju", "soli"))
        assertTrue(r.missing.toString(), r.missing.isEmpty())
    }

    @Test fun `pojedyncze zdanie to nie lista - brak kontroli pokrycia`() {
        val r = InputCoverage.check("dodaj 2 jajka", emptyList(), emptyList())
        assertTrue(r.missing.isEmpty()); assertEquals(1, r.total)
    }

    @Test fun `dyktowanie bez przecinkow - podzial przy poczatkach ilosci`() {
        assertEquals(listOf("1 szklanka mąki", "1 szklanka mleka", "2 jajka"), InputCoverage.items("1 szklanka mąki 1 szklanka mleka 2 jajka"))
        assertEquals(listOf("2 jajka", "100 g twarogu"), InputCoverage.items("2 jajka i 100 g twarogu"))
        assertEquals(listOf("pół szklanki wody", "szczypta soli"), InputCoverage.items("pół szklanki wody szczypta soli"))
        assertEquals(listOf("cola 0,5 l", "2 jajka"), InputCoverage.items("cola 0,5 l i 2 jajka"))
    }

    @Test fun `liczebniki zlozone to jedna ilosc, a dkg, deko i sloik to jednostki`() {
        assertEquals(1, InputCoverage.items("dwieście pięćdziesiąt gramów mąki").size)
        assertEquals(listOf("dwieście pięćdziesiąt gramów mąki", "2 jajka"), InputCoverage.items("dwieście pięćdziesiąt gramów mąki 2 jajka"))
        assertEquals(listOf("dwa i pół jajka", "100 g mąki"), InputCoverage.items("dwa i pół jajka 100 g mąki"))
        assertEquals(listOf("sto pięćdziesiąt ml mleka", "dwadzieścia pięć gram masła"), InputCoverage.items("sto pięćdziesiąt ml mleka dwadzieścia pięć gram masła"))
        assertEquals(listOf("10 dkg sera", "1 słoik ogórków"), InputCoverage.items("10 dkg sera 1 słoik ogórków"))
        assertEquals(listOf("15 deko szynki", "2 plasterki pomidora"), InputCoverage.items("15 deko szynki 2 plasterki pomidora"))
    }

    @Test fun `liczby w nazwie, czas i temperatura nie dziela`() {
        assertEquals(1, InputCoverage.items("cola 0,5 l").size)
        assertEquals(1, InputCoverage.items("piec 3 minuty w 180 stopniach").size)
        assertEquals(1, InputCoverage.items("2 łyżki mąki typ 500").size)
        assertEquals(1, InputCoverage.items("2 jajka na 3 minuty").size)
        assertEquals(1, InputCoverage.items("mleko 3,2% 1 szklanka").size)
    }

    @Test fun `czasownik na poczatku pozycji jest ucinany, pojedyncza ilosc to nie lista`() {
        assertEquals(listOf("2 jajka", "100 g twarogu"), InputCoverage.items("dodaj 2 jajka i 100 g twarogu"))
        assertEquals(1, InputCoverage.items("dodaj 2 jajka").size)
    }

    @Test fun `licznik`() {
        assertEquals("Usłyszano 6, w szkicu 4, do potwierdzenia 2.", InputCoverage.counter(6, 4, 2, 0))
        assertTrue(InputCoverage.counter(6, 4, 1, 1).contains("pominięto 1"))
    }
}
