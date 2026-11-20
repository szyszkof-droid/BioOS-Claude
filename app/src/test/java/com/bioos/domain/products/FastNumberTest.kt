package com.bioos.domain.products

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FastNumberTest {
    @Test fun `parsuje liczby jak toDoubleOrNull`() {
        for (s in listOf("0", "12", "-3.5", "+4.25", ".5", "1e3", "1.5E-2", "007", "123456.789")) assertEquals(s, s.toDoubleOrNull(), FastNumber.double(s))
    }
    @Test fun `odrzuca puste, tekst, NaN i nieskonczonosc`() {
        for (s in listOf("", "abc", "NaN", "Infinity", "-Infinity", "0x1p3", "1,5", "1.2.3", " 5", "5 ")) assertNull("'$s'", FastNumber.double(s))
        assertNull(FastNumber.double(null))
    }
}
