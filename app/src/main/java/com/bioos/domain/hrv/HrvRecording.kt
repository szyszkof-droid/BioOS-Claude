package com.bioos.domain.hrv

import java.util.Locale
import kotlin.math.roundToInt

/** Parametry porannego protokołu HRV (nie na sztywno). */
data class HrvProtocolParams(
    /** Czas przygotowania (leżenie, bez nagrywania) przed właściwym pomiarem. */
    val prepSec: Int = 30,
    val durationSec: Int = 180,
    /** Minimalna liczba par poprawnych uderzeń, by wynik był wiarygodny. */
    val minValidPairs: Int = 100,
    /** Maks. odsetek artefaktów (0,15 = 15%). */
    val maxArtifactFraction: Double = 0.15,
    /** Maks. przerwa bez pakietu, po której pomiar jest przerywany. */
    val maxGapMs: Long = 10_000L,
    val filter: RrFilterParams = RrFilterParams()
)

enum class HrvQuality { OK, NO_RR, TOO_FEW_BEATS, TOO_MANY_ARTIFACTS }

data class HrvResult(
    val rmssdMs: Double?,
    val restingBpm: Int?,
    val totalBeats: Int,
    val validBeats: Int,
    val validPairs: Int,
    val artifactFraction: Double,
    val durationSec: Int,
    val quality: HrvQuality,
    /** Surowe R-R (1/1024 s) całego nagrania — zapisywane bezstratnie. */
    val rawTicks: List<Int>
) {
    val accepted: Boolean get() = quality == HrvQuality.OK && rmssdMs != null

    /** Komunikat po polsku z liczbami (dlaczego wynik przyjęto albo odrzucono). */
    fun message(p: HrvProtocolParams): String {
        val pl = Locale.forLanguageTag("pl-PL")
        val art = String.format(pl, "%.0f%%", artifactFraction * 100)
        return when (quality) {
            HrvQuality.OK -> "Pomiar poprawny: $validBeats z $totalBeats uderzeń, artefakty $art."
            HrvQuality.NO_RR -> "Pas nie przesłał odstępów R-R — sprawdź, czy elektrody są zwilżone i pas przylega do skóry. Pomiar odrzucony."
            HrvQuality.TOO_FEW_BEATS -> "Za mało poprawnych uderzeń ($validPairs par, wymagane ${p.minValidPairs}). Pomiar odrzucony — powtórz, leżąc spokojnie."
            HrvQuality.TOO_MANY_ARTIFACTS -> "Za dużo artefaktów ($art, limit ${String.format(pl, "%.0f%%", p.maxArtifactFraction * 100)}) — pas się przesuwał lub elektrody są suche. Pomiar odrzucony."
        }
    }
}

/**
 * Czysty akumulator nagrania R-R (bez zegara i Androida): czas liczy się z znaczników pakietów, więc test nie musi czekać.
 * Pierwszy pakiet z R-R otwiera nagranie; kompletne po [HrvProtocolParams.durationSec].
 */
class HrvRecording(private val params: HrvProtocolParams = HrvProtocolParams()) {
    private val ticks = ArrayList<Int>()
    private var firstTs: Long? = null
    private var lastTs: Long? = null

    val beatCount: Int get() = ticks.size
    val elapsedMs: Long get() = if (firstTs == null || lastTs == null) 0 else lastTs!! - firstTs!!
    val isComplete: Boolean get() = elapsedMs >= params.durationSec * 1000L
    val lastPacketTs: Long? get() = lastTs

    fun onPacket(p: HrPacket) {
        if (isComplete) return
        if (firstTs == null) firstTs = p.timestampMs
        lastTs = p.timestampMs
        ticks += p.rrTicks
    }

    /** Odsetek artefaktów dotychczasowego nagrania (podgląd na żywo). */
    fun liveArtifactFraction(): Double =
        if (ticks.isEmpty()) 0.0 else RrFilter.analyze(ticks.map { RrCodec.ticksToMs(it) }, params.filter).artifactFraction

    fun result(): HrvResult {
        val ms = ticks.map { RrCodec.ticksToMs(it) }
        if (ms.isEmpty()) return HrvResult(null, null, 0, 0, 0, 0.0, (elapsedMs / 1000).toInt(), HrvQuality.NO_RR, emptyList())
        val a = RrFilter.analyze(ms, params.filter)
        val pairs = Hrv.validPairs(a.valid)
        val rmssd = Hrv.rmssd(ms, a.valid)
        val bpm = Hrv.meanBpm(ms, a.valid)?.roundToInt()
        val quality = when {
            pairs < params.minValidPairs -> HrvQuality.TOO_FEW_BEATS
            a.artifactFraction > params.maxArtifactFraction -> HrvQuality.TOO_MANY_ARTIFACTS
            else -> HrvQuality.OK
        }
        return HrvResult(rmssd, bpm, ms.size, a.validCount, pairs, a.artifactFraction, (elapsedMs / 1000).toInt(), quality, ticks.toList())
    }
}
