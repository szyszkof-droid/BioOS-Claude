package com.bioos.modules.strength

import com.bioos.core.bus.SensorStatus
import org.junit.Assert.*
import org.junit.Test

class Etap14H9ExitTest {
    @Test fun backgroundRestrictionsAfterCommitCannotAbortSummary() {
        var requests = 0
        assertFalse(stopH9AfterSession(SensorStatus.CONNECTING) {
            requests++
            throw IllegalStateException("service start refused")
        })
        assertEquals(1, requests)
    }

    @Test fun revokedPermissionIsReported() {
        assertFalse(stopH9AfterSession(SensorStatus.SCANNING) { throw SecurityException() })
    }

    @Test fun activeSensorIsNotStopped() {
        assertTrue(stopH9AfterSession(SensorStatus.LIVE) { fail("unexpected disconnect") })
    }

    @Test fun scanningIsStoppedOnce() {
        var stops = 0
        assertTrue(stopH9AfterSession(SensorStatus.SCANNING) { stops++ })
        assertEquals(1, stops)
    }
}
