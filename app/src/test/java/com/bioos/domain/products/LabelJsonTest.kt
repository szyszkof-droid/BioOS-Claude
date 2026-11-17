package com.bioos.domain.products

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LabelJsonTest {
    @Test fun `pelna odpowiedz w bloku markdown`() {
        val raw = "```json\n{\"name\":\"Skyr naturalny\",\"brand\":\"Piątnica\",\"kcal\":63,\"proteinG\":11,\"fatG\":0.2,\"carbsG\":4,\"fiberG\":null,\"sodiumMg\":40}\n```"
        val r = LabelJson.parse(raw)!!
        assertEquals("Skyr naturalny", r.name); assertEquals("Piątnica", r.brand)
        assertEquals(63.0, r.parse.kcal!!, 0.0)
        assertNull(r.parse.fiberG)
        assertTrue(r.parse.missingRequired.isEmpty())
        assertTrue(r.parse.warnings.isNotEmpty()) // zawsze przypomina o sprawdzeniu z opakowaniem
    }

    @Test fun `zero to wartosc, null to brak`() {
        val r = LabelJson.parse("""{"kcal":120,"proteinG":0,"fatG":null,"carbsG":30}""")!!
        assertEquals(0.0, r.parse.proteinG!!, 0.0)
        assertEquals(listOf("tłuszcz"), r.parse.missingRequired)
    }

    @Test fun `smiec i pusty obiekt to null`() {
        assertNull(LabelJson.parse("Nie widzę tabeli"))
        assertNull(LabelJson.parse("{}"))
        assertNull(LabelJson.parse("{broken"))
    }
}
