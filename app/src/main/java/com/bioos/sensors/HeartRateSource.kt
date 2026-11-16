package com.bioos.sensors

import com.bioos.core.bus.SensorStatus
import com.bioos.domain.hrv.HrPacket
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/** Stan łącza ze źródłem tętna (bez LIVE/STALE — to wyznacza [com.bioos.data.hr.HeartRateHub] po pakietach). */
data class HrLink(val status: SensorStatus, val note: String)

/**
 * Źródło tętna i odstępów R-R. Implementuje je pas Polar H9 ([PolarH9Manager]) i [MockHeartRateSource] (testy i rozwój bez paska).
 * Reszta aplikacji (filtr RR, HRV, ekran Dziś) zna tylko ten interfejs.
 */
interface HeartRateSource {
    val packets: SharedFlow<HrPacket>
    val link: StateFlow<HrLink>

    /** Łączy i utrzymuje połączenie (auto-reconnect), aż do [stop]. */
    fun start()
    fun stop()
}

/** Źródło scenariuszowe: pakiety wysyła test lub programista, nic nie dotyka Bluetooth. */
class MockHeartRateSource : HeartRateSource {
    private val _packets = MutableSharedFlow<HrPacket>(extraBufferCapacity = 512)
    private val _link = MutableStateFlow(HrLink(SensorStatus.DISCONNECTED, "Rozłączony"))
    override val packets: SharedFlow<HrPacket> = _packets.asSharedFlow()
    override val link: StateFlow<HrLink> = _link.asStateFlow()

    @Volatile var startCalls = 0; private set
    @Volatile var stopCalls = 0; private set

    /** Ilu odbiorców nasłuchuje pakietów (test czeka, aż koncentrator się podepnie). */
    val subscribers: Int get() = _packets.subscriptionCount.value

    override fun start() { startCalls++; _link.value = HrLink(SensorStatus.CONNECTED_NO_DATA, "Mock połączony") }
    override fun stop() { stopCalls++; _link.value = HrLink(SensorStatus.DISCONNECTED, "Rozłączono") }

    fun setLink(status: SensorStatus, note: String) { _link.value = HrLink(status, note) }
    fun emit(p: HrPacket): Boolean = _packets.tryEmit(p)

    /** Wysyła po jednym pakiecie na każdy odstęp R-R (w ms); czas pakietów rośnie o wartość R-R. Zwraca znacznik końca. */
    fun playRr(rrMs: List<Double>, startTs: Long, bpm: Int = 60): Long {
        var ts = startTs
        for (rr in rrMs) {
            ts += rr.toLong()
            emit(HrPacket(ts, bpm, listOf(Math.round(rr * 1024.0 / 1000.0).toInt())))
        }
        return ts
    }
}
