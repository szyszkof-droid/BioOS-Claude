package com.bioos.domain.products

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EanTest {
    @Test fun `poprawne kody EAN-13, EAN-8 i UPC-A`() {
        assertTrue(Ean.isValid("4006381333931"))
        assertTrue(Ean.isValid("96385074"))
        assertTrue(Ean.isValid("036000291452"))
        assertTrue(Ean.isValid("4006381 333931")) // spacje
    }

    @Test fun `zla suma kontrolna, dlugosc i znaki`() {
        assertFalse(Ean.isValid("4006381333932"))
        assertFalse(Ean.isValid("400638133393"))
        assertFalse(Ean.isValid("40063813339A1"))
        assertFalse(Ean.isValid(""))
    }

    @Test fun `komunikaty bledow`() {
        assertNull(Ean.error("4006381333931"))
        assertNotNull(Ean.error("123"))
        assertEquals("Wpisz kod kreskowy (8, 12 lub 13 cyfr).", Ean.error(" "))
    }
}
