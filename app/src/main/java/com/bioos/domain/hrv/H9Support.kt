package com.bioos.domain.hrv

/** Opóźnienia kolejnych prób ponownego łączenia z H9: 1, 2, 4, 8, 16 s, potem co 30 s (parametry). */
data class ReconnectPolicy(val baseMs: Long = 1_000L, val maxMs: Long = 30_000L, val maxInitialAttempts: Int = 3) {
    /** @param attempt numer próby od 1 */
    fun delayMs(attempt: Int): Long {
        require(attempt >= 1) { "Numer próby zaczyna się od 1" }
        val shift = (attempt - 1).coerceAtMost(20)
        return minOf(baseMs shl shift, maxMs)
    }

    /** true, gdy pas nigdy się nie połączył w tej sesji i wyczerpano limit początkowych prób. */
    fun isInitialScanExhausted(attempt: Int): Boolean = attempt >= maxInitialAttempts
}

/** Przypomnienie o wymianie baterii CR2025 w H9 (ok. co 12 miesięcy). */
object BatteryReminder {
    const val INTERVAL_DAYS = 365
    const val WARN_DAYS = 30

    enum class Level { UNKNOWN, OK, SOON, OVERDUE }
    data class Status(val level: Level, val daysSince: Int?, val daysLeft: Int?, val message: String)

    private const val DAY_MS = 24L * 3600 * 1000

    /** @param changedAtMs kiedy użytkownik wymienił baterię (null = nie wiemy) */
    fun status(changedAtMs: Long?, nowMs: Long, intervalDays: Int = INTERVAL_DAYS, warnDays: Int = WARN_DAYS): Status {
        if (changedAtMs == null) return Status(Level.UNKNOWN, null, null, "Brak daty wymiany baterii H9 (CR2025) — ustaw datę, aby otrzymywać przypomnienie co ~12 miesięcy.")
        val since = ((nowMs - changedAtMs) / DAY_MS).toInt().coerceAtLeast(0)
        val left = intervalDays - since
        return when {
            left <= 0 -> Status(Level.OVERDUE, since, left, "Bateria H9 (CR2025) ma $since dni — czas ją wymienić (zalecane co ok. 12 miesięcy), bo pomiary HRV mogą się urywać.")
            left <= warnDays -> Status(Level.SOON, since, left, "Bateria H9 (CR2025) ma $since dni — wymień ją w ciągu $left dni.")
            else -> Status(Level.OK, since, left, "Bateria H9 (CR2025): wymieniona $since dni temu, zostało ok. $left dni do wymiany.")
        }
    }
}
