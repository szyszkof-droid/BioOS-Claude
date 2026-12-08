package com.bioos.domain.products

import com.bioos.data.products.AiGate
import com.bioos.data.products.AiSendPlan
import com.bioos.data.products.LabelBarcodeReader
import com.bioos.data.products.LabelOcr
import com.bioos.data.products.LabelSession
import com.bioos.data.products.OcrOutput
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regresja z testu użytkownika (majonez, nowy układ): OCR odczytał tylko „nasycone”, kolumny przypisano jako „na porcję” → `portionMode` = true, brak „kandydatów” i jedno zdjęcie
 * (`aiAllSuggested` wymaga ≥ 2 zdjęć) → dawny plan = None → przycisk „Wyślij do AI” znikał. Teraz przycisk jest zawsze, gdy jest zdjęcie; przy niekompletnym odczycie wyróżniony.
 */
class AiSendRegressionTest {
    private fun session(text: String) = LabelSession(LabelOcr { Result.success(OcrOutput(text)) }, LabelBarcodeReader { null }, ai = null)

    @Test fun `objaw - tylko nasycone w kolumnie na porcje, jedno zdjecie - stan sesji i plan`() = runBlocking {
        val s = session("Wartość odżywcza na porcję\nw tym kwasy tłuszczowe nasycone 53 g"); s.add(1)
        val st = s.state.value
        // stan, który dawniej ukrywał przycisk
        assertTrue("portionMode", st.merged.portionMode); assertTrue(st.aiCandidates.isEmpty()); assertFalse(st.aiAllSuggested)
        assertEquals(listOf(LabelField.KCAL, LabelField.PROTEIN, LabelField.FAT, LabelField.CARBS), st.merged.missingRequired)
        // po naprawie: przycisk jest (jedno zapytanie ze zdjęciem 1) i jest wyróżniony
        assertEquals(AiSendPlan.All(listOf(1)), AiSendPlan.of(st)); assertTrue(AiSendPlan.highlighted(st))
    }

    @Test fun `kompletny odczyt - przycisk jest, bez wyroznienia`() = runBlocking {
        val s = session("Wartość odżywcza na 100 g\nWartość energetyczna 400 kcal\nTłuszcz 10 g\nWęglowodany 60 g\nBiałko 8 g"); s.add(1)
        assertTrue(AiSendPlan.of(s.state.value) is AiSendPlan.All); assertFalse(AiSendPlan.highlighted(s.state.value))
    }

    @Test fun `bramka - brak klucza, brak modelu, brak internetu, gotowe (zgoda jest w oknie po kliknieciu)`() {
        assertEquals(AiGate.Blocked("Dodaj klucz w Ustawieniach"), AiGate.of(hasKey = false, hasModel = true, online = true))
        assertEquals(AiGate.Blocked("Dodaj model AI w Ustawieniach"), AiGate.of(hasKey = true, hasModel = false, online = true))
        assertEquals(AiGate.Blocked("Brak internetu"), AiGate.of(hasKey = true, hasModel = true, online = false))
        assertEquals("pierwszy powód: klucz", AiGate.Blocked("Dodaj klucz w Ustawieniach"), AiGate.of(hasKey = false, hasModel = false, online = false))
        assertEquals(AiGate.Ready, AiGate.of(hasKey = true, hasModel = true, online = true))
    }
}
