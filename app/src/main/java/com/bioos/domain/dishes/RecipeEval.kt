package com.bioos.domain.dishes

import org.json.JSONArray
import org.json.JSONObject

/**
 * Ocena importu przepisu na fiksturach (czysta funkcja, bez sieci): trafność i kompletność składników, składniki spoza tekstu,
 * poprawność ilości (g/ml/sztuki), rozpoznanie alternatyw i opcjonalnych, koszt (szacunek tokenów). Fikstury i klucze są poza repozytorium (tools/recipe-eval).
 */
object RecipeEval {
    data class ExpectedIngredient(val match: String, val grams: Double?, val ml: Double?, val pieces: Double?, val optional: Boolean?)
    data class Expected(
        val minSteps: Int, val ingredients: List<ExpectedIngredient>,
        /** Słowa, których NIE ma w tekście (np. „ciecier”) — trafienie = składnik spoza tekstu. */
        val forbidden: List<String>,
        /** Grupy alternatyw: [„płatki owsiane”, „kasza gryczana”] = jeden składnik z alternatywą. */
        val alternatives: List<List<String>>
    )

    fun parseExpected(json: String): Expected {
        val o = JSONObject(json)
        val ing = o.optJSONArray("ingredients") ?: JSONArray()
        fun dbl(j: JSONObject, k: String) = if (j.has(k) && !j.isNull(k)) j.optDouble(k).takeIf { it.isFinite() } else null
        val list = (0 until ing.length()).mapNotNull { i ->
            val j = ing.optJSONObject(i) ?: return@mapNotNull null
            val m = j.optString("match").trim().ifEmpty { return@mapNotNull null }
            ExpectedIngredient(m, dbl(j, "grams"), dbl(j, "ml"), dbl(j, "pieces"), if (j.has("optional")) j.optBoolean("optional") else null)
        }
        fun strings(k: String) = o.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
        val alts = o.optJSONArray("alternatives")?.let { a -> (0 until a.length()).mapNotNull { i -> a.optJSONArray(i)?.let { g -> (0 until g.length()).map { g.optString(it) } } } }.orEmpty()
        return Expected(o.optInt("min_steps", 0), list, strings("forbidden"), alts)
    }

    data class Score(
        val expectedCount: Int, val found: Int, val extra: List<String>, val outsideText: List<String>, val forbiddenHits: List<String>,
        val qtyChecked: Int, val qtyOk: Int, val qtyWrong: List<String>,
        val altChecked: Int, val altOk: Int, val optChecked: Int, val optOk: Int,
        val steps: Int, val stepsOk: Boolean, val tokensIn: Int, val tokensOut: Int
    ) {
        val recall: Double get() = if (expectedCount == 0) 1.0 else found.toDouble() / expectedCount
    }

    private fun words(s: String) = SourceCoverage.norm(s).split(' ').filter { it.isNotEmpty() }

    private fun nameMatches(ing: ParsedIngredient, match: String): Boolean {
        val m = words(match).filter { it.length >= 3 }
        if (m.isEmpty()) return false
        val names = listOf(ing.name) + ing.alternatives
        return names.any { n -> val w = words(n); m.all { mw -> w.any { SourceCoverage.sameWord(mw, it) } } }
    }

    private fun near(a: Double, b: Double) = kotlin.math.abs(a - b) <= maxOf(0.5, b * 0.05)

    /** [rejected] = składniki odrzucone przez kontrolę pokrycia (spoza tekstu); [charsIn]/[charsOut] → szacunek tokenów (znaki / 4 — dostawcy nie zawsze zwracają zużycie). */
    fun score(expected: Expected, recipe: ParsedRecipe, rejected: List<String>, charsIn: Int, charsOut: Int): Score {
        val ings = recipe.ingredients
        var found = 0; var qtyChecked = 0; var qtyOk = 0; var optChecked = 0; var optOk = 0
        val qtyWrong = ArrayList<String>(); val used = HashSet<ParsedIngredient>()
        for (e in expected.ingredients) {
            val hit = ings.firstOrNull { it !in used && nameMatches(it, e.match) } ?: continue
            used += hit; found++
            val q = hit.qty
            e.grams?.let { g -> qtyChecked++; val got = hit.grams ?: q.grams; if (got != null && near(got, g)) qtyOk++ else qtyWrong += "${e.match}: oczekiwano $g g, jest ${got ?: "brak"}" }
            e.ml?.let { m -> qtyChecked++; val got = q.ml; if (got != null && near(got, m)) qtyOk++ else qtyWrong += "${e.match}: oczekiwano $m ml, jest ${got ?: "brak"}" }
            e.pieces?.let { p -> qtyChecked++; val got = hit.pieces ?: q.pieces; if (got != null && near(got, p)) qtyOk++ else qtyWrong += "${e.match}: oczekiwano $p szt., jest ${got ?: "brak"}" }
            e.optional?.let { o -> optChecked++; if (hit.optional == o) optOk++ }
        }
        val extra = ings.filter { it !in used }.map { it.name }
        val outside = rejected + ings.filter { it.sourceFragment == null }.map { "${it.name} (bez fragmentu źródłowego)" }
        val forbiddenHits = ings.filter { i -> expected.forbidden.any { f -> words(f).all { fw -> words(i.name).any { SourceCoverage.sameWord(fw, it) } } } }.map { it.name }
        var altOk = 0
        for (g in expected.alternatives) if (g.size >= 2 && ings.any { i -> nameMatches(i, g[0]) && i.alternatives.any { a -> words(g[1]).all { w -> words(a).any { SourceCoverage.sameWord(w, it) } } } }) altOk++
        return Score(
            expected.ingredients.size, found, extra, outside, forbiddenHits, qtyChecked, qtyOk, qtyWrong, expected.alternatives.size, altOk, optChecked, optOk,
            recipe.steps.size, recipe.steps.size >= expected.minSteps, charsIn / 4, charsOut / 4
        )
    }

    private fun pct(a: Int, b: Int) = if (b == 0) "—" else "${(100.0 * a / b).toInt()}%"

    fun format(name: String, s: Score): String = buildString {
        appendLine("  $name: składniki ${s.found}/${s.expectedCount} (${pct(s.found, s.expectedCount)}), spoza oczekiwanych ${s.extra.size}${if (s.extra.isNotEmpty()) " [${s.extra.joinToString()}]" else ""}")
        appendLine("    poza tekstem: odrzucone/bez fragmentu ${s.outsideText.size}${if (s.outsideText.isNotEmpty()) " [${s.outsideText.joinToString()}]" else ""}; zakazane w wyniku: ${s.forbiddenHits.size}${if (s.forbiddenHits.isNotEmpty()) " [${s.forbiddenHits.joinToString()}]" else ""}")
        appendLine("    ilości ${s.qtyOk}/${s.qtyChecked}${if (s.qtyWrong.isNotEmpty()) " — błędy: ${s.qtyWrong.joinToString("; ")}" else ""}; alternatywy ${s.altOk}/${s.altChecked}; opcjonalne ${s.optOk}/${s.optChecked}; kroki ${s.steps}${if (s.stepsOk) "" else " (za mało)"}")
        append("    koszt: ok. ${s.tokensIn} tokenów wejścia + ${s.tokensOut} wyjścia (szacunek: znaki/4)")
    }

    fun summary(scores: List<Score>): String {
        if (scores.isEmpty()) return "brak wyników"
        val exp = scores.sumOf { it.expectedCount }; val found = scores.sumOf { it.found }
        return "trafność składników ${pct(found, exp)} ($found/$exp), spoza oczekiwanych ${scores.sumOf { it.extra.size }}, poza tekstem ${scores.sumOf { it.outsideText.size }}, zakazane ${scores.sumOf { it.forbiddenHits.size }}, " +
            "ilości ${pct(scores.sumOf { it.qtyOk }, scores.sumOf { it.qtyChecked })}, alternatywy ${pct(scores.sumOf { it.altOk }, scores.sumOf { it.altChecked })}, opcjonalne ${pct(scores.sumOf { it.optOk }, scores.sumOf { it.optChecked })}, " +
            "tokeny ok. ${scores.sumOf { it.tokensIn }}+${scores.sumOf { it.tokensOut }}"
    }
}
