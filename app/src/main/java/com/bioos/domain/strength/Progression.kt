package com.bioos.domain.strength

import com.bioos.domain.profile.Experience
import com.bioos.domain.nutrition.DayKeys
import java.util.Locale
import kotlin.math.roundToInt

/** Jedna zapisana seria robocza (RPE = 10 − RIR). */
data class LoggedSet(
    val weightKg: Float, val reps: Int, val rir: Int?,
    val role: SetRole = SetRole.UNKNOWN, val techniqueIssue: Boolean = false, val stopped: Boolean = false
) {
    val rpe: Int? get() = rir?.let { 10 - it }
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
    val rir: Int?,
    val role: SetRole = SetRole.UNKNOWN,
    val loadIdentity: String? = null,
    val techniqueIssue: Boolean = false,
    val stopped: Boolean = false
) {
    fun logged() = LoggedSet(weightKg, reps, rir, role, techniqueIssue, stopped)
}

object SessionGrouper {
    /** Grupuje serie jednego ćwiczenia w sesje, od najnowszej. */
    fun group(records: List<SetRecord>): List<SessionSets> =
        records.groupBy { it.sessionId }
            .map { (id, rs) -> SessionSets(id, rs.maxOf { it.timestampMs }, rs.sortedBy { it.timestampMs }.map { it.logged() }) }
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
    val stalledSessions: Int,
    val requiresSelection: Boolean = false,
    val previousKg: Float? = null,
    val stopped: Boolean = false,
    private val weakHoldReason: String? = null
) {
    /** Jedno źródło ciężaru w planie i w edytorze. Brak wartości wymaga wyboru. */
    fun displayedLoad(weak: Boolean, equipment: LoadOptions?): Float? {
        if (stopped || requiresSelection || !weightKg.isFinite() || weightKg !in 0f..SetEntry.MAX_WEIGHT_KG) return null
        if (equipment != null && weightKg !in equipment.levels) return null
        if (!weak || weightKg == 0f) return weightKg
        return LoadOptions.lighter(weightKg, 0.9f, equipment)?.takeIf { it <= (previousKg ?: weightKg) }
    }

    /** Keep safety and recovery reasons. A regular-day increase is not today's instruction. */
    fun displayedReason(weak: Boolean): String {
        if (!weak || weightKg <= 0f || requiresSelection) return reason
        val explanation = when (kind) {
            ProgressionKind.ADD_LOAD, ProgressionKind.ADD_REPS ->
                "Słabszy dzień. Progresja jest odłożona. Sprawdź lżejszy ciężar na dziś."
            ProgressionKind.START -> "Słabszy dzień. Sprawdź lżejszy ciężar początkowy."
            ProgressionKind.HOLD_HARD -> "Słabszy dzień. Ostatnie serie wymagały dużego wysiłku. Zostaw zapas co najmniej 2 powtórzeń."
            ProgressionKind.HOLD_FAILED -> "Słabszy dzień. Ostatnio zabrakło powtórzeń do dolnej granicy zakresu."
            ProgressionKind.DELOAD -> "Słabszy dzień w tygodniu odciążenia (deload). Objętość ok. 45%. Kończ serie z zapasem co najmniej 3 powtórzeń."
            ProgressionKind.HOLD -> weakHoldReason ?: return reason
        }
        // The last line is the instruction. Keep any context added by withHistoryAge.
        // An edited copy of the reason must never retain a stale, hidden notice.
        val context = reason.substringBeforeLast('\n', missingDelimiterValue = "")
        return if (context.isEmpty()) explanation else "$context\n$explanation"
    }

    /** History remains available for context but must never become an input under STOP. */
    fun stoppedHistory(): String? = weightKg.takeIf { stopped && LoadOptions.validLoad(it) }?.let {
        "Historia sprzed zatrzymania · ${StrengthFormat.kg(it).replace('.', ',')} kg"
    }

    fun selectionMessage(weak: Boolean): String =
        if (stopped) reason
        else if (weak && !requiresSelection && weightKg > 0f)
            "Brak lżejszego potwierdzonego ciężaru. Sprawdź sprzęt i wybierz obciążenie ręcznie."
        else "Wybierz obciążenie po sprawdzeniu sprzętu i gotowości."

    /** Explain how old the underlying session is without changing the progression rule. */
    fun withHistoryAge(history: List<SessionSets>, nowMs: Long): ProgressionDecision {
        val latest = history.asSequence().filter { it.sets.isNotEmpty() && it.timestampMs <= nowMs }
            .maxOfOrNull { it.timestampMs } ?: return this
        val days = DayKeys.daysBetween(DayKeys.of(latest), DayKeys.of(nowMs))
        if (days < 21) return this
        val notice = "Od ostatniej serii tego ćwiczenia minęło $days dni. Propozycja opiera się na wyniku sprzed przerwy."
        return copy(reason = "$notice\n${reason.substringAfterLast('\n')}")
    }
}

/** Parametry progresji ćwiczenia (z katalogu albo domyślne dla ćwiczenia własnego). */
data class ProgressionSpec(val repRange: RepRange, val loadStepKg: Float, val startWeightKg: Float, val equipment: LoadOptions? = null, val readiness: ReturnState = ReturnState.NORMAL) {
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
 * Zastępuje stare „RIR ≥ 3 → +2,5 kg”. Nie używa e1RM (to tylko do trendu siły).
 *
 * Dodatkowo: ewidentne serie rozgrzewkowe (RIR ≥ 4 i mniej powtórzeń niż dolna granica) nie są seriami roboczymi; celowo lżejsza sesja
 * („czuję się słabiej”, deload, wyraźnie lżejszy ciężar bez porażki) nie zmienia bazy ciężaru; początkujący z dużym zapasem dostaje podwójny krok.
 */
object DoubleProgression {
    /** Maksymalne RPE serii, przy którym wolno dokładać ciężar / powtórzenia. */
    const val MAX_RPE_FOR_PROGRESS = 8

    /** Seria ≥ tyle × najcięższa z sesji to seria robocza (rozgrzewki odpadają). */
    private const val WORKING_FRACTION = 0.9f

    /** Seria z co najmniej takim zapasem (RIR) i mniejszą liczbą powtórzeń niż dolna granica zakresu to rozgrzewka, nie seria robocza. */
    private const val WARMUP_MIN_RIR = 4

    /** Sesja z ciężarem ≤ tyle × ciężar poprzedniej (bez porażki) to celowo lżejsza sesja („czuję się słabiej” = −10%). */
    private const val LIGHT_LOAD_FRACTION = 0.95f

    /** Deload trzyma ciężar i kończy serie z zapasem ≥ 3 powt. — taka sesja z mniejszą liczbą powtórzeń też jest celowo lżejsza. */
    private const val DELOAD_MIN_RIR = 3

    /** Początkujący: podwójny krok ciężaru, gdy wszystkie serie robocze mają ≥ górna granica + tyle powtórzeń … */
    private const val BEGINNER_EXTRA_REPS = 3

    /** … przy RPE każdej serii najwyżej tyle (RIR ≥ 4). */
    private const val BEGINNER_MAX_RPE = 6

    const val STALL_NOTICE_AFTER = 3

    fun next(
        exercise: Exercise, history: List<SessionSets>, bodyWeightKg: Float, deload: Boolean = false, smallSteps: Boolean = false,
        experience: Experience = Experience.INTERMEDIATE
    ): ProgressionDecision = next(ProgressionSpec.of(exercise, bodyWeightKg, smallSteps), history, deload, experience)

    fun next(spec: ProgressionSpec, history: List<SessionSets>, deload: Boolean = false, experience: Experience = Experience.INTERMEDIATE): ProgressionDecision =
        evaluate(spec, history.filter { it.sets.isNotEmpty() }, deload, experience)

    private fun evaluate(
        spec: ProgressionSpec, history: List<SessionSets>, deload: Boolean, experience: Experience
    ): ProgressionDecision {
        val range = spec.repRange
        val usable = history.filter { workingSets(it, range).isNotEmpty() }
        val work = usable.firstOrNull()?.let { workingSets(it, range) }.orEmpty()
        val previous = work.maxOfOrNull { it.weightKg }
        val equipment = spec.equipment
        val fresh = history.firstOrNull()?.sets.orEmpty()
        val hold = when {
            spec.readiness != ReturnState.NORMAL -> spec.readiness.reason
            fresh.any { it.stopped } -> "Przerwano ostatni trening. Bez zwiększania obciążenia."
            (fresh + work).any { it.techniqueIssue } -> "Zgłoszono problem z techniką. Sprawdź serię przed progresją."
            previous != null && (!previous.isFinite() || previous !in 0f..SetEntry.MAX_WEIGHT_KG) ->
                "Sprawdź ciężar z poprzedniej sesji."
            equipment != null && (previous == null || previous !in equipment.levels) ->
                "Kalibracja sprzętu. Wybierz dostępny ciężar dla tego wariantu."
            history.isNotEmpty() && usable.firstOrNull() !== history.first() ->
                "Ostatnio brak serii roboczej. Zachowano bazę ostatniej pełnej sesji bez podbicia."
            work.any { it.rir == null } -> "Brak RIR w serii roboczej. Bez automatycznego zwiększenia."
            else -> null
        }
        if (hold != null) {
            val calibrated = previous?.takeIf { it.isFinite() && it in 0f..SetEntry.MAX_WEIGHT_KG &&
                (equipment == null || it in equipment.levels) }
            return ProgressionDecision(calibrated ?: 0f, work.minOfOrNull { it.reps }?.coerceIn(range.min, range.max)
                ?: range.min, range, ProgressionKind.HOLD, hold, 0, requiresSelection = calibrated == null || spec.readiness == ReturnState.STOP,
                stopped = spec.readiness == ReturnState.STOP)
        }
        val result = decide(spec, usable, deload, experience, allowLightReturn = true).copy(previousKg = previous)
        return if (work.any { it.role == SetRole.UNKNOWN })
            result.copy(reason = result.reason + " Starsze serie mają nieznaną rolę. Sprawdź bazę.") else result
    }

    /**
     * Jawna rola ma pierwszeństwo. Tylko dla starszych danych bez roli pomijamy oczywiste rozgrzewki (RIR ≥ 4 i powtórzeń mniej niż dolna granica; gdy zostałoby nic — wszystkie serie),
     * potem tylko serie z ciężarem ≥ 90% najcięższej.
     */
    fun workingSets(session: SessionSets, range: RepRange): List<LoggedSet> {
        val work = session.sets.filter { it.role == SetRole.WORK }
        if (work.isNotEmpty()) return work
        val legacy = session.sets.filter { it.role == SetRole.UNKNOWN }
        if (legacy.isEmpty()) return emptyList()
        val candidates = legacy.filterNot { (it.rir ?: -1) >= WARMUP_MIN_RIR && it.reps < range.min }.ifEmpty { legacy }
        val top = candidates.maxOf { it.weightKg }
        return candidates.filter { it.weightKg >= top * WORKING_FRACTION }
    }

    /**
     * Czy [last] była celowo lżejszą sesją względem [previous] (pola historii: ciężar, powtórzenia, RIR — sesja nie ma znacznika „lekka”):
     *  - wyraźnie lżejszy ciężar (≤ 95% poprzedniego, np. „czuję się słabiej” −10%) przy RPE ≤ 8, albo
     *  - ten sam ciężar, wszystkie serie z zapasem ≥ 3 powt. i mniej powtórzeń niż poprzednio (deload: ciężar bez zmian, krótsze serie).
     * Warunki: obie sesje bez porażki (każda seria robocza ≥ dolna granica). Lżejszy ciężar po porażce to nowa baza, nie celowa lekka sesja.
     * Ruch bez ciężaru (masa ciała) nie ma bazy ciężaru do ochrony.
     */
    fun isIntentionalLightSession(last: SessionSets, previous: SessionSets, range: RepRange): Boolean {
        val l = workingSets(last, range)
        val p = workingSets(previous, range)
        if (l.isEmpty() || p.isEmpty() || l.any { it.role != SetRole.UNKNOWN || it.rir == null }) return false
        val lTop = l.maxOf { it.weightKg }
        val pTop = p.maxOf { it.weightKg }
        if (pTop <= 0f) return false
        if (p.any { it.reps < range.min } || l.any { it.reps < range.min }) return false
        val lighterLoad = lTop <= pTop * LIGHT_LOAD_FRACTION && l.maxOf { requireNotNull(it.rpe) } <= MAX_RPE_FOR_PROGRESS
        val easierSameLoad = lTop == pTop && l.all { (it.rir ?: -1) >= DELOAD_MIN_RIR } && l.minOf { it.reps } < p.minOf { it.reps }
        return lighterLoad || easierSameLoad
    }

    /** Decyzja po celowo lżejszej sesji: baza = ostatnia pełna sesja; ciężar nie rośnie, dopóki nie będzie pełnej sesji na tym ciężarze. */
    private fun returnAfterLightSession(spec: ProgressionSpec, sessions: List<SessionSets>, experience: Experience): ProgressionDecision? {
        if (sessions.size < 2 || !isIntentionalLightSession(sessions[0], sessions[1], spec.repRange)) return null
        val range = spec.repRange
        val base = decide(spec, sessions.drop(1), deload = false, experience = experience, allowLightReturn = false)
        val baseWeight = workingSets(sessions[1], range).maxOf { it.weightKg }
        val (kind, target) = if (base.kind == ProgressionKind.ADD_LOAD) ProgressionKind.HOLD to range.max else base.kind to base.targetReps
        val stallNote = if (base.stalledSessions >= STALL_NOTICE_AFTER) " Brak postępu od ${base.stalledSessions} sesji — rozważ zamiennik (przycisk podmiany) lub krótki deload." else ""
        return ProgressionDecision(
            baseWeight, target, range, kind,
            "Ostatnia sesja (${describe(sessions[0], range)}) była celowo lżejsza — nie zmienia bazy ciężaru. " +
                "Powrót do ostatniej pełnej sesji (${describe(sessions[1], range)}): ${kg(baseWeight)} kg, cel: $target powt." +
                (if (base.kind == ProgressionKind.ADD_LOAD) " Zwiększenie ciężaru po pełnej sesji na ${kg(baseWeight)} kg." else "") + stallNote,
            base.stalledSessions,
            weakHoldReason = "Słabszy dzień. Ostatnia lżejsza sesja nie zmienia bazy z pełnego treningu."
        )
    }

    private fun describe(s: SessionSets, range: RepRange): String {
        val w = workingSets(s, range)
        val min = w.minOf { it.reps }
        return "${kg(w.maxOf { it.weightKg })} kg × $min${if (w.any { it.reps != min }) "+" else ""}"
    }

    private fun decide(spec: ProgressionSpec, sessions: List<SessionSets>, deload: Boolean, experience: Experience, allowLightReturn: Boolean): ProgressionDecision {
        val range = spec.repRange
        val last = sessions.firstOrNull()
        if (last == null) {
            val mid = (range.min + range.max) / 2
            val w = spec.startWeightKg.takeIf(LoadOptions::validLoad) ?: 0f
            val txt = if (w == 0f) "bez dodatkowego ciężaru (masa ciała)" else "${kg(w)} kg"
            return ProgressionDecision(
                w, mid, range, ProgressionKind.START,
                "Pierwsze podejście: konserwatywny ciężar startowy ($txt) i $mid powt. Po sesji ciężar zostanie dobrany na podstawie wyniku.",
                0
            )
        }

        if (!deload && allowLightReturn) returnAfterLightSession(spec, sessions, experience)?.let { return it }

        val working = workingSets(last, range)
        val topWeight = working.maxOf { it.weightKg }
        val minReps = working.minOf { it.reps }
        val maxRpe = working.mapNotNull { it.rpe }.maxOrNull() ?: return ProgressionDecision(
            topWeight, range.min, range, ProgressionKind.HOLD, "Brak danych RIR.", 0)
        val avgRpe = working.mapNotNull { it.rpe }.average()
        val reachedTop = working.all { it.reps >= range.max }
        val failed = working.any { it.reps < range.min }
        val stalled = stalledSessions(sessions, range)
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
                // początkujący z dużym zapasem (wszystkie serie ≥ górna granica + 3 powt. przy RPE ≤ 6): podwójny krok ciężaru
                val eligibleForDouble = experience == Experience.BEGINNER && minReps >= range.max + BEGINNER_EXTRA_REPS && maxRpe <= BEGINNER_MAX_RPE
                val equipment = spec.equipment
                val first = LoadOptions.addStep(topWeight, spec.loadStepKg)
                val newW = if (equipment == null) {
                    if (eligibleForDouble && first != null) LoadOptions.addStep(first, spec.loadStepKg) ?: first else first
                } else equipment.increase(topWeight, spec.loadStepKg, eligibleForDouble)
                if (newW == null) return ProgressionDecision(
                    topWeight, range.max, range, ProgressionKind.HOLD,
                    "Brak potwierdzonego kroku w limicie sprzętu i edytora. Sprawdź dostępne ciężary lub mikrokrok. Ciężar bez zmian.", stalled,
                weakHoldReason = "Słabszy dzień. Brak potwierdzonego kroku do zwiększenia ciężaru na tym sprzęcie."
                )
                val step = newW - topWeight
                val bigReserve = eligibleForDouble && step > (equipment?.stepKg ?: spec.loadStepKg) * 1.5f
                ProgressionDecision(
                    newW, range.min, range, ProgressionKind.ADD_LOAD,
                    if (bigReserve) "Początkujący z dużym zapasem: wszystkie serie ≥ ${range.max + BEGINNER_EXTRA_REPS} powt. przy RPE ≤ $BEGINNER_MAX_RPE (ostatnio $lastTxt) → " +
                        "podwójny krok +${kg(step)} kg = ${kg(newW)} kg, powrót do ${range.min} powt."
                    else "Wszystkie serie na górnej granicy ${range.max} powt. przy RPE ≤ $MAX_RPE_FOR_PROGRESS (ostatnio $lastTxt) → +${kg(step)} kg = ${kg(newW)} kg, powrót do ${range.min} powt.",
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
                stalled, weakHoldReason = "Słabszy dzień. Ostatni wysiłek był wysoki. Zadbaj o zapas powtórzeń."
            )
        }
    }

    /** Wynik najlepszej serii sesji (do wykrywania stagnacji; dla ruchu z masą ciała liczą się powtórzenia). */
    fun bestScore(session: SessionSets): Float = session.sets.maxOf { if (it.weightKg > 0f) it.weightKg * it.reps else it.reps.toFloat() }

    /** Ile ostatnich sesji z rzędu nie poprawiło wyniku względem poprzedniej (0 = ostatnia sesja była postępem). Bez zakresu powtórzeń: wynik najlepszej serii. */
    fun stalledSessions(sessions: List<SessionSets>): Int {
        var count = 0
        for (i in 0 until sessions.size - 1) {
            if (bestScore(sessions[i]) <= bestScore(sessions[i + 1])) count++ else break
        }
        return count
    }

    /**
     * Stagnacja z regułą postępu wspólną z [StrengthTrend] i [FatigueDetector] (serie robocze, bez rozgrzewek): udany krok ciężaru
     * (60 × 12 → 62,5 × 8 w zakresie) zeruje licznik, mimo że ciężar × powtórzenia spadł.
     */
    fun stalledSessions(sessions: List<SessionSets>, range: RepRange): Int {
        var count = 0
        val comparable = sessions.filter { workingSets(it, range).isNotEmpty() }
        for (i in 0 until comparable.size - 1) {
            if (isProgress(comparable[i], comparable[i + 1], range)) break else count++
        }
        return count
    }

    /**
     * Czy [current] to postęp względem [previous]: wyższy ciężar roboczy, a wszystkie serie robocze na nim mają co najmniej dolną granicę powtórzeń
     * (udany krok progresji); inaczej lepsze e1RM (Epley) najlepszej serii roboczej; ruch z masą ciała — więcej powtórzeń.
     */
    fun isProgress(current: SessionSets, previous: SessionSets, range: RepRange): Boolean {
        val c = workingSets(current, range)
        val p = workingSets(previous, range)
        if (c.isEmpty() || p.isEmpty()) return false
        val cTop = c.maxOf { it.weightKg }
        val pTop = p.maxOf { it.weightKg }
        if (cTop > pTop && c.filter { it.weightKg == cTop }.minOf { it.reps } >= range.min) return true
        if (cTop <= 0f && pTop <= 0f) return c.maxOf { it.reps } > p.maxOf { it.reps }
        fun best(sets: List<LoggedSet>) = sets.maxOf { if (it.weightKg > 0f) E1rm.epley(it.weightKg, it.reps) else it.reps.toFloat() }
        return best(c) > best(p)
    }

    /** „Czuję się słabiej”: −10% ciężaru na dziś, zaokrąglone do 0,5 kg (bez ruszania zapisanej rekomendacji). */
    fun feelWeakWeight(weightKg: Float, factor: Float = 0.9f): Float =
        LoadOptions.lighter(weightKg, factor, null) ?: weightKg.takeIf(LoadOptions::validLoad) ?: 0f

    private fun kg(v: Float): String = if (v == v.toInt().toFloat()) v.toInt().toString() else String.format(Locale.US, "%.2f", v).trimEnd('0')
    private fun fmt1(v: Double): String = String.format(Locale("pl", "PL"), "%.1f", v)
}

fun roundToStep(value: Float, step: Float): Float = (value / step).roundToInt() * step

/** e1RM — WYŁĄCZNIE do trendu siły (wykresy, [StrengthTrend], [FatigueDetector]), nigdy do dobierania ciężaru (CLAUDE.md). */
object E1rm {
    fun epley(weightKg: Float, reps: Int): Float = if (reps <= 1) weightKg else weightKg * (1f + reps / 30f)
    fun brzycki(weightKg: Float, reps: Int): Float = if (reps <= 1) weightKg else if (reps >= 37) weightKg else weightKg * 36f / (37f - reps)
}
