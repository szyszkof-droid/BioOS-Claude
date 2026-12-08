package com.bioos.ui.newui

import java.nio.ByteBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LabelExposureTest {
    @Test fun ostrzezenieWymagaDwochCiemnychKlatekIZnikaPoDoswietleniu() {
        val exposure = LabelExposure()
        fun frame(level: Int): Boolean {
            val y = ByteBuffer.wrap(ByteArray(32 * 32) { level.toByte() })
            return exposure.update(y, 32, 32, 32, 1)
        }
        assertFalse(frame(24))
        assertFalse(frame(60))
        assertFalse(frame(24))
        assertTrue(frame(24))
        assertTrue(frame(60))
        assertFalse(frame(180))
    }

    @Test fun mierzySrodekPomijajacMarginesyIOdstepyBufora() {
        val exposure = LabelExposure()
        val y = ByteBuffer.wrap(ByteArray(3 + 32 * 72) { 220.toByte() })
        y.position(3)
        for (row in 8 until 24) for (col in 8 until 24) y.put(3 + row * 72 + col * 2, 20)
        assertFalse(exposure.update(y, 32, 32, 72, 2))
        assertTrue(exposure.update(y, 32, 32, 72, 2))
        assertEquals(3, y.position())
    }
}
