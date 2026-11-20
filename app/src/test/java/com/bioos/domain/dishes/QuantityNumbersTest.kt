package com.bioos.domain.dishes

import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Liczby mieszane i zapisy ilości (błąd z telefonu: „2 i 1/2 szklanki mąki” → 66 g), °F bez znaku stopnia, kontrola liczb w krokach, porcje z tekstu. */
class QuantityNumbersTest {
    private fun cups(line: String) = QuantityParser.parse(line).let { assertEquals(line, HouseUnit.GLASS, it.house); it.houseCount!! }

    @Test fun `liczby mieszane i zapisy slowne daja te sama ilosc`() {
        assertEquals(2.5, cups("2 i 1/2 szklanki mąki pszennej (np. tortowej)"), 1e-9)
        assertEquals(2.5, cups("2 1/2 szklanki mąki"), 1e-9)
        assertEquals(2.5, cups("2½ szklanki mąki"), 1e-9)
        assertEquals(2.5, cups("dwie i pół szklanki mąki"), 1e-9)
        assertEquals(1.5, cups("półtorej szklanki mleka"), 1e-9)
        assertEquals(1.5, cups("jedna i pół szklanki mleka"), 1e-9)
        assertEquals(1.5, cups("1 ½ szklanki mleka"), 1e-9)
        assertEquals(0.5, cups("pół szklanki mleka"), 1e-9)
        assertEquals(0.5, cups("½ szklanki mleka"), 1e-9)
        assertEquals(2.0, cups("dwie szklanki mleka"), 1e-9)
        assertEquals(1.0, cups("1 szklanka wody"), 1e-9)
    }

    @Test fun `gramy z liczb mieszanych`() {
        assertEquals(2500.0, QuantityParser.parse("2 i 1/2 kg ziemniaków").grams!!, 1e-9)
        assertEquals(750.0, QuantityParser.parse("750 g mąki").grams!!, 1e-9)
    }

    @Test fun `2 i 1 przez 2 szklanki maki to ok 320 g wedlug wagi USDA, nie 66 g`() {
        val flour = ProductData(1, "Mąka pszenna", null, null, emptyList(), Nutrients100(364.0, 10.0, 1.0, 76.0), ProductSource.USDA, cupG = 125.0)
        val g = QuantityResolver.grams(QuantityParser.parse("2 i 1/2 szklanki mąki pszennej (np. tortowej)"), flour)!!.grams
        assertTrue("$g g", g in 300.0..340.0)
    }

    @Test fun `ilosc w gramach i sztuki nie psuja sie przy normalizacji`() {
        assertEquals(250.0, QuantityParser.parse("250 g twarogu").grams!!, 1e-9)
        assertEquals(2.0, QuantityParser.parse("2 jajka").pieces!!, 1e-9)
        assertEquals(2.5, QuantityParser.parse("2,5 łyżki oleju").houseCount!!, 1e-9)
        assertEquals(0.5, QuantityParser.parse("pół łyżeczki soli").houseCount!!, 1e-9)
    }

    @Test fun `stopnie F bez znaku stopnia i cale w krokach`() {
        assertEquals("Rozgrzej piekarnik do 175°C.", StepUnits.convert("Rozgrzej piekarnik do 350 F."))
        assertEquals("Preheat to 175°C.", StepUnits.convert("Preheat to 350°F."))
        assertTrue(StepUnits.convert("Smaż na około 1 inch grubości").contains("2,5 cm") || StepUnits.convert("Smaż na około 1 inch grubości").contains("2.5 cm") || StepUnits.convert("Smaż na około 1 inch grubości").contains("2,5"))
        // „F” przy małej liczbie to nie temperatura
        assertEquals("Witamina 20 F do sprawdzenia", StepUnits.convert("Witamina 20 F do sprawdzenia"))
    }

    @Test fun `kroki bez oryginalu sa sprawdzane wzgledem tekstu zrodlowego`() {
        val source = "Preheat the pan to 350 F. Mix everything. Cook 2 minutes per side, about 1 inch thick."
        assertTrue(TranslationGuard.checkAgainstSource(listOf("Rozgrzej patelnię do 350 F.", "Smaż po 2 minuty z każdej strony, na około 1 inch grubości."), source).isEmpty())
        val warn = TranslationGuard.checkAgainstSource(listOf("Smaż po 20 minut."), source)
        assertEquals(1, warn.size)
        assertTrue(warn.single().contains("20"))
    }

    @Test fun `porcje z tekstu - serves, liczba porcji, dla osob, brak daje null`() {
        assertEquals(4, RecipeText.portionsFrom("Simple Pancakes. Serves 4. Ingredients"))
        assertEquals(6, RecipeText.portionsFrom("Liczba porcji: 6"))
        assertEquals(8, RecipeText.portionsFrom("Przepis na 8 porcji"))
        assertEquals(4, RecipeText.portionsFrom("Dla 4-6 osób"))
        assertEquals(8, RecipeText.portionsFrom("Wyjdzie na ok. 8-10 sztuk"))   // dotychczasowe zachowanie
        assertNull(RecipeText.portionsFrom("Smaż po 2 minuty z każdej strony."))
        assertNotNull(RecipeText.portionsFrom("Makes 12 muffins"))
    }
}
