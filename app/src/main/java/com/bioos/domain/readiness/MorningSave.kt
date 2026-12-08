package com.bioos.domain.readiness

import com.bioos.domain.nutrition.WeightInput
import com.bioos.domain.nutrition.WeightInputResult
import kotlin.coroutines.cancellation.CancellationException

/** Kroki „Zapisz poranek” (2b), w kolejności zapisu. */
enum class MorningStep(val label: String) { WEIGHT("waga"), SLEEP("sen"), READINESS("gotowość") }

/** Wejście karty „Poranek”: pola tekstowe wagi i snu oraz gotowość 1–10 (null = nie wybrano). Puste pole = krok pominięty (niczego nie zgadujemy ani nie wstawiamy domyślnie). */
data class MorningInput(val weightText: String, val sleepText: String, val readiness: Int?)

sealed class MorningOutcome {
    /** Pole niepoprawne: NIC nie zapisano (żaden krok), [message] mówi, co poprawić. */
    data class Invalid(val message: String, val step: MorningStep) : MorningOutcome()

    /** Wszystkie pola puste. */
    object NothingToSave : MorningOutcome()

    /** Zapisy wykonane po kolei; [failed] = kroki, które się NIE udały (z powodem). Kolejne kroki są wykonywane mimo błędu poprzedniego (to niezależne zapisy). */
    data class Done(val saved: List<MorningStep>, val failed: List<Pair<MorningStep, String>>) : MorningOutcome() {
        val allOk: Boolean get() = failed.isEmpty()

        fun message(): String = when {
            failed.isEmpty() -> "Zapisano: ${saved.joinToString { it.label }}."
            saved.isEmpty() -> "Nic nie zapisano. Nie udało się: ${failed.joinToString("; ") { "${it.first.label} (${it.second})" }}."
            else -> "Zapisano: ${saved.joinToString { it.label }}. NIE zapisano: ${failed.joinToString("; ") { "${it.first.label} (${it.second})" }}."
        }
    }
}

/**
 * „Zapisz poranek” (2b): JEDEN przycisk wywołuje ISTNIEJĄCE zapisy po kolei — waga (`ProfileRepository.recordWeight` → `weight_log`, decyzja 12), sen i gotowość
 * (`ReadinessRepository.recordSubjective`, pominięte pole zachowuje dotychczasową wartość). Bez nowego serwisu i modelu danych: porty zwracają null = zapisano albo komunikat błędu.
 * Najpierw walidacja WSZYSTKICH wypełnionych pól (jedno niepoprawne = nic nie jest zapisywane), potem zapisy w kolejności waga → sen → gotowość; wyjątek kroku = ten krok „nie zapisano” z powodem.
 */
class MorningSaver(
    private val saveWeight: suspend (Float) -> String?,
    private val saveSleep: suspend (Double) -> String?,
    private val saveReadiness: suspend (Int) -> String?
) {
    suspend fun save(input: MorningInput): MorningOutcome {
        var weight: Float? = null
        if (input.weightText.isNotBlank()) when (val w = WeightInput.parse(input.weightText)) {
            is WeightInputResult.Invalid -> return MorningOutcome.Invalid(w.message, MorningStep.WEIGHT)
            is WeightInputResult.Ok -> weight = w.kg
        }
        var sleep: Double? = null
        if (input.sleepText.isNotBlank()) {
            val s = input.sleepText.trim().replace(',', '.').toDoubleOrNull()
            if (s == null || !(s >= 0.0 && s <= 16.0)) return MorningOutcome.Invalid("Sen: podaj liczbę godzin od 0 do 16.", MorningStep.SLEEP)
            sleep = s
        }
        val readiness = input.readiness
        if (readiness != null && readiness !in 1..10) return MorningOutcome.Invalid("Gotowość: podaj liczbę od 1 do 10.", MorningStep.READINESS)
        if (weight == null && sleep == null && readiness == null) return MorningOutcome.NothingToSave

        val saved = mutableListOf<MorningStep>(); val failed = mutableListOf<Pair<MorningStep, String>>()
        suspend fun step(s: MorningStep, run: suspend () -> String?) {
            val err = try { run() } catch (e: CancellationException) { throw e } catch (e: Exception) { "Nie udało się zapisać: ${e.message ?: e::class.java.simpleName}" }
            if (err == null) saved += s else failed += s to err
        }
        if (weight != null) step(MorningStep.WEIGHT) { saveWeight(weight) }
        if (sleep != null) step(MorningStep.SLEEP) { saveSleep(sleep) }
        if (readiness != null) step(MorningStep.READINESS) { saveReadiness(readiness) }
        return MorningOutcome.Done(saved, failed)
    }
}
