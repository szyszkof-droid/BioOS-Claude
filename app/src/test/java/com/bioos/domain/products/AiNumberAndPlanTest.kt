package com.bioos.domain.products

import com.bioos.core.ai.AiPrompts
import com.bioos.data.products.AiSendPlan
import com.bioos.data.products.PhotoState
import com.bioos.data.products.PhotoStatus
import com.bioos.data.products.SessionState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Liczby z AI jako tekst z separatorem (76,3 nie ginie), prompty o separatorach dziesiętnych i plan „Wyślij do AI” (jedno zapytanie ze wszystkimi albo tylko niekompletne). */
class AiNumberAndPlanTest {
    @Test fun `parseText - przecinek, kropka, tysiace, jednostka, smieci`() {
        assertEquals(76.3, AiNumber.parseText("76,3")!!, 1e-9); assertEquals(76.3, AiNumber.parseText("76.3")!!, 1e-9)
        assertEquals(1234.5, AiNumber.parseText("1 234,5")!!, 1e-9); assertEquals(1234.5, AiNumber.parseText("1,234.5")!!, 1e-9); assertEquals(1234.5, AiNumber.parseText("1.234,5")!!, 1e-9)
        assertEquals(76.3, AiNumber.parseText("76,3 g")!!, 1e-9); assertEquals(250.0, AiNumber.parseText("250")!!, 1e-9)
        assertNull(AiNumber.parseText("abc")); assertNull(AiNumber.parseText("")); assertNull(AiNumber.parseText("7,6,3"))
    }

    @Test fun `odczyt etykiety akceptuje liczby jako tekst z przecinkiem i jako liczby JSON`() {
        val raw = """{"name":"Masło","kcal":"717","proteinG":"0,5","fatG":"76,3","saturatedFatG":"53,0","carbsG":0.6,"sugarsG":null}"""
        val r = LabelJson.parse(raw)!!.parse
        assertEquals(76.3, r.fatG!!, 1e-9); assertEquals(53.0, r.saturatedFatG!!, 1e-9); assertEquals(0.5, r.proteinG!!, 1e-9); assertEquals(0.6, r.carbsG!!, 1e-9); assertNull(r.sugarsG)
    }

    @Test fun `prompty etykiety - zachowaj separatory i zwracaj liczby jako tekst`() {
        listOf(AiPrompts.labelPhotoPrompt, AiPrompts.labelMultiPhotoPrompt).forEach { p ->
            assertTrue(p, p.contains("Separatory dziesietne zachowaj DOKLADNIE") && p.contains("nie pomijaj przecinkow ani kropek") && p.contains("jako TEKST z separatorem") && p.contains("76,3 to NIE 763"))
        }
    }

    private fun photo(id: Int, status: PhotoStatus = PhotoStatus.DONE) = PhotoState(id, status)

    @Test fun `plan - gdy lokalnie nie zlozono wierszy tabeli idzie jedno zapytanie ze wszystkimi zdjeciami`() {
        val s = SessionState(photos = listOf(photo(1), photo(2), photo(3)), aiAllSuggested = true, aiCandidates = listOf(2))
        val p = AiSendPlan.of(s) as AiSendPlan.AllInOne
        assertEquals(listOf(1, 2, 3), p.ids); assertEquals("Do AI trafią: zdjęcie 1, 2 i 3 (jedno zapytanie)", p.describe())
    }

    @Test fun `plan - w przeciwnym razie tylko niekompletne, osobne zapytanie na zdjecie`() {
        val p = AiSendPlan.of(SessionState(photos = listOf(photo(1), photo(2), photo(3)), aiCandidates = listOf(3, 2))) as AiSendPlan.Incomplete
        assertEquals(listOf(2, 3), p.ids); assertEquals("Do AI trafią: zdjęcie 2 i 3 (osobne zapytanie dla każdego zdjęcia)", p.describe())
        assertEquals("Do AI trafią: zdjęcie 2 (osobne zapytanie dla każdego zdjęcia)", AiSendPlan.of(SessionState(photos = listOf(photo(1), photo(2)), aiCandidates = listOf(2))).describe())
    }

    @Test fun `plan - przycisk jest zawsze gdy jest zdjecie - 1, 3 i 6 zdjec, odczyt kompletny albo tylko kolumna porcji`() {
        assertEquals(AiSendPlan.All(listOf(1)), AiSendPlan.of(SessionState(photos = listOf(photo(1)))))
        assertEquals("Do AI trafią: zdjęcie 1, 2 i 3 (jedno zapytanie)", AiSendPlan.of(SessionState(photos = (1..3).map { photo(it) })).describe())
        assertEquals("Do AI trafią: zdjęcie 1, 2, 3, 4, 5 i 6 (jedno zapytanie)", AiSendPlan.of(SessionState(photos = (1..6).map { photo(it) })).describe())
        assertEquals("Do AI trafią: zdjęcie 1 (jedno zapytanie)", AiSendPlan.of(SessionState(photos = listOf(photo(1)))).describe())
    }

    @Test fun `plan - 0 zdjec albo trwa odczyt to brak przycisku, zdjecia w trakcie czytania nie ida`() {
        assertEquals(AiSendPlan.None, AiSendPlan.of(SessionState()))
        assertEquals(AiSendPlan.None, AiSendPlan.of(SessionState(photos = listOf(photo(1, PhotoStatus.READING)))))
        assertEquals(AiSendPlan.None, AiSendPlan.of(SessionState(photos = listOf(photo(1), photo(2)), aiAllSuggested = true, busy = true)))
        assertEquals(listOf(1, 3), (AiSendPlan.of(SessionState(photos = listOf(photo(1), photo(2, PhotoStatus.READING), photo(3)), aiAllSuggested = true)) as AiSendPlan.AllInOne).ids)
    }
}
