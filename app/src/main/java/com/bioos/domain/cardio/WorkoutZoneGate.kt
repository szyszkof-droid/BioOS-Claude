package com.bioos.domain.cardio

/** Delay is measured between sensor packets. A gap ends the excursion. */
internal class WorkoutZoneGate(private val delayMs: Long, private val requirePriorEntry: Boolean) {
    private var lastPacket = 0L
    private var firstOutside: Long? = null
    private var armed = !requirePriorEntry
    var active = false
        private set

    fun reset() {
        lastPacket = 0L
        firstOutside = null
        armed = !requirePriorEntry
        active = false
    }

    fun sample(timestamp: Long, outside: Boolean): Boolean {
        if (timestamp <= lastPacket) return active
        if (timestamp - lastPacket > MAX_GAP_MS) reset()
        lastPacket = timestamp
        if (!outside) {
            firstOutside = null
            armed = true
            active = false
        } else if (armed) {
            val since = firstOutside ?: timestamp
            firstOutside = since
            active = timestamp - since >= delayMs
        }
        return active
    }

    companion object { const val MAX_GAP_MS = 5_000L }
}
