package com.bioos.domain.dishes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Kroki z przepisów angielskich: zakresy temperatury °F → °C (oba końce) i jednostki czasu EN → PL; polskie teksty zostają bez zmian. */
class StepUnitsEnglishTest {
    @Test fun `zakres temperatury w F przeliczony na oba konce`() {
        val out = StepUnits.convert("Bake at 350-375°F until golden.")
        assertTrue(out, out.contains("°C") && !out.contains("F ")); assertTrue(out, Regex("""\d+–\d+°C""").containsMatchIn(out))
    }

    @Test fun `pojedyncza temperatura F zostaje przeliczona`() = assertTrue(StepUnits.convert("Preheat the oven to 350°F.").contains("175°C"))

    @Test fun `czas EN to PL z zakresem`() {
        assertEquals("Piecz 20–25 min.", StepUnits.convert("Piecz 20-25 minutes."))
        assertEquals("Gotuj 5 min.", StepUnits.convert("Gotuj 5 mins."))
        assertEquals("Odstaw na 1 godz. 30 min.", StepUnits.convert("Odstaw na 1 hour 30 minutes."))
        assertEquals("Mieszaj 30 s.", StepUnits.convert("Mieszaj 30 seconds."))
    }

    @Test fun `polski czas i ilosci bez zmian`() {
        val s = "Piecz 20 minut w 180°C, potem 2 godziny studź."
        assertEquals(s, StepUnits.convert(s)); assertFalse(StepUnits.convert("Smaż 10 min.").contains("godz"))
    }
}
