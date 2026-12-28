package com.bioos.audit

import com.bioos.domain.strength.RestAdjustment.target
import org.junit.Assert.assertEquals
import org.junit.Test

class RestAdjustmentTest {
    @Test fun shorterAfterLongerKeepsOriginalDeadline() {
        assertEquals(90, target(target(90, 12, 15), 21, -15))
    }

    @Test fun longerAfterShorterKeepsOriginalDeadline() {
        assertEquals(120, target(target(120, 10, -15), 40, 15))
    }

    @Test fun endEarlyDoesNotLeaveAnAlarmInThePast() {
        assertEquals(0, target(40, 25, -15))
        assertEquals(0, target(40, 33, -15))
    }

    @Test fun extendAfterExpiryCountsFromNow() {
        assertEquals(100, target(50, 70, 30))
        assertEquals(85, target(0, 70, 15))
        assertEquals(0, target(0, 70, -15))
    }
}
