package com.bioos.domain.kitchen

import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiConfigCheckTest {
    @Test fun `brak jakiegokolwiek klucza`() = assertTrue(AiConfigCheck.problem(false, false, "model")!!.contains("klucza"))
    @Test fun `klucz bez modelu i bez zapasowego klucza`() = assertTrue(AiConfigCheck.problem(true, false, " ")!!.contains("modelu"))
    @Test fun `klucz z modelem lub zapasowy klucz Groq - bez zastrzezen`() {
        assertNull(AiConfigCheck.problem(true, false, "m"))
        assertNull(AiConfigCheck.problem(false, true, ""))
        assertNull(AiConfigCheck.problem(true, true, ""))
    }
}
