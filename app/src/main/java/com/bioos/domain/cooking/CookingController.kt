package com.bioos.domain.cooking

import com.bioos.domain.dishes.IngredientRef
import com.bioos.domain.dishes.RecipeScaling
import com.bioos.domain.dishes.RecipeSnapshot

/**
 * Polecenia trybu gotowania. Ekran woła je przyciskami; później TO SAMO wywoła sterowanie głosem („następny krok”, „powtórz”, „ustaw minutnik na 10 minut”) —
 * dlatego logika jest czysta (bez Androida) i zwraca tekst do przeczytania ([CookingEvent.speech]).
 */
sealed class CookingCommand {
    object Next : CookingCommand()
    object Previous : CookingCommand()
    object Repeat : CookingCommand()
    data class GoTo(val step: Int) : CookingCommand()
    data class ScalePortions(val portions: Int) : CookingCommand()
    data class StartTimer(val minutes: Double, val stepNumber: Int? = null) : CookingCommand()
    data class CancelTimer(val id: Int) : CookingCommand()
}

/** Wynik polecenia: [speech] = krótki tekst (ekran albo lektor), [ok] = false przy odrzuceniu (np. koniec kroków). */
data class CookingEvent(val ok: Boolean, val speech: String)

data class CookingTimer(val id: Int, val label: String, val stepNumber: Int?, val startedAtMs: Long, val durationMs: Long) {
    fun remainingMs(nowMs: Long): Long = (startedAtMs + durationMs - nowMs).coerceAtLeast(0L)
    fun isDone(nowMs: Long): Boolean = remainingMs(nowMs) == 0L
}

/** Opis czasu minutnika z dokładnością do sekundy (ten sam tekst na ekranie i dla lektora): 30 s, 2 min 30 s, 1 godz. 30 min. */
object TimerFormat {
    fun describe(durationMs: Long): String {
        val total = Math.round(durationMs / 1000.0)
        val h = total / 3600; val m = (total % 3600) / 60; val s = total % 60
        val parts = buildList {
            if (h > 0) add("$h godz.")
            if (m > 0) add("$m min")
            if (s > 0 || isEmpty()) add("$s s")
        }
        return parts.joinToString(" ")
    }

    fun describeMinutes(minutes: Double): String = describe(Math.round(minutes * 60_000))
}

/** Minuty zapisane w tekście kroku („gotuj 15 minut”, „smaż 2–3 min”, „godzinę”, „30 sekund”) → podpowiedź minutnika. Bierze GÓRNĄ wartość przedziału. */
object TimerHints {
    fun minutesIn(step: String) = CookingDuration.minutes(step, command = false)
}

/**
 * Stan i logika trybu gotowania: krok po kroku (wstecz/dalej), skalowanie porcji w locie (tylko do wyświetlania — przepis się nie zmienia) i lokalne minutniki.
 * Zegar jest wstrzykiwany (testy); powiadomienie o końcu minutnika planuje warstwa Androida.
 */
class CookingController(private val recipe: RecipeSnapshot, private val clock: () -> Long = System::currentTimeMillis) {
    var stepIndex: Int = 0
        private set
    var portions: Int? = recipe.portions
        private set
    // The recipe owns the view even when a voice connection is replaced.
    internal var showingIngredients = recipe.ingredients.isNotEmpty()
        private set
    internal var startedCooking = !showingIngredients
        private set

    // A round trip to the same step is still a change. Consecutive voice commands
    // can remain queued together, but a touch invalidates the old voice queue.
    @Volatile internal var manualRevision = Any()
        private set
    internal var viewRevision = manualRevision
        private set

    private fun viewChanged(manual: Boolean) {
        viewRevision = Any()
        if (manual) manualRevision = viewRevision
    }

    internal fun showIngredients(show: Boolean, manual: Boolean = true) {
        if (showingIngredients == show) return
        showingIngredients = show
        if (!show) startedCooking = true
        viewChanged(manual)
    }

    // Only the UI writes. Publish a fresh list on every change so that a capture
    // callback can safely observe one revision, even if the UI thread is busy.
    @Volatile private var timersList: List<CookingTimer> = emptyList()
    private var nextTimerId = 1

    internal fun restore(
        step: Int, servings: Int, clocks: List<CookingTimer>,
        ingredients: Boolean = showingIngredients, started: Boolean = startedCooking
    ) {
        val before = stepIndex
        val portionsBefore = portions
        val changedView = ingredients != showingIngredients || started != startedCooking
        showingIngredients = ingredients
        startedCooking = started || !ingredients
        stepIndex = step.takeIf { it in recipe.steps.indices } ?: 0
        if (recipe.portions != null && servings in 1..RecipeScaling.MAX_PORTIONS) portions = servings
        if (changedView || stepIndex != before || portions != portionsBefore) viewChanged(manual = true)
        timersList = clocks.distinctBy { it.id }.filter {
            it.id in 1 until Int.MAX_VALUE && it.durationMs in 1L..86_400_000L &&
                (it.stepNumber == null || it.stepNumber in 1..stepCount)
        }
        nextTimerId = (timersList.maxOfOrNull { it.id } ?: 0) + 1
    }

    val steps: List<String> get() = recipe.steps
    val stepCount: Int get() = recipe.steps.size
    val currentStep: String? get() = recipe.steps.getOrNull(stepIndex)
    val isFirst: Boolean get() = stepIndex <= 0
    val isLast: Boolean get() = stepIndex >= stepCount - 1
    val timers: List<CookingTimer> get() = timersList.toList()

    /** Składniki z gramaturami dla wybranej liczby porcji (bez zmiany przepisu). */
    fun ingredients(): List<IngredientRef> {
        val p = portions ?: return recipe.ingredients
        return RecipeScaling.scale(recipe, p)?.ingredients ?: recipe.ingredients
    }

    /** Krótki tekst listy składników do przeczytania przez lektora (TTS). */
    fun ingredientsSpeech(): String {
        val list = ingredients()
        if (list.isEmpty()) return "Ten przepis nie ma zapisanych składników."
        val header = portions?.let { p -> "Składniki dla $p porcji: " } ?: "Składniki: "
        return header + list.joinToString(", ") { i ->
            val g = com.bioos.domain.format.PolishNumbers.trimmed(i.grams)
            "${i.name} $g gramów"
        } + "."
    }

    /** Podpowiedź minutnika dla bieżącego kroku (null = krok nie podaje czasu). */
    fun timerHint(): Double? = currentStep?.let { TimerHints.minutesIn(it) }

    fun handle(cmd: CookingCommand): CookingEvent = execute(cmd, manual = true)

    internal fun execute(cmd: CookingCommand, manual: Boolean): CookingEvent {
        val step = stepIndex
        val servings = portions
        val event = applyCommand(cmd)
        if (step != stepIndex || servings != portions) viewChanged(manual)
        return event
    }

    private fun applyCommand(cmd: CookingCommand): CookingEvent = when (cmd) {
        CookingCommand.Next -> if (stepCount == 0) CookingEvent(false, "Ten przepis nie ma kroków.") else if (isLast) CookingEvent(false, "To już ostatni krok.") else { stepIndex++; say() }
        CookingCommand.Previous -> if (isFirst) CookingEvent(false, "To pierwszy krok.") else { stepIndex--; say() }
        CookingCommand.Repeat -> if (stepCount == 0) CookingEvent(false, "Ten przepis nie ma kroków.") else say()
        is CookingCommand.GoTo -> if (cmd.step in 1..stepCount) { stepIndex = cmd.step - 1; say() } else CookingEvent(false, "Nie ma kroku ${cmd.step} (jest $stepCount).")
        is CookingCommand.ScalePortions -> scalePortions(cmd.portions)
        is CookingCommand.StartTimer -> startTimer(cmd)
        is CookingCommand.CancelTimer -> {
            val timer = timersList.find { it.id == cmd.id }
            if (timer == null) CookingEvent(false, "Nie ma takiego minutnika.")
            else {
                timersList -= timer
                CookingEvent(true, "Minutnik wyłączony.")
            }
        }
    }

    private fun say() = CookingEvent(true, "Krok ${stepIndex + 1} z $stepCount: ${currentStep.orEmpty()}")

    private fun scalePortions(n: Int): CookingEvent {
        if (recipe.portions == null) return CookingEvent(false, "Przepis nie ma liczby porcji — nie da się go przeliczyć.")
        if (n !in 1..RecipeScaling.MAX_PORTIONS) return CookingEvent(false, "Liczba porcji: od 1 do ${RecipeScaling.MAX_PORTIONS}.")
        portions = n
        return CookingEvent(true, "Przeliczono składniki na $n ${if (n == 1) "porcję" else "porcji"}.")
    }

    private fun startTimer(c: CookingCommand.StartTimer): CookingEvent {
        if (!c.minutes.isFinite() || c.minutes <= 0.0) return CookingEvent(false, "Czas minutnika: od chwili do 24 godzin.")
        if (c.minutes > MAX_TIMER_MINUTES) return CookingEvent(false,
            "Minutnik działa najwyżej 24 godziny — podano ${TimerFormat.describeMinutes(c.minutes)}. Nie ustawiono minutnika.")
        val step = c.stepNumber ?: (stepIndex + 1).takeIf { stepCount > 0 }
        val label = step?.let { "Krok $it" } ?: "Minutnik"
        val t = CookingTimer(nextTimerId++, label, step, clock(), Math.round(c.minutes * 60_000))
        timersList += t
        // opis z czasu trwania (z sekundami): 0,5 min = „30 s”, a nie „1 min”
        return CookingEvent(true, "Minutnik: ${TimerFormat.describe(t.durationMs)} ($label).")
    }

    companion object {
        const val MAX_TIMER_MINUTES = 24 * 60.0
    }

    // A restore or an add/remove pair can put the same ID back on top.
    internal class TimerTarget(val id: Int, private val revision: List<CookingTimer>) {
        fun matches(current: List<CookingTimer>) = current === revision
    }

    internal fun voiceTimerTarget(): TimerTarget? {
        val snapshot = timersList
        val last = snapshot.lastOrNull()?.takeUnless { it.isDone(clock()) } ?: return null
        return TimerTarget(last.id, snapshot)
    }

    internal fun resolveVoiceTimer(target: TimerTarget?): CookingTimer? {
        val snapshot = timersList
        if (target == null || !target.matches(snapshot)) return null
        return cancellationTarget(target.id, snapshot)
    }

    internal fun cancellationTarget(id: Int?): CookingTimer? = cancellationTarget(id, timersList)

    private fun cancellationTarget(id: Int?, snapshot: List<CookingTimer>): CookingTimer? =
        snapshot.lastOrNull()?.takeIf { it.id == id && !it.isDone(clock()) }

    internal fun timerChoiceMessage(controlsLocked: Boolean = false): String {
        val now = clock()
        val count = timersList.count { !it.isDone(now) }
        if (count == 0) return "Nie ma aktywnych minutników."
        val prompt = if (count == 1) "Minutnik nadal działa." else "Który minutnik wyłączyć?"
        val first = if (controlsLocked) "Najpierw dotknij „Odblokuj przyciski”, potem" else "Dotknij"
        return "$prompt $first „Wyłącz” przy wybranym minutniku."
    }

    /** Minutniki, które właśnie się skończyły (zwracane raz). */
    fun collectFinished(): List<CookingTimer> {
        val now = clock()
        val done = timersList.filter { it.isDone(now) }
        if (done.isNotEmpty()) timersList = timersList.filterNot { it.isDone(now) }
        return done
    }
}
