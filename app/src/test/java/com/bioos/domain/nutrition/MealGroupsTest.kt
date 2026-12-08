package com.bioos.domain.nutrition

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MealGroupsTest {
    private data class E(val type: String?, val kcal: Int, val ts: Long)
    private fun group(vararg e: E) = MealGroups.group(e.toList(), { it.type }, { it.kcal }, { it.ts })

    @Test fun `cztery glowne posilki zawsze, puste z zerem kcal`() {
        val g = group()
        assertEquals(listOf("Śniadanie", "Drugie śniadanie", "Obiad", "Kolacja"), g.map { it.label }); assertTrue(g.all { it.isEmpty && it.kcal == 0 })
    }

    @Test fun `sumy kcal po typach i kolejnosc po czasie`() {
        val g = group(E("LUNCH", 400, 20), E("BREAKFAST", 300, 5), E("SECOND_BREAKFAST", 90, 7), E("LUNCH", 100, 10), E("DINNER", 250, 30))
        assertEquals(listOf(300, 90, 500, 250), g.map { it.kcal })
        assertEquals(listOf(10L, 20L), g[2].items.map { it.ts })
    }

    @Test fun `przekaska i bez typu tylko gdy sa wpisy, na koncu`() {
        val g = group(E("SNACK", 120, 1), E(null, 80, 2), E("nieznany", 60, 3))
        assertEquals(listOf("Śniadanie", "Drugie śniadanie", "Obiad", "Kolacja", "Przekąska", "Bez typu posiłku"), g.map { it.label })
        assertEquals(140, g.last().kcal); assertEquals(120, g[4].kcal)
    }

    @Test fun `suma wszystkich grup rowna sumie wpisow`() {
        val es = listOf(E("BREAKFAST", 10, 1), E("SNACK", 20, 2), E(null, 30, 3), E("DINNER", 40, 4))
        assertEquals(es.sumOf { it.kcal }, group(*es.toTypedArray()).sumOf { it.kcal })
    }
}
