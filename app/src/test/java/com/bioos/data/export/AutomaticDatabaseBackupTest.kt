package com.bioos.data.export

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class AutomaticDatabaseBackupTest {
    private val zone = ZoneId.of("Europe/Warsaw")

    @Test fun beforeFourSchedulesTodayAndAfterFourSchedulesTomorrow() {
        assertEquals(LocalDate.of(2026, 12, 31), AutomaticDatabaseBackup.nextDate(Instant.parse("2026-12-31T02:59:59Z"), zone))
        assertEquals(LocalDate.of(2026, 12, 31), AutomaticDatabaseBackup.nextDate(Instant.parse("2026-12-31T03:00:00Z"), zone))
        assertEquals(LocalDate.of(2027, 1, 1), AutomaticDatabaseBackup.nextDate(Instant.parse("2026-12-31T03:01:00Z"), zone))
    }
}
