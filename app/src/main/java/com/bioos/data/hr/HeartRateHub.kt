package com.bioos.data.hr

import com.bioos.core.bus.BioEventBus
import com.bioos.core.bus.HeartRateSnapshot
import com.bioos.core.bus.SensorStatus
import com.bioos.core.log.BioLog
import com.bioos.domain.hrv.HrPacket
import com.bioos.domain.hrv.Hrv
import com.bioos.domain.hrv.RrFilter
import com.bioos.domain.hrv.RrFilterParams
import com.bioos.sensors.HeartRateSource
import com.bioos.sensors.HrLink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Jedyny konsument źródła tętna: z pakietów liczy podgląd na żywo (RMSSD z oczyszczonego okna R-R), publikuje [HeartRateSnapshot]
 * na magistrali i udostępnia surowe pakiety protokołom (np. poranny HRV) przez [addListener].
 * LIVE/STALE wyznacza po upływie czasu od ostatniego pakietu — łącze ([HrLink]) mówi tylko o połączeniu.
 */
class HeartRateHub(
    private val source: HeartRateSource,
    private val bus: BioEventBus,
    scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
    private val filter: RrFilterParams = RrFilterParams(),
    private val staleAfterMs: Long = 5_000L
) {
    /** Odtworzenie ekranu może kontynuować próbę tylko z tym samym źródłem pakietów. */
    internal val instanceId: String = java.util.UUID.randomUUID().toString()
    private val window = ArrayDeque<Double>()
    private var artifactsTotal = 0
    private var rhythmNote = "Rytm stabilny"
    private val listeners = CopyOnWriteArrayList<(HrPacket) -> Unit>()

    // init po deklaracji WSZYSTKICH pól (korutyny ruszają od razu na innych wątkach).
    init {
        scope.launch { source.packets.collect { onPacket(it) } }
        scope.launch { source.link.collect { onLink(it) } }
        scope.launch { while (isActive) { delay(1000L); tick(clock()) } }
    }

    /** Podpina odbiorcę surowych pakietów; zwraca funkcję odpinającą. */
    fun addListener(l: (HrPacket) -> Unit): () -> Unit { listeners += l; return { listeners -= l } }

    @Synchronized
    fun onPacket(p: HrPacket) {
        listeners.forEach { l ->
            try { l(p) } catch (e: Exception) { BioLog.e("Błąd odbiorcy pakietów tętna", e) }
        }
        val added = p.rrMs
        added.forEach { window.addLast(it) }
        while (window.size > WINDOW_SIZE) window.removeFirst()
        val rr = window.toList()
        val a = RrFilter.analyze(rr, filter)
        // artefakty w bieżącym oknie 60 uderzeń (nie licznik narastający od startu aplikacji, który blokowałby LiveCoach.advice)
        val windowArtifacts = a.valid.count { !it }
        val newTail = a.valid.takeLast(added.size)
        val newArtifacts = newTail.count { !it }
        if (newArtifacts > 0) {
            rhythmNote = "Wykryto artefakt R-R (skok > ${(filter.maxJump * 100).toInt()}% lub poza zakresem) — możliwy ruch pasa lub pobudzenie dodatkowe; pominięty w HRV"
        } else if (windowArtifacts == 0) {
            rhythmNote = "Rytm stabilny"
        }
        val rmssd = if (Hrv.validPairs(a.valid) >= MIN_PAIRS_FOR_LIVE) Hrv.rmssd(rr, a.valid) else null
        bus.updateHeartRate(
            HeartRateSnapshot(
                bpm = if (p.bpm > 0) p.bpm else null,
                rmssdMs = rmssd,
                rrCountInWindow = rr.size,
                rhythmJumpsCount = windowArtifacts,
                latestRhythmNote = rhythmNote,
                lastPacketTimestampMs = p.timestampMs,
                status = if (p.bpm > 0) SensorStatus.LIVE else SensorStatus.CONNECTED_NO_DATA,
                statusNote = if (p.bpm > 0) "Sygnał na żywo" else "Brak kontaktu elektrod pasa (0 BPM)"
            )
        )
    }

    @Synchronized
    fun onLink(l: HrLink) {
        val prev = bus.heartRate.value
        when (l.status) {
            SensorStatus.CONNECTED_NO_DATA -> if (prev.status != SensorStatus.LIVE) bus.updateHeartRate(prev.copy(status = l.status, statusNote = l.note))
            SensorStatus.LIVE, SensorStatus.STALE -> {} // te dwa stany wyznaczają pakiety i czas, nie łącze
            else -> {
                window.clear()
                rhythmNote = "Rytm stabilny"
                bus.updateHeartRate(prev.copy(status = l.status, statusNote = l.note, rrCountInWindow = 0, rhythmJumpsCount = 0, latestRhythmNote = rhythmNote))
            }
        }
    }

    /** Wywoływane co sekundę: LIVE → STALE po [staleAfterMs] bez pakietu. */
    @Synchronized
    fun tick(nowMs: Long) {
        val snap = bus.heartRate.value
        if (snap.status == SensorStatus.LIVE && snap.lastPacketTimestampMs > 0L) {
            val age = nowMs - snap.lastPacketTimestampMs
            if (age > staleAfterMs) {
                bus.updateHeartRate(snap.copy(status = SensorStatus.STALE, statusNote = "Pomiar nieaktualny (${age / 1000}s bez pakietu)"))
            }
        }
    }

    companion object {
        const val WINDOW_SIZE = 60
        const val MIN_PAIRS_FOR_LIVE = 10
    }
}
