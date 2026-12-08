package com.bioos.domain.kitchen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DraftNameGateTest {
    private fun ok(c: ToolCall) = ParsedCall.Ok(c)

    @Test fun `nazwa bez polecenia nazwania jest odrzucona, fraza zostaje skladnikiem bez ilosci`() {
        val out = DraftNameGate.filter(listOf(ok(ToolCall.SetDraft("Pieczone jajko", null, null))), "Pieczone jajko")
        assertEquals(listOf<ParsedCall>(ok(ToolCall.AddIngredient("Pieczone jajko", Quantity()))), out)
    }

    @Test fun `porcje i waga z tego samego wywolania zostaja, nazwa odpada`() {
        val out = DraftNameGate.filter(listOf(ok(ToolCall.SetDraft("Zupa", 800.0, 4))), "4 porcje, gotowe danie 800 g")
        assertTrue(out.contains(ok(ToolCall.SetDraft(null, 800.0, 4))))
        assertTrue(out.contains(ok(ToolCall.AddIngredient("Zupa", Quantity()))))
    }

    @Test fun `jawne polecenia nazwania przepuszczaja nazwe`() {
        for (t in listOf("nazwij szkic Placki", "Nazwa dania: Placki", "nazwa szkicu Placki", "szkic: Placki", "ustaw nazwę Placki", "zmień nazwę na Placki")) {
            assertTrue(t, DraftNameGate.hasNameCommand(t))
            assertEquals(t, listOf<ParsedCall>(ok(ToolCall.SetDraft("Placki", null, null))), DraftNameGate.filter(listOf(ok(ToolCall.SetDraft("Placki", null, null))), t))
        }
        assertFalse(DraftNameGate.hasNameCommand("Pieczone jajko"))
        assertFalse(DraftNameGate.hasNameCommand("dodaj 2 jajka"))
    }

    @Test fun `wywolanie bez nazwy i inne polecenia nie sa ruszane`() {
        val calls = listOf(ok(ToolCall.SetDraft(null, null, 3)), ok(ToolCall.AddIngredient("mleko", Quantity(grams = 100.0))))
        assertEquals(calls, DraftNameGate.filter(calls, "3 porcje i 100 g mleka"))
    }
}
