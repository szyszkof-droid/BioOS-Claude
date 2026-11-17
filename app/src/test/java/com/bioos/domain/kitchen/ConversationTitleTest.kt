package com.bioos.domain.kitchen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationTitleTest {
    @Test fun `krotki tekst - z duzej litery, bez koncowej kropki`() {
        assertEquals("Omlet na śniadanie", ConversationTitle.from("omlet na śniadanie."))
    }

    @Test fun `tylko pierwsze zdanie`() {
        assertEquals("Robię sałatkę", ConversationTitle.from("Robię sałatkę. Dodaj pomidora i ogórka."))
    }

    @Test fun `dlugi tekst jest ucinany na granicy slowa z wielokropkiem`() {
        val t = ConversationTitle.from("dodaję 200 g serka wiejskiego Piątnica, 10 g kakao Deco Moreno, 100 g masła")
        assertTrue(t, t.endsWith("…") && t.length <= 41 && !t.contains("Piątnica,"))
    }

    @Test fun `pusty lub bialy tekst - tytul domyslny, biale znaki zwijane`() {
        assertEquals(ConversationTitle.DEFAULT, ConversationTitle.from("   "))
        assertEquals("Jajka na miękko", ConversationTitle.from("  jajka \n  na   miękko "))
    }

    @Test fun `granica - dokladnie 40 znakow bez wielokropka`() {
        val forty = "a".repeat(40)
        assertEquals("A".padEnd(1, 'A') + "a".repeat(39), ConversationTitle.from(forty))
    }
}
