package com.bioos.domain.products

import org.json.JSONObject
import java.util.Locale

/**
 * Ewaluacja odczytu etykiet na własnych zdjęciach (poza repozytorium): porównanie scalonego odczytu z wartościami oczekiwanymi, skuteczność per pole.
 * Czysty kod — uruchamia go [com.bioos.data.products.LabelEvalRunner] na telefonie (OCR wymaga Androida), a testy JVM sprawdzają samo liczenie.
 */
object LabelEval {
    enum class Status { OK, WRONG, MISSING }
    data class FieldScore(val field: LabelField, val expected: Double, val got: Double?, val status: Status)

    /** Klucze w expected.json = nazwy pól małymi literami: kcal, protein, fat, saturated, carbs, sugars, fiber, sodium, potassium, vitamin_d… */
    fun parseExpected(json: String): Map<LabelField, Double> {
        val o = runCatching { JSONObject(json) }.getOrNull() ?: return emptyMap()
        val out = LinkedHashMap<LabelField, Double>()
        for (f in LabelField.values()) {
            val key = f.name.lowercase(Locale.ROOT)
            if (o.has(key) && !o.isNull(key)) o.optDouble(key, Double.NaN).takeIf { it.isFinite() }?.let { out[f] = it }
        }
        return out
    }

    /** OK = wartość zgodna z oczekiwaną w tolerancji odczytu ([LabelField.agreeAbs] albo [LabelParams.AGREE_REL]); WRONG = inna liczba; MISSING = nic nie odczytano. */
    fun score(expected: Map<LabelField, Double>, merged: MergedLabel): List<FieldScore> = expected.map { (f, exp) ->
        val got = merged.values[f]?.value
        val status = when {
            got == null -> Status.MISSING
            kotlin.math.abs(got - exp) <= maxOf(f.agreeAbs, LabelParams.AGREE_REL * maxOf(kotlin.math.abs(got), kotlin.math.abs(exp))) -> Status.OK
            else -> Status.WRONG
        }
        FieldScore(f, exp, got, status)
    }

    data class Tally(val ok: Int, val wrong: Int, val missing: Int) {
        val total: Int get() = ok + wrong + missing
        val rate: Double get() = if (total == 0) 0.0 else ok.toDouble() / total
    }

    fun summarize(all: List<List<FieldScore>>): Map<LabelField, Tally> =
        LabelField.values().mapNotNull { f ->
            val s = all.flatten().filter { it.field == f }
            if (s.isEmpty()) null else f to Tally(s.count { it.status == Status.OK }, s.count { it.status == Status.WRONG }, s.count { it.status == Status.MISSING })
        }.toMap()

    fun report(perProduct: Map<String, List<FieldScore>>, notes: Map<String, String> = emptyMap()): String = buildString {
        appendLine("Ewaluacja odczytu etykiet (lokalny OCR + parser; bez AI)")
        appendLine("Produktów: ${perProduct.size}")
        appendLine()
        appendLine("Skuteczność per pole (OK / źle / brak, z ilu oczekiwań):")
        val sum = summarize(perProduct.values.toList())
        for ((f, t) in sum) appendLine(String.format(Locale.US, "  %-18s %3d%%   OK %d / źle %d / brak %d   (z %d)", f.label, Math.round(t.rate * 100), t.ok, t.wrong, t.missing, t.total))
        val all = sum.values
        val ok = all.sumOf { it.ok }; val tot = all.sumOf { it.total }
        appendLine(String.format(Locale.US, "RAZEM: %d%% (%d z %d pól)", if (tot == 0) 0 else Math.round(100.0 * ok / tot), ok, tot))
        appendLine()
        appendLine("Szczegóły:")
        for ((name, scores) in perProduct) {
            appendLine("- $name${notes[name]?.let { " [$it]" } ?: ""}")
            scores.filter { it.status != Status.OK }.forEach { appendLine("    ${it.field.label}: oczekiwano ${it.expected}, odczytano ${it.got ?: "—"} (${it.status})") }
        }
    }
}
