package com.bioos.domain.strength

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionHistoryTest {
    @Test fun `sesja w toku bez oznaczenia`() = assertNull(SessionHistory.note(1_000, null, 0, 0))
    @Test fun `pusta sesja`() = assertTrue(SessionHistory.note(0, 600_000, 0, 0)!!.startsWith("Pusta"))
    @Test fun `sesje 38 i 39 z telefonu - 2 s i 1 seria to mozliwa sesja testowa`() {
        assertTrue(SessionHistory.note(1794822214509, 1794822216443, 1, 0)!!.contains("możliwa sesja testowa"))
        assertTrue(SessionHistory.note(1794822395107, 1794822397727, 1, 0)!!.contains("2 s"))
    }
    @Test fun `normalna sesja i krotka z tetnem bez oznaczenia`() {
        assertNull(SessionHistory.note(1794846934872, 1794854054981, 1, 0))     // #40: 2 h
        assertNull(SessionHistory.note(0, 60_000, 1, 1))                         // krótka, ale z tętnem
        assertNull(SessionHistory.note(0, 60_000, 2, 0))                         // dwie serie
        assertNotNull(SessionHistory.note(0, 119_999, 1, 0)); assertNull(SessionHistory.note(0, 120_000, 1, 0))
    }
}
