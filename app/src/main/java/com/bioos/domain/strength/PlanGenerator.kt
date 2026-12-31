package com.bioos.domain.strength

import com.bioos.domain.profile.Experience

enum class SplitType(val label: String) {
    FULL_BODY("Full Body"),
    UPPER_LOWER("Góra / Dół"),
    PUSH_PULL_LEGS("Push / Pull / Nogi + Góra / Dół")
}

/** Pozycja planu: ćwiczenie z katalogu (stałe ID) i grupa, której objętość realizuje. */
data class PlanItem(val exerciseId: String, val group: MuscleGroup)

data class PlanDay(val name: String, val items: List<PlanItem>)

/** Plan tygodnia: kolejne dni treningowe (rotacja), bez przypisania do dni tygodnia. */
data class TrainingPlan(val split: SplitType, val days: List<PlanDay>) {
    fun exercises(): List<PlanItem> = days.flatMap { it.items }
}

data class PlanInput(
    val strengthDays: Int,
    val tier: EquipmentTier,
    val blockedJoints: Set<Joint> = emptySet(),
    /** Terminy wykluczeń z profilu (alergie / „nie jem” / „nie lubię”) — pomijają ćwiczenia, których nazwa zawiera taki wyraz. */
    val excludedTerms: Set<String> = emptySet()
)

data class PlanResult(val plan: TrainingPlan?, val notes: List<String>)

/**
 * Generator planu tygodnia (czysta funkcja, deterministyczny). Split zależy od liczby dni siłowych z [com.bioos.domain.training.WeeklySplitCalculator]:
 * 2–3 dni: Full Body, 4: Góra/Dół, 5: Push/Pull/Nogi + Góra/Dół. W każdym wariancie każda grupa mięśniowa trafia na min. 2 różne dni.
 * Ćwiczenia wybiera z katalogu według sprzętu, ograniczeń stawów i wykluczeń; w tygodniu stara się nie powtarzać tego samego ćwiczenia.
 */
object PlanGenerator {

    private data class Slot(val group: MuscleGroup, val type: ExerciseType)
    private data class DayTemplate(val name: String, val slots: List<Slot>)

    private fun c(g: MuscleGroup) = Slot(g, ExerciseType.COMPOUND)
    private fun i(g: MuscleGroup) = Slot(g, ExerciseType.ISOLATION)

    private val fullBody2 = listOf(
        DayTemplate("Full Body A", listOf(c(MuscleGroup.QUADS), c(MuscleGroup.CHEST), c(MuscleGroup.BACK), c(MuscleGroup.HAMSTRINGS), c(MuscleGroup.GLUTES),
            c(MuscleGroup.SHOULDERS), i(MuscleGroup.BICEPS), i(MuscleGroup.TRICEPS), i(MuscleGroup.CALVES), i(MuscleGroup.ABS))),
        DayTemplate("Full Body B", listOf(c(MuscleGroup.QUADS), c(MuscleGroup.CHEST), c(MuscleGroup.BACK), c(MuscleGroup.HAMSTRINGS), c(MuscleGroup.GLUTES),
            c(MuscleGroup.SHOULDERS), i(MuscleGroup.BICEPS), i(MuscleGroup.TRICEPS), i(MuscleGroup.CALVES), i(MuscleGroup.ABS)))
    )

    private val fullBody3 = listOf(
        DayTemplate("Full Body A", listOf(c(MuscleGroup.QUADS), c(MuscleGroup.HAMSTRINGS), c(MuscleGroup.CHEST), c(MuscleGroup.BACK), c(MuscleGroup.SHOULDERS),
            i(MuscleGroup.BICEPS), i(MuscleGroup.CALVES))),
        DayTemplate("Full Body B", listOf(c(MuscleGroup.GLUTES), c(MuscleGroup.QUADS), c(MuscleGroup.CHEST), c(MuscleGroup.BACK), i(MuscleGroup.SHOULDERS),
            i(MuscleGroup.TRICEPS), i(MuscleGroup.ABS))),
        DayTemplate("Full Body C", listOf(c(MuscleGroup.HAMSTRINGS), c(MuscleGroup.GLUTES), c(MuscleGroup.CHEST), c(MuscleGroup.BACK), c(MuscleGroup.SHOULDERS),
            i(MuscleGroup.BICEPS), i(MuscleGroup.TRICEPS), i(MuscleGroup.CALVES), i(MuscleGroup.ABS)))
    )

    private val upper = listOf(c(MuscleGroup.CHEST), c(MuscleGroup.BACK), c(MuscleGroup.SHOULDERS), c(MuscleGroup.CHEST), c(MuscleGroup.BACK),
        i(MuscleGroup.SHOULDERS), i(MuscleGroup.BICEPS), i(MuscleGroup.TRICEPS))
    private val lower = listOf(c(MuscleGroup.QUADS), c(MuscleGroup.HAMSTRINGS), c(MuscleGroup.GLUTES), c(MuscleGroup.QUADS), i(MuscleGroup.CALVES), i(MuscleGroup.ABS))

    private val upperLower4 = listOf(
        DayTemplate("Góra A", upper), DayTemplate("Dół A", lower), DayTemplate("Góra B", upper), DayTemplate("Dół B", lower)
    )

    private val ppl5 = listOf(
        DayTemplate("Push", listOf(c(MuscleGroup.CHEST), c(MuscleGroup.CHEST), c(MuscleGroup.SHOULDERS), i(MuscleGroup.SHOULDERS), i(MuscleGroup.TRICEPS))),
        DayTemplate("Pull", listOf(c(MuscleGroup.BACK), c(MuscleGroup.BACK), i(MuscleGroup.SHOULDERS), i(MuscleGroup.BICEPS))),
        DayTemplate("Nogi", listOf(c(MuscleGroup.QUADS), c(MuscleGroup.HAMSTRINGS), c(MuscleGroup.GLUTES), i(MuscleGroup.CALVES), i(MuscleGroup.ABS))),
        DayTemplate("Góra", listOf(c(MuscleGroup.CHEST), c(MuscleGroup.BACK), c(MuscleGroup.SHOULDERS), i(MuscleGroup.BICEPS), i(MuscleGroup.TRICEPS))),
        DayTemplate("Dół", listOf(c(MuscleGroup.QUADS), c(MuscleGroup.HAMSTRINGS), c(MuscleGroup.GLUTES), i(MuscleGroup.CALVES), i(MuscleGroup.ABS)))
    )

    fun splitFor(strengthDays: Int): SplitType = when {
        strengthDays <= 3 -> SplitType.FULL_BODY
        strengthDays == 4 -> SplitType.UPPER_LOWER
        else -> SplitType.PUSH_PULL_LEGS
    }

    private fun templatesFor(strengthDays: Int): List<DayTemplate> = when {
        strengthDays <= 2 -> fullBody2
        strengthDays == 3 -> fullBody3
        strengthDays == 4 -> upperLower4
        else -> ppl5
    }

    fun generate(input: PlanInput): PlanResult {
        if (input.strengthDays < 2) {
            return PlanResult(null, listOf("Plan siłowy wymaga min. 2 dni siłowych w tygodniu (każda grupa mięśniowa min. 2x). Zwiększ priorytet siły lub liczbę dni w Profilu."))
        }
        val days = input.strengthDays.coerceAtMost(5)
        val pool = ExerciseCatalog.available(input.tier, input.blockedJoints).filterNot { excludedByTerms(it, input.excludedTerms) }
        val notes = mutableListOf<String>()
        if (input.blockedJoints.isNotEmpty()) {
            val removed = ExerciseCatalog.available(input.tier).count { it.jointStress.any { j -> j in input.blockedJoints } }
            notes += "Zgłoszone ograniczenia (${input.blockedJoints.joinToString { it.label }}): pomijam $removed ćwiczeń mocno obciążających ten obszar. " +
                "To tylko dobór ćwiczeń, nie diagnoza — przy bólu skonsultuj się z lekarzem lub fizjoterapeutą."
        }

        val weekUsed = mutableMapOf<MuscleGroup, MutableSet<String>>()
        val skipped = linkedSetOf<MuscleGroup>()
        val planDays = templatesFor(days).map { template ->
            val usedToday = mutableSetOf<String>()
            val items = mutableListOf<PlanItem>()
            for (slot in template.slots) {
                val candidates = pool.filter { it.group == slot.group && it.id !in usedToday }.sortedBy { if (it.type == slot.type) 0 else 1 }
                val used = weekUsed.getOrPut(slot.group) { mutableSetOf() }
                val pick = candidates.firstOrNull { it.id !in used && it.type == slot.type }
                    ?: candidates.firstOrNull { it.id !in used }
                    ?: candidates.firstOrNull()
                if (pick == null) {
                    // brak ćwiczenia: albo grupa całkiem wykluczona, albo w tym dniu wykorzystano już wszystkie jej ćwiczenia
                    if (pool.none { it.group == slot.group }) skipped += slot.group
                    continue
                }
                usedToday += pick.id
                used += pick.id
                items += PlanItem(pick.id, slot.group)
            }
            PlanDay(template.name, items)
        }
        skipped.forEach { notes += "Brak ćwiczeń dla grupy „${it.label}” przy Twoim sprzęcie i ograniczeniach — pominięto (ta grupa nie będzie trenowana 2x w tygodniu)." }

        return PlanResult(TrainingPlan(splitFor(days), planDays), notes)
    }

    /** Wyraz z wykluczeń (min. 4 znaki) pasuje do początku słowa w nazwie ćwiczenia; krótsze terminy ignorujemy (zbyt łatwo o fałszywe trafienia). */
    fun excludedByTerms(e: Exercise, terms: Set<String>): Boolean {
        if (terms.isEmpty()) return false
        val name = NameNorm.of(e.namePl)
        return terms.map { NameNorm.of(it) }.filter { it.length >= 4 }.any { term ->
            Regex("(^|[^\\p{L}])" + Regex.escape(term)).containsMatchIn(name)
        }
    }

    /** Podpis ustawień wpływających na plan — gdy się zmieni, UI podpowiada „wygeneruj plan od nowa” (bez nadpisywania edycji). */
    fun signature(input: PlanInput): String =
        listOf(
            input.strengthDays, input.tier.name, input.blockedJoints.map { it.name }.sorted().joinToString("+"),
            input.excludedTerms.map { NameNorm.of(it) }.sorted().joinToString("+")
        ).joinToString("|")
}

/** Edycja planu: zamiennik jednym tapnięciem. */
object PlanEditor {
    /**
     * Następny zamiennik dla pozycji: najpierw z listy zamienników ćwiczenia, potem dowolne inne z tej grupy; musi pasować do sprzętu,
     * ograniczeń i wykluczeń i nie może już być w tym dniu. null = brak zamiennika.
     */
    fun nextAlternative(plan: TrainingPlan, dayIndex: Int, position: Int, input: PlanInput): String? =
        alternatives(plan, dayIndex, position, input).firstOrNull()?.id

    fun alternatives(plan: TrainingPlan, dayIndex: Int, position: Int, input: PlanInput): List<Exercise> {
        val day = plan.days.getOrNull(dayIndex) ?: return emptyList()
        val item = day.items.getOrNull(position) ?: return emptyList()
        val current = ExerciseCatalog.get(item.exerciseId) ?: return emptyList()
        val inDay = day.items.map { it.exerciseId }.toSet()
        val ok = { e: Exercise ->
            e.id != current.id && e.id !in inDay && e.tier <= input.tier &&
                e.jointStress.none { it in input.blockedJoints } && !PlanGenerator.excludedByTerms(e, input.excludedTerms)
        }
        return (AtlasList.alternativesOf(current) + ExerciseCatalog.byGroup(current.group))
            .filter(ok).distinctBy { it.id }
    }

    fun swap(plan: TrainingPlan, dayIndex: Int, position: Int, newExerciseId: String): TrainingPlan {
        val day = plan.days[dayIndex]
        val items = day.items.toMutableList()
        items[position] = items[position].copy(exerciseId = newExerciseId)
        val days = plan.days.toMutableList()
        days[dayIndex] = day.copy(items = items)
        return plan.copy(days = days)
    }
}

/** Klucz pozycji planu (dzień + miejsce w dniu). */
data class ItemKey(val dayIndex: Int, val position: Int)

object PlanSets {
    /**
     * Serie na pozycję w danym tygodniu bloku: tygodniowy cel grupy ([VolumePlanner.weeklySets]) rozkładany na jej wystąpienia w planie
     * (każde min. 1 seria). Zmiana tygodnia (narastanie / deload) zmienia serie, nie strukturę planu.
     */
    fun forWeek(
        plan: TrainingPlan, experience: Experience, strengthPriority: Int, week: WeekInfo,
        extraSets: Map<MuscleGroup, Int> = emptyMap()
    ): Map<ItemKey, Int> {
        val byGroup = linkedMapOf<MuscleGroup, MutableList<ItemKey>>()
        plan.days.forEachIndexed { d, day -> day.items.forEachIndexed { p, item -> byGroup.getOrPut(item.group) { mutableListOf() }.add(ItemKey(d, p)) } }
        val out = linkedMapOf<ItemKey, Int>()
        for ((group, keys) in byGroup) {
            val base = VolumePlanner.weeklySets(group, experience, strengthPriority, week)
            val keysByDay = keys.groupBy { it.dayIndex }
            val maxBySessionCap = keysByDay.size.coerceAtLeast(1) * VolumeRanges.MAX_SETS_PER_GROUP_PER_SESSION
            // Dodatkowe serie z Tygodniowej Korekty dochodzą tylko w tygodniach narastania i nigdy ponad 20 serii/grupa/tydz. ani 10 serii/grupa/sesję.
            val extra = if (week.isDeload) 0 else (extraSets[group] ?: 0)
            val total = (base + extra).coerceAtMost(minOf(VolumeRanges.ABSOLUTE_MAX, maxBySessionCap)).coerceAtLeast(minOf(base, maxBySessionCap))
            val assigned = linkedMapOf<ItemKey, Int>()
            VolumePlanner.distribute(total, keys.size).forEachIndexed { idx, sets -> assigned[keys[idx]] = sets }

            // F2: jeśli w jednym dniu jest więcej ćwiczeń na tę samą grupę niż w innym (np. 2 ćwiczenia w dniu A i 1 w dniu B przy 16 seriach -> 6+5=11 w dniu A),
            // przenosimy nadmiar ponad 10 serii/sesję do dni, które mają jeszcze zapas (< 10 serii).
            val cap = VolumeRanges.MAX_SETS_PER_GROUP_PER_SESSION
            fun daySum(dayIdx: Int): Int = keysByDay[dayIdx].orEmpty().sumOf { assigned.getValue(it) }
            while (true) {
                val overDay = keysByDay.keys.firstOrNull { daySum(it) > cap } ?: break
                val fromKey = keysByDay.getValue(overDay)
                    .filter { assigned.getValue(it) > 1 }
                    .maxByOrNull { assigned.getValue(it) } ?: break
                assigned[fromKey] = assigned.getValue(fromKey) - 1
                val underDay = keysByDay.keys
                    .filter { it != overDay && daySum(it) < cap }
                    .minByOrNull { daySum(it) }
                if (underDay != null) {
                    val toKey = keysByDay.getValue(underDay).minByOrNull { assigned.getValue(it) }!!
                    assigned[toKey] = assigned.getValue(toKey) + 1
                }
            }
            out.putAll(assigned)
        }
        return out
    }
}

/** Ćwiczenie dnia z liczbą serii, rekomendacją ciężaru i uzasadnieniem. */
data class PlannedExercise(
    val position: Int,
    val ref: ExerciseRef,
    val group: MuscleGroup,
    val sets: Int,
    val decision: ProgressionDecision,
    val restSeconds: IntRange,
    val equipment: LoadOptions? = null
)

object WorkoutBuilder {
    /** Buduje trening dnia z planu: serie z objętości tygodnia, ciężar i powtórzenia z double progression na podstawie historii. */
    fun build(
        plan: TrainingPlan,
        dayIndex: Int,
        experience: Experience,
        strengthPriority: Int,
        week: WeekInfo,
        bodyWeightKg: Float,
        adjustments: List<VolumeAdjustment> = emptyList(),
        smallSteps: Boolean = false,
        recommendation: ((ExerciseRef) -> ProgressionDecision)? = null,
        history: (exerciseId: String) -> List<SessionSets>
    ): List<PlannedExercise> {
        val day = plan.days.getOrNull(dayIndex) ?: return emptyList()
        val sets = PlanSets.forWeek(plan, experience, strengthPriority, week, VolumeAdjustments.extraByGroup(adjustments))
        val built = day.items.mapIndexedNotNull { pos, item ->
            val ex = ExerciseCatalog.get(item.exerciseId) ?: return@mapIndexedNotNull null
            val decision = recommendation?.invoke(ExerciseRef.of(ex))
                ?: DoubleProgression.next(ex, history(ex.id), bodyWeightKg, deload = week.isDeload, smallSteps = smallSteps, experience = experience)
            PlannedExercise(pos, ExerciseRef.of(ex), item.group, sets[ItemKey(dayIndex, pos)] ?: 3, decision, ex.restSeconds)
        }
        // „Biceps na początek sesji” (z tygodniowej korekty): grupy z moveFirst idą na początek, reszta zachowuje kolejność.
        val first = adjustments.filter { it.moveFirst && it.extraSets > 0 }.map { it.group }.toSet()
        return if (first.isEmpty()) built else built.sortedBy { if (it.group in first) 0 else 1 }
    }
}

/** Dodatkowe serie tygodniowo dla grupy (z Tygodniowej Korekty) i ewentualnie „na początek sesji”. Zapisane w bazie, edytowalne. */
data class VolumeAdjustment(val group: MuscleGroup, val extraSets: Int, val moveFirst: Boolean)

object VolumeAdjustments {
    const val MAX_EXTRA_PER_GROUP = 4

    /** Dodaje [extra] serii do grupy (limit [MAX_EXTRA_PER_GROUP]); flaga moveFirst jest „lepka” (OR). */
    fun merge(existing: List<VolumeAdjustment>, group: MuscleGroup, extra: Int, moveFirst: Boolean): List<VolumeAdjustment> {
        val current = existing.firstOrNull { it.group == group }
        val updated = VolumeAdjustment(
            group,
            ((current?.extraSets ?: 0) + extra).coerceIn(0, MAX_EXTRA_PER_GROUP),
            (current?.moveFirst ?: false) || moveFirst
        )
        return existing.filter { it.group != group } + updated
    }

    fun extraByGroup(list: List<VolumeAdjustment>): Map<MuscleGroup, Int> = list.associate { it.group to it.extraSets }
}
