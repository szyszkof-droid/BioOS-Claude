package com.bioos.core.ai

import com.bioos.domain.kitchen.FoodExclusion
import com.bioos.domain.kitchen.KitchenPrompts
import com.bioos.domain.micro.LowFlag
import com.bioos.domain.micro.Micro
import com.bioos.domain.micro.MicroHints
import com.bioos.domain.micro.PlanningPriorities
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Mikroelementy to dodatek, nigdy ograniczenie: hierarchia i zakaz „optymalizacji mikro” muszą być w każdym prompcie planującym posiłki. */
class PromptPrioritiesTest {
    /** Migawka tekstu hierarchii: zmiana wymaga świadomej decyzji (i aktualizacji CLAUDE.md, decyzja 36). */
    private val snapshot = "HIERARCHIA PRIORYTETÓW (od najważniejszego): 1) cel kalorii, 2) białko, potem tłuszcz i węglowodany w zakresach, " +
        "3) wykluczenia, preferencje i prostota (3–6 składników, do 30 minut, polskie sklepy), 4) błonnik i woda, 5) mikroelementy WYŁĄCZNIE jako miękka podpowiedź — nigdy cel ani warunek. " +
        "ZAKAZ optymalizacji mikroelementów: nie pokrywaj norm mikro, nie uzupełniaj niedoborów, nie dobieraj składników ze względu na mikroelementy i nie zmieniaj przez nie kalorii, makro ani reszty posiłku. " +
        "Żadnych suplementów (wyjątek: opcjonalna kreatyna). Nie proponuj wątróbki, podrobów ani egzotycznych składników."

    private val planningPrompts: Map<String, String> = mapOf(
        "smartMeal" to AiPrompts.SMART_MEAL_SYSTEM,
        "menuMeat" to AiPrompts.fullDayMenuSystem(AiPrompts.fullDayMenuModeLabel(false)),
        "menuVege" to AiPrompts.fullDayMenuSystem(AiPrompts.fullDayMenuModeLabel(true)),
        "trainer" to AiPrompts.APPROVED_PAYLOAD_INSTRUCTIONS,
        "kitchen" to KitchenPrompts.system(emptyList()),
        "kitchenExcl" to KitchenPrompts.system(listOf(FoodExclusion("alergia", "orzechy")))
    )

    @Test fun `migawka tekstu hierarchii priorytetow`() = assertEquals(snapshot, PlanningPriorities.TEXT)

    @Test fun `kazdy prompt planujacy zawiera hierarchie i zakaz optymalizacji mikro`() {
        planningPrompts.forEach { (name, p) ->
            assertTrue("$name: brak hierarchii", p.contains(PlanningPriorities.HEADER))
            assertTrue("$name: brak zakazu optymalizacji mikro", p.contains(PlanningPriorities.NO_MICRO_OPTIMIZATION))
            assertTrue("$name: kolejność", p.indexOf("1) cel kalorii") in 0 until p.indexOf("5) mikroelementy WYŁĄCZNIE jako miękka podpowiedź"))
            assertTrue("$name: kreatyna jako jedyny wyjątek", p.contains("opcjonalna kreatyna"))
        }
    }

    @Test fun `w promptach nie ma polecen pokrywania norm i uzupelniania niedoborow mikro`() {
        val forbidden = listOf(
            Regex("(?i)bogat\\w* w (potas|magnez|cynk|selen)"), Regex("(?i)kontrol\\w* (potasu|magnezu|cynku|selenu)"),
            Regex("(?i)uzupe[lł]nia\\w* (te )?braki"), Regex("(?i)pokry(j|waj)\\w* normy"), Regex("(?i)(potas|magnez|cynk|selen)\\w*,? (i |oraz )?(potas|magnez|cynk|selen)"),
            Regex("(?i)brakuje.*(potasu|magnezu|cynku|selenu)")
        )
        val extra = mapOf(
            "smartMealPrompt" to AiPrompts.smartMealPrompt("jajka", 600, 40, 50, 20),
            "menuPrompt" to AiPrompts.fullDayMenuPrompt(AiPrompts.fullDayMenuModeLabel(false), 2600, 180, 300, 80)
        )
        (planningPrompts + extra).forEach { (name, p) ->
            // zakaz zawarty w samej hierarchii („nie pokrywaj norm mikro”) nie jest poleceniem — sprawdzamy resztę tekstu
            val rest = p.replace(PlanningPriorities.TEXT, "")
            forbidden.forEach { assertFalse("$name: zabronione sformułowanie ${it.pattern}", it.containsMatchIn(rest)) }
            assertFalse("$name: suplementy/podroby poza zakazem", Regex("(?i)suplement|wątrób|watrob|podrob").containsMatchIn(rest))
        }
    }

    @Test fun `prompt propozycji posilku nie zawiera zadnych wartosci ani celow mikro`() {
        val p = AiPrompts.smartMealPrompt("jajecznica", 700, 45, 60, 25)
        assertFalse(Regex("(?i)potas|magnez|cynk|selen|mikro").containsMatchIn(p))
        assertTrue(p.contains("700 kcal") && p.contains("45g bialka"))
    }

    // ---------- podpowiedź: tylko „nisko od 3 dni”, zwykłe produkty, wykluczenia ----------

    private fun low(vararg e: Pair<Micro, Double>, uncertain: Boolean = false) = e.associate { it.first to LowFlag(3, it.second, uncertain, false) }

    @Test fun `podpowiedz tylko dla skladnika nisko od 3 dni - najnizszy procent, 1-2 produkty, nazwa skladnika`() {
        assertNull(MicroHints.pick(emptyMap(), emptyList()))
        val h = MicroHints.pick(low(Micro.POTASSIUM to 40.0, Micro.CALCIUM to 55.0), emptyList())!!
        assertEquals(Micro.POTASSIUM, h.micro); assertEquals(listOf("ziemniaki", "banan"), h.foods)
        assertTrue(h.text.contains("Potas") && h.text.contains("ziemniaki") && h.text.contains("Nic nie zmienia w kaloriach ani makro"))
    }

    @Test fun `podpowiedz nie lamie wykluczen - wykluczony produkt odpada, a gdy wszystkie odpadna, przechodzi do nastepnego skladnika`() {
        val h = MicroHints.pick(low(Micro.POTASSIUM to 40.0), listOf(FoodExclusion("nie jem", "banan")))!!
        assertEquals(listOf("ziemniaki", "pomidory"), h.foods)
        val all = MicroHints.FOODS.getValue(Micro.POTASSIUM).map { FoodExclusion("nie jem", it) }
        assertNull(MicroHints.pick(low(Micro.POTASSIUM to 40.0), all))
        assertEquals(Micro.CALCIUM, MicroHints.pick(low(Micro.POTASSIUM to 40.0, Micro.CALCIUM to 55.0), all)!!.micro)
        assertTrue(MicroHints.pick(low(Micro.CALCIUM to 50.0), listOf(FoodExclusion("alergia", "mleko"))).let { it == null || "mleko" !in it.foods })
    }

    @Test fun `podpowiedz pomija niepewne flagi, a lista produktow nie ma suplementow podrobow ani egzotyki`() {
        assertNull(MicroHints.pick(low(Micro.POTASSIUM to 40.0, uncertain = true), emptyList()))
        MicroHints.FOODS.values.flatten().forEach { f -> assertFalse(f, Regex("(?i)wątr|podrob|suplement|tran|spirulin|alg|nasiona chia|goji|tabletk|kapsuł").containsMatchIn(f)) }
        assertTrue(MicroHints.FOODS.values.all { it.size in 1..3 })
        assertNull(MicroHints.FOODS[Micro.SODIUM]); assertNull(MicroHints.FOODS[Micro.OMEGA3]); assertNull(MicroHints.FOODS[Micro.FIBER])
        assertNotNull(MicroHints.pick(low(Micro.FOLATE to 30.0), emptyList()))
    }
}
