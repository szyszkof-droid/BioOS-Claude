package com.bioos.domain.products

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BarcodeStabilizerTest {
    private val ean = "4006381333931"

    @Test fun `kod przechodzi dopiero za drugim takim samym odczytem`() {
        val s = BarcodeStabilizer()
        assertNull(s.offer(ean, 0))
        assertEquals(ean, s.offer(ean, 300))
    }

    @Test fun `zla suma kontrolna jest ignorowana i nie liczy sie do trafien`() {
        val s = BarcodeStabilizer()
        assertNull(s.offer("4006381333932", 0))
        assertNull(s.offer("4006381333932", 100))
        assertNull(s.offer(ean, 200)) // pierwszy dobry odczyt
    }

    @Test fun `granica okna - dokladnie 1500 ms jeszcze zalicza, 1501 zaczyna od nowa`() {
        assertEquals(ean, BarcodeStabilizer().also { it.offer(ean, 0) }.offer(ean, 1_500))
        val s = BarcodeStabilizer()
        s.offer(ean, 0)
        assertNull(s.offer(ean, 1_501))
        assertEquals(ean, s.offer(ean, 1_600))
    }

    @Test fun `inny kod zeruje licznik`() {
        val s = BarcodeStabilizer()
        s.offer(ean, 0)
        assertNull(s.offer("96385074", 100))
        assertNull(s.offer(ean, 200))
    }

    @Test fun `po zwroceniu kodu trzeba zebrac trafienia od nowa`() {
        val s = BarcodeStabilizer()
        s.offer(ean, 0); s.offer(ean, 100)
        assertNull(s.offer(ean, 200))
        assertEquals(ean, s.offer(ean, 300))
    }

    @Test fun `odczyt ze spacjami jest normalizowany do cyfr`() {
        val s = BarcodeStabilizer(requiredHits = 1)
        assertEquals(ean, s.offer("4006381 333931", 0))
    }
}
