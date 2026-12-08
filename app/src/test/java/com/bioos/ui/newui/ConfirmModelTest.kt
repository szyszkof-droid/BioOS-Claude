package com.bioos.ui.newui

import com.bioos.data.kitchen.Question
import com.bioos.domain.kitchen.DraftLine
import com.bioos.domain.kitchen.PendingItem
import com.bioos.domain.kitchen.PendingStatus
import com.bioos.domain.kitchen.Quantity
import com.bioos.domain.kitchen.ToolCall
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import com.bioos.domain.voice.SessionPhase
import com.bioos.domain.voice.SessionState
import com.bioos.domain.voice.Unsure
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Czysta logika nowego ekranu Kuchni: liczniki ze stanu, karty „Do potwierdzenia” (powód, kolejność, brak duplikatów), wagi jajek, teksty stanu sesji i etykieta zapisu. */
class ConfirmModelTest {
    private fun prod(id: Long, name: String) = ProductData(id, name, null, null, emptyList(), Nutrients100(60.0, 3.0, 3.0, 5.0), ProductSource.OWN, true)
    private fun line(i: Int, name: String, g: Double, known: Boolean) = DraftLine(i, name, g, if (known) prod(i.toLong(), name) else null, null)
    private fun item(id: Int, name: String, st: PendingStatus, share: Double = 0.0, opts: List<ProductData> = emptyList()) = PendingItem(id, name, st, 100.0, null, share, opts)

    @Test fun `licznik - usluszano w szkicu do potwierdzenia liczone ze stanu`() {
        val lines = listOf(line(1, "maka", 125.0, true), line(2, "jajka", 100.0, true), line(3, "sol", 0.5, true), line(4, "mleko", 250.0, false), line(5, "kakao", 0.0, true))
        val pending = listOf(item(4, "mleko", PendingStatus.NEEDS_CHOICE), item(5, "kakao", PendingStatus.NEEDS_AMOUNT), item(1, "maka", PendingStatus.RESOLVED))
        val c = KitchenCounters.of(heard = 6, lines = lines, pending = pending, unsure = 1, pieceWeightQuestions = 1)
        assertEquals(KitchenCounters(heard = 6, inDraft = 3, toConfirm = 4), c)
        assertEquals("Usłyszano 6 · w szkicu 3 · do potwierdzenia 4", c.text())
    }

    @Test fun `licznik bez wypowiedzi z sesji pomija Uslyszano, pusty stan jest niewidoczny`() {
        assertEquals("w szkicu 2 · do potwierdzenia 0", KitchenCounters(0, 2, 0).text())
        assertEquals(false, KitchenCounters(0, 0, 0).visible); assertTrue(KitchenCounters(3, 0, 0).visible)
    }

    @Test fun `pominiete pozycje licza sie do potwierdzenia, rozstrzygniete nie`() {
        val pending = listOf(item(1, "a", PendingStatus.SKIPPED), item(2, "b", PendingStatus.RESOLVED), item(3, "c", PendingStatus.UNKNOWN))
        assertEquals(2, KitchenCounters.of(0, emptyList(), pending, 0).toConfirm)
    }

    @Test fun `karty - kolejnosc, pominiete wypowiedzi, pytania o wage, brak duplikatow pytan wyboru`() {
        val opts = listOf(prod(1, "Mleko 2%"), prod(2, "Mleko 3,2%"))
        val pending = listOf(
            item(1, "ryz", PendingStatus.RESOLVED), item(2, "mleko", PendingStatus.NEEDS_CHOICE, 0.1, opts), item(3, "kakao", PendingStatus.NEEDS_AMOUNT, 0.5), item(4, "cebula", PendingStatus.SKIPPED)
        )
        val choose = Question.Choose(ToolCall.AddIngredient("mleko", Quantity(grams = 250.0)), opts, "pytanie")                       // pokryte kartą pozycji „mleko”
        val pw = Question.PieceWeight(ToolCall.AddIngredient("jajka", Quantity(pieces = 2.0)), prod(9, "Jajka"), "waga?")
        val brand = Question.BrandOnly("Piątnica", Quantity(grams = 100.0), listOf("serek wiejski"), "Który produkt marki Piątnica?")
        val cards = ConfirmModel.build(pending, listOf(choose, pw, brand), listOf(Unsure(7, "daj to tam")))
        val kinds = cards.map { it::class.simpleName }
        assertEquals(listOf("Line", "Line", "Line", "SkippedUtterance", "PieceWeight", "Other"), kinds)
        // otwarte przed pominiętymi; w otwartych wg udziału w kcal malejąco (kakao 0,5 przed mlekiem 0,1)
        assertEquals(listOf(3, 2, 4), cards.filterIsInstance<ConfirmCard.Line>().map { it.item.id })
        assertTrue("pytanie wyboru pokryte pozycją nie jest dublowane", cards.filterIsInstance<ConfirmCard.Other>().none { it.question is Question.Choose })
        assertEquals(brand, (cards.last() as ConfirmCard.Other).question)
    }

    @Test fun `pytanie wyboru bez pozycji w kolejce zostaje jako zwykla karta pytania`() {
        val opts = listOf(prod(1, "Mleko 2%"), prod(2, "Mleko 3,2%"))
        val choose = Question.Choose(ToolCall.AddIngredient("mleko", Quantity(grams = 250.0)), opts, "pytanie")
        val cards = ConfirmModel.build(emptyList(), listOf(choose), emptyList())
        assertEquals(1, cards.size); assertTrue(cards.single() is ConfirmCard.Other)
    }

    @Test fun `kazda karta pozycji ma powod albo jest rozstrzygnieta`() {
        for (st in PendingStatus.entries) {
            val reason = ConfirmModel.reason(item(1, "x", st))
            if (st == PendingStatus.RESOLVED) assertNull(reason) else assertNotNull("brak powodu dla $st", reason)
            assertTrue(ConfirmModel.statusLabel(item(1, "x", st)).isNotBlank())
        }
    }

    @Test fun `wagi jajek tylko dla jajek - dane USDA w oznaczeniu UE, inaczej pole liczbowe`() {
        val chips = ConfirmModel.eggChips("Egg, whole, raw, fresh")!!
        assertEquals(listOf("S 44 g", "M 50 g", "L 56 g", "XL 63 g"), chips.map { it.first })
        assertEquals(listOf(44.0, 50.0, 56.0, 63.0), chips.map { it.second })
        assertNotNull(ConfirmModel.eggChips("Jajka kurze"))
        assertNull(ConfirmModel.eggChips("Cebula")); assertNull(ConfirmModel.eggChips("Ser żółty"))
    }

    @Test fun `czas sesji i okno sluchania`() {
        assertEquals("04:12", formatSessionTime(252_000)); assertEquals("00:00", formatSessionTime(-5)); assertEquals("61:01", formatSessionTime(3_661_000))
        assertEquals("30 s", windowLabel(30)); assertEquals("ciągły", windowLabel(null))
    }

    @Test fun `stan sesji - teksty Sluchan, Przygotowuje, Wstrzymany`() {
        assertEquals("Uruchamianie mikrofonu…", phaseTexts(SessionState(phase = SessionPhase.LISTENING, ready = false)).first)
        assertEquals("Słucham · 28 s", phaseTexts(SessionState(phase = SessionPhase.LISTENING, ready = true, remainingMs = 27_100)).first)
        assertEquals("Słucham", phaseTexts(SessionState(phase = SessionPhase.LISTENING, ready = true)).first)
        assertEquals("Słyszę wypowiedź…", phaseTexts(SessionState(phase = SessionPhase.LISTENING, ready = true, speaking = true)).first)
        assertEquals("Wstrzymany", phaseTexts(SessionState(phase = SessionPhase.PAUSED)).first)
    }

    @Test fun `etykieta zapisu - powod blokady z poprawna odmiana`() {
        assertEquals("Zapisz", saveLabel(0))
        assertEquals("Rozstrzygnij 1 pozycję, aby zapisać", saveLabel(1))
        assertEquals("Rozstrzygnij 3 pozycje, aby zapisać", saveLabel(3))
        assertEquals("Rozstrzygnij 5 pozycji, aby zapisać", saveLabel(5))
        assertEquals("Rozstrzygnij 12 pozycji, aby zapisać", saveLabel(12))
    }
}
