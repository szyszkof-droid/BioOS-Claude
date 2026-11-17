package com.bioos.domain.dishes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IngredientsJsonTest {
    @Test fun `zapis i odczyt z pustym id produktu`() {
        val refs = listOf(IngredientRef(5, "Jajko", 100.0), IngredientRef(null, "Sól", 1.5))
        assertEquals(refs, IngredientsJson.decode(IngredientsJson.encode(refs)))
    }

    @Test fun `brak lub uszkodzony zapis to null, nie wyjatek`() {
        assertNull(IngredientsJson.decode(null))
        assertNull(IngredientsJson.decode(""))
        assertNull(IngredientsJson.decode("[{\"name\":1"))
        assertNull(IngredientsJson.decode("[{\"productId\":1}]")) // brak nazwy i gramatury
    }
}
