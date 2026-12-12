package com.bioos.domain.cardio

import com.bioos.domain.profile.ProfileValidation
import com.bioos.domain.strength.MuscleGroup
import com.bioos.domain.strength.PlannedExercise
import kotlin.math.roundToInt

/**
 * Protokół norweski 4×4 min (Helgerud i in. 2007; PROPOZYCJA §4.4):
 * - 8 min rozgrzewki (60–70% HRmax),
 * - 4 × 4 min pracy (85–95% HRmax) przedzielone 3 × 3 min aktywnego odpoczynku (60–70% HRmax),
 * - 5 min schłodzenia (60–70% HRmax).
 * Łącznie: 38 min (2280 s).
 */
object IntervalProtocol {
    const val WARMUP_SEC = 8 * 60
    const val WORK_SEC = 4 * 60
    const val RECOVERY_SEC = 3 * 60
    const val COOLDOWN_SEC = 5 * 60
    const val ROUNDS = 4
    const val TOTAL_SEC = WARMUP_SEC + ROUNDS * WORK_SEC + (ROUNDS - 1) * RECOVERY_SEC + COOLDOWN_SEC

    enum class PhaseKind { WARMUP, WORK, RECOVERY, COOLDOWN, DONE }

    data class PhaseState(
        val kind: PhaseKind,
        val label: String,
        val round: Int,
        val targetHrRange: IntRange,
        val remainingSeconds: Long,
        val progress: Float,
        val cue: String
    )

    fun workZone(hrMax: Int): IntRange {
        val lo = (hrMax * 0.85).roundToInt()
        val hi = (hrMax * 0.95).roundToInt().coerceAtLeast(lo + 1)
        return lo..hi
    }

    fun easyZone(hrMax: Int): IntRange {
        val lo = (hrMax * 0.60).roundToInt()
        val hi = (hrMax * 0.70).roundToInt().coerceAtLeast(lo + 1)
        return lo..hi
    }

    fun phaseAt(elapsedSeconds: Long, hrMax: Int): PhaseState {
        val elapsed = elapsedSeconds.coerceAtLeast(0L)
        val easy = easyZone(hrMax)
        val work = workZone(hrMax)
        val progress = (elapsed.toFloat() / TOTAL_SEC.toFloat()).coerceIn(0f, 1f)

        var cursor = 0L
        // Rozgrzewka
        if (elapsed < cursor + WARMUP_SEC) {
            return PhaseState(
                kind = PhaseKind.WARMUP,
                label = "Rozgrzewka",
                round = 0,
                targetHrRange = easy,
                remainingSeconds = (cursor + WARMUP_SEC) - elapsed,
                progress = progress,
                cue = "Spokojny rozruch w ${easy.first}–${easy.last} bpm przed pierwszym interwałem."
            )
        }
        cursor += WARMUP_SEC

        // 4 rundy pracy + 3 odpoczynki między rundami
        for (r in 1..ROUNDS) {
            if (elapsed < cursor + WORK_SEC) {
                return PhaseState(
                    kind = PhaseKind.WORK,
                    label = "Interwał $r/$ROUNDS",
                    round = r,
                    targetHrRange = work,
                    remainingSeconds = (cursor + WORK_SEC) - elapsed,
                    progress = progress,
                    cue = "Mocne, równe tempo (85–95% HRmax: ${work.first}–${work.last} bpm) — bez sprintu na start."
                )
            }
            cursor += WORK_SEC
            if (r < ROUNDS) {
                if (elapsed < cursor + RECOVERY_SEC) {
                    return PhaseState(
                        kind = PhaseKind.RECOVERY,
                        label = "Odpoczynek aktywny $r/${ROUNDS - 1}",
                        round = r,
                        targetHrRange = easy,
                        remainingSeconds = (cursor + RECOVERY_SEC) - elapsed,
                        progress = progress,
                        cue = "Aktywny trucht lub marsz (${easy.first}–${easy.last} bpm), przygotuj oddech do kolejnej rundy."
                    )
                }
                cursor += RECOVERY_SEC
            }
        }

        // Schłodzenie
        if (elapsed < cursor + COOLDOWN_SEC) {
            return PhaseState(
                kind = PhaseKind.COOLDOWN,
                label = "Schłodzenie",
                round = ROUNDS,
                targetHrRange = easy,
                remainingSeconds = (cursor + COOLDOWN_SEC) - elapsed,
                progress = progress,
                cue = "Spokojny marsz i stopniowe obniżanie tętna poniżej ${easy.last} bpm."
            )
        }

        return PhaseState(
            kind = PhaseKind.DONE,
            label = "Protokół 4×4 ukończony",
            round = ROUNDS,
            targetHrRange = easy,
            remainingSeconds = 0L,
            progress = 1f,
            cue = "Świetna robota — zakończ sesję i po zakończeniu poczekaj 60 s w spokoju na pomiar HRR60."
        )
    }
}

/**
 * Reguła interferencji treningu łączonego (Schumann i in. 2022; PROPOZYCJA §4.5):
 * Interwały 4×4 nie powinny wypadać w oknie 24 h przed lub po ciężkim dniu nóg.
 */
object HeavyLegsInterference {
    const val HEAVY_LEG_SETS_THRESHOLD = 6
    private val LEG_GROUPS = setOf(MuscleGroup.QUADS, MuscleGroup.HAMSTRINGS, MuscleGroup.GLUTES)

    data class CheckResult(
        val blockHiit: Boolean,
        val nextDayLegSets: Int,
        val recent24hLegSets: Int,
        val reason: String?
    )

    fun isLegGroup(group: MuscleGroup?): Boolean = group != null && group in LEG_GROUPS

    fun check(nextDayWorkout: List<PlannedExercise>, recent24hLegSets: Int): CheckResult {
        val nextLegSets = nextDayWorkout
            .filter { isLegGroup(it.group) || isLegGroup(it.ref.exercise?.primary) }
            .sumOf { it.sets }
        return when {
            recent24hLegSets >= HEAVY_LEG_SETS_THRESHOLD -> CheckResult(
                blockHiit = true,
                nextDayLegSets = nextLegSets,
                recent24hLegSets = recent24hLegSets,
                reason = "Interwały 4×4 wstrzymane: w ostatnich 24 h wykonano ciężki trening nóg ($recent24hLegSets serii). Wybierz spokojną Strefę 2 lub rower."
            )
            nextLegSets >= HEAVY_LEG_SETS_THRESHOLD -> CheckResult(
                blockHiit = true,
                nextDayLegSets = nextLegSets,
                recent24hLegSets = recent24hLegSets,
                reason = "Interwały 4×4 wstrzymane: następny w rotacji jest ciężki dzień nóg ($nextLegSets serii). Wybierz spokojną Strefę 2."
            )
            else -> CheckResult(
                blockHiit = false,
                nextDayLegSets = nextLegSets,
                recent24hLegSets = recent24hLegSets,
                reason = null
            )
        }
    }
}

/**
 * Informacyjne ostrzeżenia bezpieczeństwa podczas sesji cardio (PROPOZYCJA §4.6).
 * Nigdy nie stawia diagnozy — przy przekroczeniu HRmax lub nagłych skokach R-R proponuje zwolnienie lub przerwanie.
 */
object LiveCardioSafetyGuard {
    const val OVER_HRMAX_CONSECUTIVE_SAMPLES = 5
    const val RR_JUMPS_ALERT_THRESHOLD = 3

    enum class AlertKind { OVER_HR_MAX, RR_JUMPS }

    data class SafetyAlert(
        val kind: AlertKind,
        val title: String,
        val message: String
    )

    fun evaluate(recentBpms: List<Int>, hrMax: Int, rhythmJumpsInSession: Int): SafetyAlert? {
        if (hrMax > 0 && recentBpms.size >= OVER_HRMAX_CONSECUTIVE_SAMPLES) {
            val tail = recentBpms.takeLast(OVER_HRMAX_CONSECUTIVE_SAMPLES)
            if (tail.all { it > hrMax }) {
                val peak = tail.max()
                return SafetyAlert(
                    kind = AlertKind.OVER_HR_MAX,
                    title = "Tętno powyżej HRmax ($peak > $hrMax bpm)",
                    message = "Tętno utrzymuje się powyżej HRmax ($hrMax bpm). Zwolnij lub przerwij sesję. Przy bólu w klatce piersiowej lub zawrotach głowy przerwij wysiłek i skonsultuj się z lekarzem."
                )
            }
        }
        if (rhythmJumpsInSession >= RR_JUMPS_ALERT_THRESHOLD) {
            return SafetyAlert(
                kind = AlertKind.RR_JUMPS,
                title = "Nagłe skoki rytmu R-R ($rhythmJumpsInSession)",
                message = "Wykryto $rhythmJumpsInSession nagłe skoki odstępów R-R podczas sesji. Zwolnij, wyrównaj oddech lub przerwij wysiłek. To sygnał orientacyjny z paska, nie diagnoza."
            )
        }
        return null
    }
}

/**
 * Filtr zakłóceń dla próby HRmax z pasa Polar H9 (C17):
 * pojedyncza próbka artefaktu (np. 225 bpm) NIE ustawia szczytowego tętna.
 * Wymaga [WINDOW_SIZE] kolejnych spójnych próbek (rozrzut ≤ [MAX_SPREAD_BPM]) w dozwolonym zakresie HRmax,
 * a jako wiarygodny szczyt przyjmuje minimum z tego spójnego okna.
 */
class SustainedHrPeakFilter {
    companion object {
        const val WINDOW_SIZE = 3
        const val MAX_SPREAD_BPM = 8
    }

    private val window = ArrayDeque<Int>(WINDOW_SIZE)
    var peakBpm: Int? = null
        private set

    fun reset() {
        window.clear()
        peakBpm = null
    }

    /** Dodaje kolejny odczyt z pasa i zwraca zaktualizowany wiarygodny szczyt (albo dotychczasowy). */
    fun offer(sampleBpm: Int): Int? {
        if (sampleBpm !in ProfileValidation.HR_MAX_RANGE) {
            // Odczyt spoza zakresu (np. szum 250 lub 40 bpm) przerywa ciągłość okna
            window.clear()
            return peakBpm
        }
        window.addLast(sampleBpm)
        if (window.size > WINDOW_SIZE) window.removeFirst()
        if (window.size == WINDOW_SIZE) {
            val minV = window.min()
            val maxV = window.max()
            if (maxV - minV <= MAX_SPREAD_BPM) {
                val sustained = minV
                if (peakBpm == null || sustained > peakBpm!!) {
                    peakBpm = sustained
                }
            }
        }
        return peakBpm
    }
}
