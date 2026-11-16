package com.bioos.domain.hrv

/**
 * Pakiet standardowej charakterystyki BLE Heart Rate Measurement (0x2A37).
 * [rrTicks] to odstępy R-R w jednostkach 1/1024 s (tak je wysyła pas) — przechowujemy surowe, żeby zapis był bezstratny.
 */
data class HrPacket(val timestampMs: Long, val bpm: Int, val rrTicks: List<Int>) {
    val rrMs: List<Double> get() = rrTicks.map { RrCodec.ticksToMs(it) }
}

/** Parser pakietu 0x2A37 (flagi: bit0 = tętno uint16, bit3 = energia, bit4 = interwały R-R). */
object HrPacketParser {
    /** null = pakiet uszkodzony/za krótki (wywołujący liczy takie pakiety i pokazuje w UI — bez cichego pomijania). */
    fun parse(data: ByteArray, nowMs: Long): HrPacket? {
        if (data.isEmpty()) return null
        val flags = data[0].toInt() and 0xFF
        val isUint16 = (flags and 0x01) != 0
        val hasEnergy = (flags and 0x08) != 0
        val hasRr = (flags and 0x10) != 0

        var offset = 1
        val bpm: Int
        if (isUint16) {
            if (offset + 1 >= data.size) return null
            bpm = (data[offset].toInt() and 0xFF) or ((data[offset + 1].toInt() and 0xFF) shl 8)
            offset += 2
        } else {
            if (offset >= data.size) return null
            bpm = data[offset].toInt() and 0xFF
            offset += 1
        }
        if (hasEnergy) offset += 2

        val rr = mutableListOf<Int>()
        if (hasRr) {
            while (offset + 1 < data.size) {
                rr += (data[offset].toInt() and 0xFF) or ((data[offset + 1].toInt() and 0xFF) shl 8)
                offset += 2
            }
        }
        return HrPacket(nowMs, bpm, rr)
    }
}

/** Zapis surowych R-R jako tekst „816,820,…” (jednostki 1/1024 s) — bezstratny i czytelny w kopii zapasowej. */
object RrCodec {
    fun ticksToMs(ticks: Int): Double = ticks * 1000.0 / 1024.0

    fun encode(ticks: List<Int>): String = ticks.joinToString(",")

    /** Zły fragment to jawny wyjątek (uszkodzony zapis nie może po cichu dać krótszej serii). */
    fun decode(text: String): List<Int> =
        if (text.isBlank()) emptyList() else text.split(',').map { it.trim().toIntOrNull() ?: throw IllegalArgumentException("Uszkodzony zapis R-R: „$it”") }
}
