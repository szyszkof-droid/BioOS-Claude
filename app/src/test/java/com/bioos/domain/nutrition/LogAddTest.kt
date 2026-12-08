package com.bioos.domain.nutrition

import com.bioos.domain.dishes.IngredientRef
import com.bioos.domain.kitchen.AmountResult
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

/** Dodawanie składnika do wpisu (2e3): ilość z jednostkami z danymi WYBRANEGO produktu, brak danych = prośba o gramy, limit, składniki o dużym wpływie, dzisiejszy dzień. */
class LogAddTest {
    private fun product(name: String, id: Long = 5, pieceG: Double? = null, density: Double? = null, brand: String? = null) =
        ProductData(id, name, brand, null, emptyList(), Nutrients100(100.0, 5.0, 5.0, 10.0), ProductSource.OWN, true, pieceWeightG = pieceG, densityGPerMl = density)
    private val refs = listOf(IngredientRef(1, "Ryż", 100.0))

    @Test fun gramyIJednostkiZDanychWybranegoProduktu() {
        assertEquals(120.0, (LogAdd.result(NewIngredientDraft(product("Makaron"), "120")) as AmountResult.Ok).grams, 1e-9)
        assertEquals(110.0, (LogAdd.result(NewIngredientDraft(product("Jajko", pieceG = 55.0), "2 szt.")) as AmountResult.Ok).grams, 1e-9)    // waga sztuki z produktu
        val ml = LogAdd.result(NewIngredientDraft(product("Mleko", density = 1.03), "200 ml")) as AmountResult.Ok
        assertEquals(206.0, ml.grams, 1e-6)
    }

    @Test fun brakGestosciIWagiSztukiToProsbaOGramyNieDomyslne() {
        assertTrue(LogAdd.result(NewIngredientDraft(product("Mąka"), "1 szklanka")) is AmountResult.Bad)
        assertTrue(LogAdd.result(NewIngredientDraft(product("Ciastko"), "3 szt.")) is AmountResult.Bad)
        assertNull("puste pole = brak wyniku", LogAdd.result(NewIngredientDraft(product("Makaron"), "")))
    }

    @Test fun dodacMoznaTylkoZProduktemIPoprawnaIlosciaIPrzyLimicie() {
        assertFalse(LogAdd.canAdd(null, 1))
        assertFalse("pusta ilość", LogAdd.canAdd(NewIngredientDraft(product("Makaron"), ""), 1))
        assertFalse("niepoprawna ilość", LogAdd.canAdd(NewIngredientDraft(product("Makaron"), "abc"), 1))
        assertFalse("zero", LogAdd.canAdd(NewIngredientDraft(product("Makaron"), "0"), 1))
        assertTrue(LogAdd.canAdd(NewIngredientDraft(product("Makaron"), "100"), 1))
        assertFalse("limit składników", LogAdd.canAdd(NewIngredientDraft(product("Makaron"), "100"), LogAdd.MAX_INGREDIENTS))
        assertTrue(LogAdd.canAdd(NewIngredientDraft(product("Makaron"), "100"), LogAdd.MAX_INGREDIENTS - 1)); assertTrue(LogAdd.atLimit(LogAdd.MAX_INGREDIENTS)); assertFalse(LogAdd.atLimit(1))
    }

    @Test fun zastosowanieDopisujeNaKoniecIPokazujeGramyWPolu() {
        val (r, t) = LogAdd.apply(refs, listOf("100"), NewIngredientDraft(product("Mleko", id = 7, density = 1.03), "200 ml"))!!
        assertEquals(2, r.size); assertEquals(IngredientRef(7, "Mleko", 206.0), r.last()); assertEquals(listOf("100", "206"), t)
        assertEquals("pierwszy składnik bez zmian", refs[0], r[0])
        assertNull("niegotowy szkic nic nie dodaje", LogAdd.apply(refs, listOf("100"), NewIngredientDraft(product("Mąka"), "")))
        assertNull("limit", LogAdd.apply(List(LogAdd.MAX_INGREDIENTS) { IngredientRef(1, "R", 1.0) }, List(LogAdd.MAX_INGREDIENTS) { "1" }, NewIngredientDraft(product("Makaron"), "10")))
    }

    @Test fun skladnikiODuzymWplywieNaKalorieWymagajaOsobnegoPotwierdzenia() {
        for (n in listOf("Olej rzepakowy", "Oliwa z oliwek", "Masło", "Ser żółty", "Mąka pszenna", "Cukier biały", "Serek wiejski")) assertTrue(n, LogAdd.needsExtraConfirmation(product(n)))
        for (n in listOf("Makaron", "Maślanka", "Ryż", "Jajko", "Mleko")) assertFalse(n, LogAdd.needsExtraConfirmation(product(n)))
        assertTrue("także po marce", LogAdd.needsExtraConfirmation(product("Spód", brand = "Masło Extra")))
    }

    @Test fun dzisiejszyWpisToTylkoDzienZBiezacegoZegara() {
        val utc = ZoneId.of("UTC")
        val now = java.time.LocalDateTime.of(2026, 11, 27, 0, 5).atZone(utc).toInstant().toEpochMilli()
        assertTrue(LogMeta.isToday("2026-11-27", now, utc)); assertFalse(LogMeta.isToday("2026-11-26", now, utc)); assertFalse("przyszły dzień", LogMeta.isToday("2026-11-28", now, utc))
    }
}
