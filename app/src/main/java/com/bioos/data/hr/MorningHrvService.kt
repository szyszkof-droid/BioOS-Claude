package com.bioos.data.hr

import com.bioos.core.bus.BioEventBus
import com.bioos.core.log.BioLog
import com.bioos.data.readiness.ReadinessRepository
import com.bioos.domain.hrv.HrvProtocolParams
import com.bioos.domain.hrv.HrvRecording
import com.bioos.domain.hrv.HrvResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Poranny protokół HRV: przygotowanie (leżenie) → nagranie 3 min → wynik z oczyszczonych R-R → zapis (surowe R-R zawsze).
 * Każde niepowodzenie (brak sygnału, utrata pakietów, odrzucona jakość, błąd zapisu) kończy się stanem [ProtocolState.Failed]
 * albo [ProtocolState.Done] z komunikatem — nigdy po cichu.
 */
class MorningHrvService(
    private val hub: HeartRateHub,
    private val bus: BioEventBus,
    private val readiness: ReadinessRepository,
    private val scope: CoroutineScope,
    private val params: HrvProtocolParams = HrvProtocolParams(),
    private val clock: () -> Long = System::currentTimeMillis
) {
    sealed interface ProtocolState {
        data object Idle : ProtocolState
        data class Preparing(val secondsLeft: Int, val totalSec: Int) : ProtocolState
        data class Recording(val elapsedSec: Int, val totalSec: Int, val beats: Int, val artifactPct: Int) : ProtocolState
        data object Saving : ProtocolState
        /** [accepted] = czy pomiar zapisano jako HRV dnia; [message] opisuje jakość i zapis. */
        data class Done(val result: HrvResult, val accepted: Boolean, val message: String) : ProtocolState
        data class Failed(val message: String) : ProtocolState
    }

    private val lock = Any()
    private val _state = MutableStateFlow<ProtocolState>(ProtocolState.Idle)
    val state: StateFlow<ProtocolState> = _state.asStateFlow()

    private var recording: HrvRecording? = null
    private var unlisten: (() -> Unit)? = null
    private var prepEndsAt = 0L
    private var startedAt = 0L

    val protocolParams: HrvProtocolParams get() = params

    // init po deklaracji WSZYSTKICH pól.
    init {
        scope.launch { while (isActive) { delay(500L); tick(clock()) } }
    }

    /** Czy trwa przygotowanie/nagranie/zapis (UI blokuje drugi start). */
    val isBusy: Boolean get() = _state.value.let { it is ProtocolState.Preparing || it is ProtocolState.Recording || it is ProtocolState.Saving }

    /** Zwraca komunikat o przyczynie odmowy startu albo null, gdy protokół wystartował. */
    fun start(): String? = synchronized(lock) {
        if (isBusy) return "Pomiar już trwa."
        val now = clock()
        if (!bus.heartRate.value.isFresh(now)) {
            val msg = "Pas H9 nie przesyła tętna (${bus.heartRate.value.statusNote}). Załóż pas ze zwilżonymi elektrodami, połącz go i spróbuj ponownie."
            _state.value = ProtocolState.Failed(msg)
            return msg
        }
        startedAt = now
        if (params.prepSec > 0) {
            prepEndsAt = now + params.prepSec * 1000L
            _state.value = ProtocolState.Preparing(params.prepSec, params.prepSec)
        } else beginRecording(now)
        null
    }

    fun cancel() = synchronized(lock) {
        if (!isBusy) return@synchronized
        stopListening()
        _state.value = ProtocolState.Idle
    }

    /** Powrót do ekranu startowego po Done/Failed. */
    fun reset() = synchronized(lock) { if (!isBusy) _state.value = ProtocolState.Idle }

    private fun beginRecording(now: Long) {
        val rec = HrvRecording(params)
        recording = rec
        startedAt = now
        unlisten = hub.addListener { packet ->
            // Odbiór i odczyt przez zegar tworzą jeden spójny stan czasu oraz odstępów R-R.
            // Odpięty słuchacz może wciąż być w migawce odbiorców HeartRateHub.
            synchronized(lock) {
                if (recording === rec) rec.onPacket(packet)
            }
        }
        _state.value = ProtocolState.Recording(0, params.durationSec, 0, 0)
    }

    private fun stopListening() {
        unlisten?.invoke(); unlisten = null; recording = null
    }

    /** Krok protokołu (co 500 ms z zegara; w testach wołany ręcznie). */
    fun tick(nowMs: Long) = synchronized(lock) {
        when (val s = _state.value) {
            is ProtocolState.Preparing -> {
                if (!bus.heartRate.value.isFresh(nowMs, params.maxGapMs)) { fail("Utracono sygnał z paska podczas przygotowania — pomiar przerwany. Sprawdź pas i zacznij od nowa."); return@synchronized }
                if (nowMs >= prepEndsAt) beginRecording(nowMs)
                else _state.value = ProtocolState.Preparing(((prepEndsAt - nowMs + 999) / 1000).toInt(), s.totalSec)
            }
            is ProtocolState.Recording -> {
                val rec = recording ?: return@synchronized
                val lastSeen = rec.lastPacketTs?.let { maxOf(it, startedAt) } ?: startedAt
                if (nowMs - lastSeen > params.maxGapMs) {
                    fail("Utracono sygnał z paska na ponad ${params.maxGapMs / 1000} s — pomiar przerwany i nie zapisany. Sprawdź pas i powtórz.")
                    return@synchronized
                }
                if (rec.isComplete) { finish(rec); return@synchronized }
                _state.value = ProtocolState.Recording((rec.elapsedMs / 1000).toInt(), params.durationSec, rec.beatCount, (rec.liveArtifactFraction() * 100).toInt())
            }
            else -> {}
        }
    }

    private fun fail(message: String) {
        stopListening()
        _state.value = ProtocolState.Failed(message)
    }

    private fun finish(rec: HrvRecording) {
        stopListening()
        val result = rec.result()
        val started = startedAt
        _state.value = ProtocolState.Saving
        scope.launch {
            val outcome = try {
                readiness.recordHrv(result, started)
            } catch (e: Exception) {
                BioLog.e("Zapis wyniku HRV nie powiódł się", e)
                ReadinessRepository.HrvOutcome.Failed("Nie udało się zapisać pomiaru: ${e.message ?: e::class.java.simpleName}")
            }
            val next = when (outcome) {
                is ReadinessRepository.HrvOutcome.Failed -> ProtocolState.Failed(outcome.message)
                is ReadinessRepository.HrvOutcome.Saved -> {
                    val text = result.message(params) + " " + when {
                        !outcome.asDayHrv -> "Nie zapisano jako HRV dnia (surowe R-R zachowano)."
                        outcome.replacedPrevious -> "Zapisano jako HRV dnia (zastąpiło wcześniejszy pomiar z dzisiaj)."
                        else -> "Zapisano jako HRV dnia."
                    }
                    ProtocolState.Done(result, outcome.asDayHrv, text)
                }
            }
            synchronized(lock) { _state.value = next }
        }
    }
}
