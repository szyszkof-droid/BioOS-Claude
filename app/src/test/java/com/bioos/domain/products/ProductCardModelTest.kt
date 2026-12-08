package com.bioos.domain.products

import com.bioos.domain.dishes.DishOrigin
import com.bioos.domain.dishes.RecipeCard
import com.bioos.domain.dishes.RecipeIngredient
import com.bioos.domain.dishes.RecipeReview
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Model kart w nowym interfejsie (2d): znaczniki źródła i jakości, „na 100 g” / „na porcję”, stan „składniki do sprawdzenia” przepisów. */
class ProductCardModelTest {
    private fun product(source: String = ProductSource.OWN, confirmed: Boolean = true, note: String? = null, portion: String? = null, kcal: Double = 120.0) =
        ProductData(1L, "Twaróg", null, null, emptyList(), Nutrients100(kcal, 18.0, 4.0, 3.0), source, confirmed = confirmed, portionBased = portion != null, portionLabel = portion, qualityNote = note)

    @Test fun wartoscIPodtytulMajaLiczbyNa100g() {
        val p = product()
        assertEquals("120 kcal", ProductCardModel.value(p))
        assertEquals("B 18 g • T 4 g • W 3 g • na 100 g", ProductCardModel.subtitle(p))
        assertEquals("120,5 kcal", ProductCardModel.value(product(kcal = 120.5)))
    }

    @Test fun produktPorcjowyMaEtykietePorcjiNaPorcje() {
        assertEquals("B 18 g • T 4 g • W 3 g • na porcję: 1 saszetka", ProductCardModel.subtitle(product(portion = "1 saszetka")))
    }

    @Test fun zawszeJestZnacznikZrodlaZZrodlaDanych() {
        assertEquals(listOf(CardTag("własny", TagTone.OK)), ProductCardModel.tags(product()))
        assertEquals("Open Food Facts", ProductCardModel.tags(product(source = ProductSource.OFF)).first().text)
        assertEquals(TagTone.OK, ProductCardModel.tags(product(source = ProductSource.USDA)).first().tone)
    }

    @Test fun niepotwierdzonyProduktMaZnacznikDoPotwierdzeniaAleSzacunekAiNieDubluje() {
        val off = ProductCardModel.tags(product(source = ProductSource.OFF, confirmed = false))
        assertTrue(off.contains(CardTag("do potwierdzenia !", TagTone.WARN)))
        val ai = ProductCardModel.tags(product(source = ProductSource.AI_ESTIMATE, confirmed = false))
        assertEquals(1, ai.size); assertEquals(TagTone.WARN, ai.first().tone); assertTrue(ai.first().text.contains("!"))
        assertFalse(ProductCardModel.tags(product(source = ProductSource.OFF_TYPICAL, confirmed = false)).any { it.text == "do potwierdzenia !" })
    }

    @Test fun ostrzezenieJakosciOffJestCzerwoneAInneZolte() {
        assertEquals(CardTag(DataQuality.NOTE_OFF_FLAGGED, TagTone.DANGER), ProductCardModel.tags(product(source = ProductSource.OFF, note = DataQuality.NOTE_OFF_FLAGGED)).last())
        assertEquals(TagTone.WARN, ProductCardModel.tags(product(source = ProductSource.OFF, note = DataQuality.NOTE_ATYPICAL)).last().tone)
    }

    @Test fun uwagaDotyczyNiepotwierdzonychIOstrzezen() {
        assertFalse(ProductCardModel.needsAttention(product()))
        assertTrue(ProductCardModel.needsAttention(product(confirmed = false)))
        assertTrue(ProductCardModel.needsAttention(product(note = DataQuality.NOTE_ATYPICAL)))
    }

    private fun recipe(vararg ings: RecipeIngredient) =
        RecipeCard(1L, "Bułki", ings.toList(), listOf("Piecz."), 30, null, 4, null, null, "", emptyList(), DishOrigin.MANUAL, false, null, null, false, 0L)
    private fun ing(productId: Long?, estimated: Boolean = false, optional: Boolean = false, included: Boolean = true) =
        RecipeIngredient(productId, "x", 100.0, null, estimated, optional, included)

    @Test fun skladnikiDoSprawdzeniaToBrakProduktuAlboSzacunekGramatury() {
        assertEquals(0, RecipeReview.pending(recipe(ing(1), ing(2))))
        assertNull(RecipeReview.stateText(recipe(ing(1))))
        assertEquals(2, RecipeReview.pending(recipe(ing(null), ing(2, estimated = true), ing(3))))
    }

    @Test fun nieaktywnyOpcjonalnySkladnikNieLiczySie() {
        assertEquals(0, RecipeReview.pending(recipe(ing(null, optional = true, included = false))))
        assertEquals(1, RecipeReview.pending(recipe(ing(null, optional = true, included = true))))
    }

    @Test fun odmianaSkladnikow() {
        assertEquals("1 składnik do sprawdzenia", RecipeReview.stateText(recipe(ing(null))))
        assertEquals("2 składniki do sprawdzenia", RecipeReview.stateText(recipe(ing(null), ing(null))))
        assertEquals("5 składników do sprawdzenia", RecipeReview.stateText(recipe(*Array(5) { ing(null) })))
        assertEquals("12 składników do sprawdzenia", RecipeReview.stateText(recipe(*Array(12) { ing(null) })))
        assertEquals("22 składniki do sprawdzenia", RecipeReview.stateText(recipe(*Array(22) { ing(null) })))
    }

    @Test fun szacunekAiMikroJestTylkoWZnacznikuNieWNotce() {
        val p = product().copy(micro = mapOf(com.bioos.domain.micro.Micro.IRON to com.bioos.domain.micro.MicroEntry(1.5, com.bioos.domain.micro.MicroSource.AI_ESTIMATE, com.bioos.domain.micro.MicroConfidence.MEDIUM)))
        assertEquals(1, com.bioos.domain.micro.MicroProfile.aiCount(p))
        assertEquals("tagi niosą szacunek AI raz", 1, ProductCardModel.tags(p).count { it.text.contains("szacunku AI") })
        assertFalse("notka nie powtarza szacunku AI", ProductCardModel.microNote(p).contains("AI"))
        assertTrue(ProductCardModel.microNote(p).startsWith("mikro: "))
    }
}
