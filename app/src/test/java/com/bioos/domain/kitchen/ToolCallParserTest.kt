package com.bioos.domain.kitchen

import com.bioos.domain.dishes.MealType
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolCallParserTest {
    private fun p(name: String, json: String = "{}") = ToolCallParser.parse(name, JSONObject(json))
    private fun ok(name: String, json: String = "{}") = (p(name, json) as ParsedCall.Ok).call

    @Test fun `dodaj skladnik - gramy i sztuki, nazwy z polskimi znakami i bez`() {
        assertEquals(ToolCall.AddIngredient("serek wiejski piątnica", Quantity(grams = 200.0)), ok("dodaj_skladnik", """{"produkt":"serek wiejski piątnica","gramy":200}"""))
        assertEquals(ToolCall.AddIngredient("jajka", Quantity(pieces = 2.0)), ok("dodaj_składnik", """{"produkt":"jajka","sztuki":2}"""))
        assertEquals(ToolCall.AddIngredient("masło", Quantity(grams = 12.5)), ok("Dodaj składnik", """{"produkt":"masło","gramy":"12,5"}"""))
    }

    @Test fun `podmien skladnik z flaga zastosuj`() {
        assertEquals(ToolCall.ReplaceIngredient("jajka", "majonez", Quantity(), false), ok("podmien_skladnik", """{"skladnik":"jajka","nowy_produkt":"majonez"}"""))
        assertEquals(ToolCall.ReplaceIngredient("jajka", "majonez", Quantity(grams = 30.0), true), ok("podmień_składnik", """{"skladnik":"jajka","nowy_produkt":"majonez","gramy":30,"zastosuj":true}"""))
    }

    @Test fun `zapisz posilek - typy z polskimi znakami, bledny typ i brak typu`() {
        assertEquals(ToolCall.SaveMeal(MealType.BREAKFAST, null, null), ok("zapisz_posilek", """{"typ":"śniadanie"}"""))
        assertEquals(ToolCall.SaveMeal(MealType.SNACK, 150.0, null), ok("zapisz_posiłek", """{"typ":"przekąska","zjedzone_gramy":150}"""))
        assertEquals(ToolCall.SaveMeal(MealType.DINNER, null, 2.0), ok("zapisz_posilek", """{"typ":"kolacja","zjedzone_porcje":2}"""))
        assertTrue(p("zapisz_posilek", """{"typ":"brunch"}""") is ParsedCall.Invalid)
        assertTrue(p("zapisz_posilek") is ParsedCall.Invalid)
    }

    @Test fun `pozostale narzedzia i braki wymaganych pol`() {
        assertEquals(ToolCall.SearchProduct("mleko"), ok("szukaj_produktu", """{"zapytanie":"mleko"}"""))
        assertEquals(ToolCall.RemoveIngredient("2"), ok("usun_skladnik", """{"skladnik":2}"""))
        assertEquals(ToolCall.SetPieceWeight("jajka", 55.0), ok("ustaw_wage_sztuki", """{"produkt":"jajka","gramy":55}"""))
        assertEquals(ToolCall.SetDraft("Omlet", 300.0, 2), ok("ustaw_szkic", """{"nazwa":"Omlet","waga_gotowego_dania_g":300,"porcje":2}"""))
        assertEquals(ToolCall.SaveDish("Omlet"), ok("zapisz_danie", """{"nazwa":"Omlet"}"""))
        assertEquals(ToolCall.ShowDaySums, ok("pokaz_sumy_dnia"))
        assertTrue(p("dodaj_skladnik") is ParsedCall.Invalid)
        assertTrue(p("szukaj_produktu", """{"zapytanie":" "}""") is ParsedCall.Invalid)
        assertTrue(p("ustaw_wage_sztuki", """{"produkt":"jajka"}""") is ParsedCall.Invalid)
    }

    @Test fun `nieznane narzedzie i nienumeryczne wartosci`() {
        assertTrue(p("usun_wszystko") is ParsedCall.Invalid)
        assertEquals(ToolCall.AddIngredient("jajka", Quantity()), ok("dodaj_skladnik", """{"produkt":"jajka","gramy":"dużo"}"""))
    }
}
