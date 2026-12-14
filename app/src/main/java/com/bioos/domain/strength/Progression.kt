package com.bioos.domain.strength

import java.util.Locale
import kotlin.math.roundToInt

/** Jedna zapisana seria robocza (RPE = 10 − RIR). */
data class LoggedSet(val weightKg: Float, val reps: Int, val rir: Int) {
    val rpe: Int get() = 10 - rir
}

/** Serie z jednej sesji dla jednego ćwiczenia. Listy historii są zawsze od NAJNOWSZEJ sesji. */
data class SessionSets(val sessionId: Long, val timestampMs: Long, val sets: List<LoggedSet>)

/** Surowa seria z bazy (dla dowolnego ćwiczenia) — wejście do grupowania w sesje i do detektora przemęczenia. */
data class SetRecord(
    val exerciseKey: String,
    val sessionId: Long,
    val timestampMs: Long,
    val weightKg: Float,
    val reps: Int,
    val rir: Int
)

object SessionGrouper {
    /** Grupuje serie jednego ćwiczenia w sesje, od najnowszej. */
    fun group(records: List<SetRecord>): List<SessionSets> =
        records.groupBy { it.sessionId }
            .map { (id, rs) -> SessionSets(id, rs.maxOf { it.timestampMs }, rs.sortedBy { it.timestampMs }.map { LoggedSet(it.weightKg, it.reps, it.rir) }) }
            .sortedByDescending { it.timestampMs }
}

enum class ProgressionKind { START, ADD_LOAD, ADD_REPS, HOLD, HOLD_HARD, HOLD_FAILED, DELOAD }

/** Rekomendacja na następną sesję + uzasadnienie „dlaczego ten ciężar” (po polsku, z liczbami). */
data class ProgressionDecision(
    val weightKg: Float,
    val targetReps: Int,
    val repRange: RepRange,
    val kind: ProgressionKind,
    val reason: String,
    /** Ile ostatnich sesji z rzędu nie przyniosło poprawy najlepszej serii (sygnał stagnacji). */
    val stalledSessions: Int
)

/** Parametry progresji ćwiczenia (z katalogu albo domyślne dla ćwiczenia własnego). */
data class ProgressionSpec(val repRange: RepRange, val loadStepKg: Float, val startWeightKg: Float) {
    companion object {
        fun of(e: Exercise, bodyWeightKg: Float, smallSteps: Boolean = false) =
            ProgressionSpec(e.repRange, e.loadStep(smallSteps), startWeight(e.startBodyweightFraction, bodyWeightKg))

        /** Ćwiczenie własne: bez katalogu nie znamy ciężaru startowego (0 = użytkownik wpisuje sam). */
        val CUSTOM = ProgressionSpec(RepRange(6, 12), 2.5f, 0f)

        fun startWeight(fraction: Float, bodyWeightKg: Float): Float =
            if (fraction <= 0f) 0f else roundToStep(fraction * bodyWeightKg, 2.5f).coerceAtLeast(2.5f)
    }
}

/**
 * Double progression: najpierw dobijasz górną granicę powtórzeń (przy RPE ≤ 8), dopiero potem rośnie ciężar
 * (+2,5 kg ćwiczenia górne, +5 kg dolne) i wracasz do dolnej granicy. Przy niepowodzeniu ciężar zostaje.
 * Zastępuje stare „RIR ≥ 3 → +2,5 kg”. Nie używa e1RM (to tylko do wykresów).
 */
object DoubleProgression {
    /** Maksymalne RPE serii, przy którym wolno dokładać ciężar / powtórzenia. */
    const val MAX_RPE_FOR_PROGRESS = 8

    /** Seria ≥ tyle × najcięższa z sesji to seria robocza (rozgrzewki odpadają). */
    private const val WORKING_FRACTION = 0.9f

    const val STALL_NOTICE_AFTER = 3

    fun next(exercise: Exercise, history: List<SessionSets>, bodyWeightKg: Float, deload: Boolean = false, smallSteps: Boolean = false): ProgressionDecision =
        next(ProgressionSpec.of(exercise, bodyWeightKg, smallSteps), history, deload)

    fun next(spec: ProgressionSpec, history: List<SessionSets>, deload: Boolean = false): ProgressionDecision {
        val range = spec.repRange
        val last = history.firstOrNull { it.sets.isNotEmpty() }
        if (last == null) {
            val mid = (range.min + range.max) / 2
            val w = spec.startWeightKg
            val txt = if (w == 0f) "bez dodatkowego ciężaru (masa ciała)" else "${kg(w)} kg"
            return ProgressionDecision(
                w, mid, range, ProgressionKind.START,
                "Pierwsze podejście: konserwatywny ciężar startowy ($txt) i $mid powt. Po sesji ciężar zostanie dobrany na podstawie wyniku.",
                0
            )
        }

        val sessions = history.filter { it.sets.isNotEmpty() }
        val topWeight = last.sets.maxOf { it.weightKg }
        val working = last.sets.filter { it.weightKg >= topWeight * WORKING_FRACTION }
        val minReps = working.minOf { it.reps }
        val maxRpe = working.maxOf { it.rpe }
        val avgRpe = working.map { it.rpe }.average()
        val reachedTop = working.all { it.reps >= range.max }
        val failed = working.any { it.reps < range.min }
        val stalled = stalledSessions(sessions)
        val stallNote = if (stalled >= STALL_NOTICE_AFTER) " Brak postępu od $stalled sesji — rozważ zamiennik (przycisk podmiany) lub krótki deload." else ""
        val lastTxt = "${kg(topWeight)} kg × $minReps${if (working.any { it.reps != minReps }) "+" else ""}"

        if (deload) {
            return ProgressionDecision(
                topWeight, minReps.coerceIn(range.min, range.max), range, ProgressionKind.DELOAD,
                "Tydzień deload: ciężar bez zmian ($lastTxt), objętość ok. 45%. Kończ serie z zapasem ≥ 3 powt.",
                stalled
            )
        }

        return when {
            failed -> ProgressionDecision(
                topWeight, range.min, range, ProgressionKind.HOLD_FAILED,
                "Ostatnio $lastTxt — poniżej dolnej granicy ${range.min} powt. Ciężar bez zmian (${kg(topWeight)} kg), cel: ${range.min} powt.$stallNote",
                stalled
            )
            reachedTop && maxRpe <= MAX_RPE_FOR_PROGRESS -> {
                val newW = topWeight + spec.loadStepKg
                ProgressionDecision(
                    newW, range.min, range, ProgressionKind.ADD_LOAD,
                    "Wszystkie serie na górnej granicy ${range.max} powt. przy RPE ≤ $MAX_RPE_FOR_PROGRESS (ostatnio $lastTxt) → +${kg(spec.loadStepKg)} kg = ${kg(newW)} kg, powrót do ${range.min} powt.",
                    stalled
                )
            }
            reachedTop -> ProgressionDecision(
                topWeight, range.max, range, ProgressionKind.HOLD_HARD,
                "Górna granica ${range.max} powt. osiągnięta, ale RPE $maxRpe > $MAX_RPE_FOR_PROGRESS — ciężar bez zmian (${kg(topWeight)} kg). Powtórzenie z zapasem ≥ 2 powt. pozwoli zwiększyć obciążenie.$stallNote",
                stalled
            )
            avgRpe <= MAX_RPE_FOR_PROGRESS -> {
                val target = (minReps + 1).coerceAtMost(range.max)
                ProgressionDecision(
                    topWeight, target, range, ProgressionKind.ADD_REPS,
                    "Ostatnio $lastTxt przy RPE ${fmt1(avgRpe)} → ten sam ciężar ${kg(topWeight)} kg, cel: $target powt. (do ${range.max}, potem zwiększenie ciężaru).$stallNote",
                    stalled
                )
            }
            else -> ProgressionDecision(
                topWeight, minReps.coerceIn(range.min, range.max), range, ProgressionKind.HOLD,
                "Ostatnio $lastTxt przy RPE ${fmt1(avgRpe)} (> $MAX_RPE_FOR_PROGRESS) — powtórzenie ${kg(topWeight)} kg × ${minReps.coerceIn(range.min, range.max)} z większym zapasem przed zwiększeniem liczby powtórzeń.$stallNote",
                stalled
            )
        }
    }

    /** Wynik najlepszej serii sesji (do wykrywania stagnacji; dla ruchu z masą ciała liczą się powtórzenia). */
    fun bestScore(session: SessionSets): Float = session.sets.maxOf { if (it.weightKg > 0f) it.weightKg * it.reps else it.reps.toFloat() }

    /** Ile ostatnich sesji z rzędu nie poprawiło wyniku względem poprzedniej (0 = ostatnia sesja była postępem). */
    fun stalledSessions(sessions: List<SessionSets>): Int {
        var count = 0
        for (i in 0 until sessions.size - 1) {
            if (bestScore(sessions[i]) <= bestScore(sessions[i + 1])) count++ else break
        }
        return count
    }

    /** „Czuję się słabiej”: −10% ciężaru na dziś, zaokrąglone do 0,5 kg (bez ruszania zapisanej rekomendacji). */
    fun feelWeakWeight(weightKg: Float, factor: Float = 0.9f): Float = roundToStep(weightKg * factor, 0.5f)

    private fun kg(v: Float): String = if (v == v.toInt().toFloat()) v.toInt().toString() else String.format(Locale.US, "%.2f", v).trimEnd('0')
    private fun fmt1(v: Double): String = String.format(Locale("pl", "PL"), "%.1f", v)
}

fun roundToStep(value: Float, step: Float): Float = (value / step).roundToInt() * step

/** e1RM — WYŁĄCZNIE do wykresów trendu, nigdy do dobierania ciężaru (CLAUDE.md). */
object E1rm {
    fun epley(weightKg: Float, reps: Int): Float = if (reps <= 1) weightKg else weightKg * (1f + reps / 30f)
    fun brzycki(weightKg: Float, reps: Int): Float = if (reps <= 1) weightKg else if (reps >= 37) weightKg else weightKg * 36f / (37f - reps)
}
