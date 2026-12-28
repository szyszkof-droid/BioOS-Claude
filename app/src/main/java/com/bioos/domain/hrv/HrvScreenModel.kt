package com.bioos.domain.hrv

import com.bioos.core.bus.HeartRateSnapshot
import com.bioos.core.bus.SensorStatus
import com.bioos.data.hr.MorningHrvService.ProtocolState
import com.bioos.domain.format.PolishDates
import com.bioos.domain.nutrition.DayKeys
import com.bioos.domain.readiness.HrvBaseline
import com.bioos.domain.readiness.MorningRecord
import com.bioos.domain.readiness.ReadinessMath

/**
 * Model planszy „Pomiar HRV” (etap 3.1; czysta logika, bez Androida): tylko to, co aplikacja ma — stan [com.bioos.data.hr.MorningHrvService], bieżący odczyt z H9 (`HeartRateSnapshot`),
 * norma i poranne zapisy. Żadnych nowych obliczeń HRV i żadnych wartości zastępczych: RMSSD „na żywo” NIE jest pokazywany, bo stan protokołu go nie dostarcza (wynik liczy się z oczyszczonych R-R po nagraniu).
 */
enum class HrvPhase { IDLE, PREPARING, RECORDING, SAVING, DONE, FAILED }

enum class HrvTone { OK, WARN, DANGER, NEUTRAL }

data class HrvDeviceUi(val title: String, val signal: String, val tone: HrvTone, val connected: Boolean, val battery: String)

data class HrvRingUi(val fraction: Float, val center: String, val caption: String)

data class HrvRecordingUi(val bpm: Int?, val intervals: Int, val artifactPct: Int?, val elapsed: String)

data class HrvLastUi(val title: String, val valueText: String, val trend: List<Double>, val baselineText: String)

data class HrvScreenUi(
    val phase: HrvPhase,
    val device: HrvDeviceUi,
    val ring: HrvRingUi?,
    val recording: HrvRecordingUi?,
    val message: String?,
    val messageIsError: Boolean,
    val startEnabled: Boolean,
    /** Powód nieaktywnego „Start pomiaru” (jedna linia); null, gdy start jest możliwy. */
    val startDisabledReason: String?,
    val autoSaveNote: String,
    val steps: List<String>,
    val last: HrvLastUi?,
    val attemptsNote: String? = null
) {
    fun withAttempts(attempts: List<HrvAttempt>, chosen: Long?): HrvScreenUi {
        val daily = HrvAttempts.describe(attempts, chosen)
        return copy(last = last?.let { item ->
            if (daily.title != null) item.copy(title = daily.title) else item
        }, attemptsNote = daily.details)
    }
}

object HrvScreenModel {
    fun mmss(sec: Int): String { val s = sec.coerceAtLeast(0); return "${s / 60}:${"%02d".format(s % 60)}" }

    /** Wartości RMSSD z ostatnich 7 dni (włącznie z dziś), od najstarszego; dzień bez pomiaru nie dodaje punktu. */
    fun trend7(records: List<MorningRecord>, todayKey: String): List<Double> {
        val from = DayKeys.plusDays(todayKey, -6)
        return records.filter { it.rmssdMs != null && it.dayKey >= from && it.dayKey <= todayKey }.sortedBy { it.dayKey }.mapNotNull { it.rmssdMs }
    }

    fun last(records: List<MorningRecord>, baseline: HrvBaseline?, todayKey: String): HrvLastUi? {
        val r = records.filter { it.rmssdMs != null }.maxByOrNull { it.dayKey } ?: return null
        val title = when {
            r.dayKey != todayKey -> "Ostatni pomiar, ${PolishDates.formatDayKey(r.dayKey)}"
            r.hrvSessionId != null -> "Pomiar dnia"
            else -> "Ostatni pomiar, dziś rano"
        }
        val base = baseline?.let { "Norma: ${"%.0f".format(it.meanMs)} ms (średnia z ${it.days} dni)." }
            ?: "Norma 7 dni wymaga co najmniej ${ReadinessMath.BASELINE_MIN_DAYS} dni pomiarów."
        return HrvLastUi(title, "HRV ${"%.0f".format(r.rmssdMs)} ms", trend7(records, todayKey), base)
    }

    fun device(hr: HeartRateSnapshot, batteryMessage: String): HrvDeviceUi {
        val (title, tone) = when (hr.status) {
            SensorStatus.LIVE -> "Polar H9 · połączony" to HrvTone.OK
            SensorStatus.SCANNING, SensorStatus.CONNECTING, SensorStatus.CONNECTED_NO_DATA -> "Polar H9 · łączenie…" to HrvTone.WARN
            SensorStatus.STALE -> "Polar H9 · sygnał nieaktualny" to HrvTone.WARN
            SensorStatus.ERROR -> "Polar H9 · błąd połączenia" to HrvTone.DANGER
            SensorStatus.DISCONNECTED -> "Polar H9 · niepołączony" to HrvTone.NEUTRAL
        }
        val signal = if (hr.isFresh()) "Sygnał na żywo: ${hr.bpm} BPM" else hr.statusNote
        val connected = hr.status != SensorStatus.DISCONNECTED && hr.status != SensorStatus.ERROR
        return HrvDeviceUi(title, signal, tone, connected, batteryMessage)
    }

    fun build(
        state: ProtocolState, hr: HeartRateSnapshot, baseline: HrvBaseline?, records: List<MorningRecord>, todayKey: String,
        params: HrvProtocolParams, batteryMessage: String
    ): HrvScreenUi {
        val steps = listOf(
            "1. Zwilżyć elektrody wodą i założyć pas na klatkę piersiową.",
            "2. Rano, po toalecie, położyć się na plecach. Oddychać spokojnie, bez rozmowy i ruchu.",
            "3. Trzymać telefon w pobliżu. Pas H9 przesyła dane w trakcie pomiaru.",
            "4. Przygotowanie trwa ${params.prepSec} s. Czas nagrania: ${mmss(params.durationSec)}."
        )
        val autoSave = "Automatyczny zapis po zakończeniu nagrania (${mmss(params.durationSec)})."
        val fresh = hr.isFresh()
        val reason = if (fresh) null else "Do rozpoczęcia pomiaru potrzebny jest aktualny sygnał H9."
        val dev = device(hr, batteryMessage); val lastUi = last(records, baseline, todayKey)
        fun ui(phase: HrvPhase, ring: HrvRingUi? = null, recording: HrvRecordingUi? = null, message: String? = null, error: Boolean = false, startEnabled: Boolean = false, why: String? = null) =
            HrvScreenUi(phase, dev, ring, recording, message, error, startEnabled, why, autoSave, steps, lastUi)
        return when (state) {
            ProtocolState.Idle -> ui(HrvPhase.IDLE, startEnabled = fresh, why = reason)
            is ProtocolState.Failed -> ui(HrvPhase.FAILED, message = state.message, error = true, startEnabled = fresh, why = reason)
            is ProtocolState.Preparing -> ui(
                HrvPhase.PREPARING, HrvRingUi(1f - state.secondsLeft.toFloat() / state.totalSec, "${state.secondsLeft}", "s do startu pomiaru"),
                message = "Pozostać w pozycji leżącej i oddychać spokojnie."
            )
            is ProtocolState.Recording -> ui(
                HrvPhase.RECORDING, HrvRingUi(state.elapsedSec.toFloat() / state.totalSec, mmss(state.totalSec - state.elapsedSec), "z ${mmss(state.totalSec)}"),
                recording = HrvRecordingUi(hr.bpm.takeIf { fresh }, state.beats, state.artifactPct.takeIf { state.beats > 0 }, mmss(state.elapsedSec)),
                message = "Podczas rejestracji ekran pozostaje włączony."
            )
            ProtocolState.Saving -> ui(HrvPhase.SAVING, message = "Zapisywanie wyniku…")
            is ProtocolState.Done -> ui(
                HrvPhase.DONE,
                message = (if (state.accepted) "HRV (RMSSD): ${"%.0f".format(state.result.rmssdMs)} ms • tętno spoczynkowe: ${state.result.restingBpm ?: "—"} BPM" else "Pomiar odrzucony") + "\n" + state.message,
                error = !state.accepted
            )
        }
    }
}
