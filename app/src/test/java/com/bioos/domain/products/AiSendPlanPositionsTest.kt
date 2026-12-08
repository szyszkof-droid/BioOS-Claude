package com.bioos.domain.products

import com.bioos.data.products.AiSendPlan
import org.junit.Assert.assertEquals
import org.junit.Test

/** Numeracja zdjęć w „Do AI trafią” wg pozycji na ekranie, nie wg stałych id (po usunięciu środkowego zdjęcia). */
class AiSendPlanPositionsTest {
    @Test fun `po usunieciu srodkowego zdjecia numery to pozycje na ekranie`() {
        val order = listOf(1, 3)                                         // zdjęcie o id 2 usunięte
        assertEquals("Do AI trafią: zdjęcie 1 i 2 (jedno zapytanie)", AiSendPlan.All(listOf(1, 3)).describe(order))
        assertEquals("Do AI trafią: zdjęcie 2 (osobne zapytanie dla każdego zdjęcia)", AiSendPlan.Incomplete(listOf(3)).describe(order))
        assertEquals("zdjęcie 1, 2 i 3", AiSendPlan.photos(AiSendPlan.positions(listOf(10, 20, 30), listOf(10, 20, 30))))
    }

    @Test fun `bez listy kolejnosci zostaje numeracja po id, a id spoza listy bez zmian`() {
        assertEquals("Do AI trafią: zdjęcie 1 i 3 (jedno zapytanie)", AiSendPlan.All(listOf(1, 3)).describe())
        assertEquals(listOf(1, 9), AiSendPlan.positions(listOf(1, 9), listOf(1, 3)))
    }
}
