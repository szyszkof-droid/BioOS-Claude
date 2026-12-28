package com.bioos.domain.strength

/** Cel mierzony od zapisu serii. Nie przesuwaj terminu o czas obsługi przycisku. */
internal object RestAdjustment {
    fun target(current: Int, elapsed: Int, delta: Int): Int {
        require(delta == -15 || delta == 15 || delta == 30)
        require(current >= 0 && elapsed >= 0)
        if (delta < 0 && current <= elapsed) return current
        val seconds = maxOf(current, elapsed).toLong() + delta
        return if (seconds <= elapsed) 0 else seconds.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }
}
