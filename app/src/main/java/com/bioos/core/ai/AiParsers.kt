package com.bioos.core.ai

import com.bioos.data.db.NutritionLogEntity
import com.bioos.data.db.SavedDishEntity
import com.bioos.domain.nutrition.EstimateSource
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

/**
 * Parsery odpowiedzi modeli (czyste funkcje, bez sieci i Androida — testowane w JUnit).
 * Zachowanie jest identyczne jak w poprzedniej wersji `AiBridge`: błąd parsowania = null (wywołujący ma fallback).
 * Wartości odżywcze to SZACUNKI modelu — oznaczanie źródła i potwierdzanie jest po stronie wywołującego.
 */
object AiParsers {

    /** Obiekt JSON od pierwszego „{” do ostatniego „}” (modele lubią owijać JSON w tekst/markdown). Rzuca wyjątek, gdy nie ma nawiasów. */
    fun extractJsonObject(raw: String): JSONObject {
        val start = raw.indexOf('{'); val end = raw.lastIndexOf('}')
        return JSONObject(raw.substring(start, end + 1))
    }

    /** Liczba z pola JSON: liczba, tekst z liczbą („ok. 350 kcal”, przecinek dziesiętny) albo [defaultVal]. */
    fun extractNum(j: JSONObject, key: String, defaultVal: Double = 0.0): Double {
        val anyVal = j.opt(key) ?: return defaultVal
        if (anyVal is Number) return anyVal.toDouble()
        val str = anyVal.toString()
        val match = Regex("(\\d+(?:[.,]\\d+)?)").find(str)?.groupValues?.get(1)?.replace(",", ".")
        return match?.toDoubleOrNull() ?: defaultVal
    }

    /** Czy odpowiedź zawiera czytelną liczbę dla pola (pole nieobecne, null albo bez cyfr = brak). */
    fun has(j: JSONObject, key: String): Boolean {
        val v = j.opt(key) ?: return false
        if (j.isNull(key)) return false
        return v is Number || Regex("\\d").containsMatchIn(v.toString())
    }

    /** Kalorie i trzy makro MUSZĄ być podane przez model. Brak któregokolwiek = wpis niepełny i jest odrzucany (żadnych wartości domyślnych). */
    fun macrosComplete(j: JSONObject): Boolean = (has(j, "calories") || has(j, "kcal")) && has(j, "proteinG") && has(j, "fatG") && has(j, "carbsG")

    /** Pojedynczy posiłek z JSON modelu (pola calories/kcal, makro, mikro). null = nie da się rozpoznać odpowiedzi. */
    fun parseNutritionJsonOrNull(dayKey: String, fallbackTitle: String, raw: String, nowMs: Long = System.currentTimeMillis()): NutritionLogEntity? = runCatching {
        val candidateJson = Regex("\\{[^{}]*\"calories\"[^{}]*\\}", RegexOption.DOT_MATCHES_ALL)
            .find(raw)?.value
            ?: run {
                val start = raw.indexOf('{'); val end = raw.lastIndexOf('}')
                if (start >= 0 && end > start) raw.substring(start, end + 1) else return null
            }

        val j = JSONObject(candidateJson)
        val aiTitle = j.optString("mealName", "").trim()
        val title = when {
            aiTitle.isNotEmpty() -> aiTitle
            fallbackTitle.isNotBlank() -> fallbackTitle.trim()
            else -> "Posilek"
        }
        if (!macrosComplete(j)) return null
        val cal = extractNum(j, "calories", extractNum(j, "kcal", 0.0)).roundToInt()
        if (cal < 0) return null

        AiMicroFields.flag(NutritionLogEntity(
            dayKey = dayKey, timestampMs = nowMs, mealDescription = title,
            calories = cal,
            proteinG = extractNum(j, "proteinG").roundToInt(),
            fatG = extractNum(j, "fatG").roundToInt(),
            carbsG = extractNum(j, "carbsG").roundToInt(),
            fiberG = extractNum(j, "fiberG").roundToInt(),
            potassiumMg = extractNum(j, "potassiumMg").roundToInt(),
            magnesiumMg = extractNum(j, "magnesiumMg").roundToInt(),
            sodiumMg = extractNum(j, "sodiumMg").roundToInt(),
            zincMg = extractNum(j, "zincMg").toFloat(),
            seleniumMcg = extractNum(j, "seleniumMcg").roundToInt(),
            vitaminDIu = extractNum(j, "vitaminDIu").roundToInt(),
            omega3Mg = extractNum(j, "omega3Mg").roundToInt(),
            needsAiSync = false,
            estimateSource = EstimateSource.AI, estimateConfirmed = false
        ), AiMicroFields.missing(j))
    }.getOrNull()

    /** Tablica „meals” z całodziennej rozmowy → lista wpisów. null = błąd; pusta lista jest poprawnym wynikiem. */
    fun parseMealsArray(dayKey: String, raw: String, nowMs: Long = System.currentTimeMillis()): List<NutritionLogEntity>? = runCatching {
        val j = extractJsonObject(raw)
        val arr = j.getJSONArray("meals")
        val out = mutableListOf<NutritionLogEntity>()
        for (i in 0 until arr.length()) {
            val m = arr.getJSONObject(i)
            if (!macrosComplete(m)) continue                      // niepełny wpis nie trafia do dziennika
            out.add(
                AiMicroFields.flag(NutritionLogEntity(
                    dayKey = dayKey,
                    timestampMs = nowMs + i,
                    mealDescription = m.optString("mealName", "Posiłek z czatu #${i + 1}"),
                    calories = extractNum(m, "calories", 0.0).roundToInt(),
                    proteinG = extractNum(m, "proteinG", 0.0).roundToInt(),
                    fatG = extractNum(m, "fatG", 0.0).roundToInt(),
                    carbsG = extractNum(m, "carbsG", 0.0).roundToInt(),
                    fiberG = extractNum(m, "fiberG", 0.0).roundToInt(),
                    potassiumMg = extractNum(m, "potassiumMg", 0.0).roundToInt(),
                    magnesiumMg = extractNum(m, "magnesiumMg", 0.0).roundToInt(),
                    sodiumMg = extractNum(m, "sodiumMg", 0.0).roundToInt(),
                    zincMg = extractNum(m, "zincMg", 0.0).toFloat(),
                    seleniumMcg = extractNum(m, "seleniumMcg", 0.0).roundToInt(),
                    vitaminDIu = extractNum(m, "vitaminDIu", 0.0).roundToInt(),
                    omega3Mg = extractNum(m, "omega3Mg", 0.0).roundToInt(),
                    needsAiSync = false,
                    estimateSource = EstimateSource.AI, estimateConfirmed = false
                ), AiMicroFields.missing(m))
            )
        }
        out
    }.getOrNull()

    /** Wynik analizy sesji kuchennej. null = błąd parsowania (wywołujący używa szacunku offline). */
    fun parseKitchenExtraction(raw: String, rawTranscript: String): KitchenExtractionResult? = runCatching {
        val j = extractJsonObject(raw)
        if (!macrosComplete(j) || !has(j, "totalWeightGrams")) error("niepełna odpowiedź")
        val cleanIng = j.optString("cleanedIngredients", j.optString("mealName", rawTranscript)).trim()
        val dishTitle = j.optString("suggestedDishName", "Danie z kuchni").trim().ifEmpty { "Danie z kuchni" }
        val totG = extractNum(j, "totalWeightGrams", 0.0).roundToInt().coerceAtLeast(30)
        KitchenExtractionResult(
            suggestedDishName = dishTitle,
            cleanedIngredients = cleanIng,
            totalWeightGrams = totG,
            calories = extractNum(j, "calories", 0.0).roundToInt(),
            proteinG = extractNum(j, "proteinG", 0.0).roundToInt(),
            fatG = extractNum(j, "fatG", 0.0).roundToInt(),
            carbsG = extractNum(j, "carbsG", 0.0).roundToInt(),
            fiberG = extractNum(j, "fiberG", 0.0).roundToInt(),
            potassiumMg = extractNum(j, "potassiumMg", 0.0).roundToInt(),
            magnesiumMg = extractNum(j, "magnesiumMg", 0.0).roundToInt(),
            sodiumMg = extractNum(j, "sodiumMg", 0.0).roundToInt(),
            zincMg = extractNum(j, "zincMg", 0.0).toFloat(),
            seleniumMcg = extractNum(j, "seleniumMcg", 0.0).roundToInt(),
            vitaminDIu = extractNum(j, "vitaminDIu", 0.0).roundToInt(),
            omega3Mg = extractNum(j, "omega3Mg", 0.0).roundToInt(),
            missingMicro = AiMicroFields.missing(j)
        )
    }.getOrNull()

    /** Kroki przepisu z tablicy „steps” (puste teksty pomijane). null = błąd parsowania; pusta lista = model nie zwrócił kroków. */
    fun parseRecipeSteps(raw: String): List<String>? = runCatching {
        val arr = extractJsonObject(raw).getJSONArray("steps")
        val list = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val s = arr.optString(i).trim()
            if (s.isNotEmpty()) list.add(s)
        }
        list.toList()
    }.getOrNull()

    /** Łączy pole JSON, które model zwrócił jako tablicę napisów (np. ["4 jajka","10g masła"]) albo zwykły tekst. */
    internal fun textOrArray(obj: JSONObject, key: String): String {
        val arr = obj.optJSONArray(key)
        if (arr != null) {
            return buildList {
                for (i in 0 until arr.length()) {
                    val item = arr.optString(i).trim()
                    if (item.isNotEmpty()) add(item)
                }
            }.joinToString(", ")
        }
        val raw = obj.optString(key, "").trim()
        if (raw.startsWith("[") && raw.endsWith("]")) {
            val parsed = runCatching { JSONArray(raw) }.getOrNull()
            if (parsed != null) {
                val joined = buildList {
                    for (i in 0 until parsed.length()) {
                        val item = parsed.optString(i).trim()
                        if (item.isNotEmpty()) add(item)
                    }
                }.joinToString(", ")
                if (joined.isNotEmpty()) return joined
            }
        }
        return raw
    }

    private fun normalizeSlotName(raw: String, fallbackIndex: Int): String {
        val s = raw.trim().ifEmpty { return "Posiłek $fallbackIndex" }
        return when (s.lowercase()) {
            "sniadanie" -> "Śniadanie"
            "drugie sniadanie" -> "Drugie śniadanie"
            "posilek potreningowy" -> "Posiłek potreningowy"
            "przekaska" -> "Przekąska"
            "posilek" -> "Posiłek $fallbackIndex"
            else -> s
        }
    }

    /** Jadłospis dnia z JSON modelu. null = błąd lub pusta lista posiłków. */
    fun parseFullDayMenu(raw: String, isVegetarian: Boolean): GeneratedFullDayMenu? = runCatching {
        val j = extractJsonObject(raw)
        val arr = j.getJSONArray("meals")
        val list = mutableListOf<GeneratedDayMeal>()
        for (i in 0 until arr.length()) {
            val m = arr.getJSONObject(i)
            if (!macrosComplete(m)) continue                      // pozycja bez kcal/makro jest pomijana
            list.add(
                GeneratedDayMeal(
                    slot = normalizeSlotName(m.optString("slot", ""), i + 1),
                    title = m.optString("title", "Posiłek").trim().ifEmpty { "Posiłek" },
                    ingredients = textOrArray(m, "ingredients"),
                    calories = extractNum(m, "calories", 0.0).roundToInt(),
                    proteinG = extractNum(m, "proteinG", 0.0).roundToInt(),
                    fatG = extractNum(m, "fatG", 0.0).roundToInt(),
                    carbsG = extractNum(m, "carbsG", 0.0).roundToInt(),
                    potassiumMg = extractNum(m, "potassiumMg", 0.0).roundToInt(),
                    magnesiumMg = extractNum(m, "magnesiumMg", 0.0).roundToInt(),
                    zincMg = extractNum(m, "zincMg", 0.0).toFloat(),
                    seleniumMcg = extractNum(m, "seleniumMcg", 0.0).roundToInt(),
                    missingMicro = AiMicroFields.missing(m)
                )
            )
        }
        if (list.isEmpty()) error("Pusta lista posilkow")
        GeneratedFullDayMenu(isVegetarian = isVegetarian, meals = list, shoppingList = textOrArray(j, "shoppingList"))
    }.getOrNull()

    /** Własne danie (sumy dla całości). Waga podana przez użytkownika ma pierwszeństwo przed wagą z modelu. null = błąd parsowania. */
    fun parseSavedDish(raw: String, dishName: String, ingredientsText: String, explicitTotalGrams: Int?): SavedDishEntity? = runCatching {
        val j = extractJsonObject(raw)
        if (!macrosComplete(j)) error("niepełna odpowiedź")
        if (explicitTotalGrams == null && !has(j, "totalWeightGrams")) error("brak wagi dania")
        val aiGrams = extractNum(j, "totalWeightGrams", 0.0).roundToInt().coerceAtLeast(50)
        val finalGrams = explicitTotalGrams?.takeIf { it > 0 } ?: aiGrams
        AiMicroFields.flag(SavedDishEntity(
            dishName = dishName.trim().ifEmpty { "Moje Danie" },
            ingredientsSummary = j.optString("cleanIngredients", ingredientsText.trim()),
            totalWeightGrams = finalGrams,
            totalCalories = extractNum(j, "calories", 0.0).roundToInt(),
            totalProteinG = extractNum(j, "proteinG", 0.0).roundToInt(),
            totalFatG = extractNum(j, "fatG", 0.0).roundToInt(),
            totalCarbsG = extractNum(j, "carbsG", 0.0).roundToInt(),
            totalFiberG = extractNum(j, "fiberG", 0.0).roundToInt(),
            totalPotassiumMg = extractNum(j, "potassiumMg", 0.0).roundToInt(),
            totalMagnesiumMg = extractNum(j, "magnesiumMg", 0.0).roundToInt(),
            totalZincMg = extractNum(j, "zincMg", 0.0).toFloat(),
            totalSeleniumMcg = extractNum(j, "seleniumMcg", 0.0).roundToInt(),
            estimateSource = EstimateSource.AI, estimateConfirmed = false
        ), AiMicroFields.missing(j))
    }.getOrNull()

    /** Tekst z odpowiedzi OpenAI Responses (output[].content[].output_text), z awaryjnym polem output_text. */
    fun extractOpenAiText(body: String): String {
        val json = JSONObject(body)
        val sb = StringBuilder()
        val output = json.optJSONArray("output")
        if (output != null) {
            for (i in 0 until output.length()) {
                val item = output.optJSONObject(i) ?: continue
                if (item.optString("type") == "message") {
                    val content = item.optJSONArray("content") ?: continue
                    for (j in 0 until content.length()) {
                        val part = content.optJSONObject(j) ?: continue
                        if (part.optString("type") == "output_text") sb.append(part.optString("text"))
                    }
                }
            }
        }
        return sb.toString().ifBlank { json.optString("output_text", "Brak odpowiedzi.") }
    }

    /** Tekst z odpowiedzi Groq/OpenAI chat completions. */
    fun extractChatCompletionText(body: String): String =
        JSONObject(body).getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")

    /** Tekst z odpowiedzi Gemini generateContent. */
    /** Odpowiedź Gemini: tekst (bez części „myślenia”), powód zakończenia i zużycie tokenów (wejście / wyjście / myślenie / razem). */
    data class GeminiReply(
        val text: String, val finishReason: String?, val promptTokens: Int?, val outputTokens: Int?, val thoughtsTokens: Int?, val totalTokens: Int?
    ) {
        val truncated: Boolean get() = finishReason == "MAX_TOKENS"
    }

    fun parseGeminiReply(body: String): GeminiReply {
        val o = JSONObject(body)
        val cand = o.getJSONArray("candidates").getJSONObject(0)
        val parts = cand.optJSONObject("content")?.optJSONArray("parts")
        val text = buildString {
            for (i in 0 until (parts?.length() ?: 0)) {
                val p = parts!!.getJSONObject(i)
                if (!p.optBoolean("thought", false)) append(p.optString("text"))
            }
        }
        val u = o.optJSONObject("usageMetadata")
        fun n(k: String) = if (u != null && u.has(k)) u.optInt(k) else null
        return GeminiReply(text, cand.optString("finishReason").takeIf { it.isNotEmpty() }, n("promptTokenCount"), n("candidatesTokenCount"), n("thoughtsTokenCount"), n("totalTokenCount"))
    }

    /** Powód zakończenia odpowiedzi czatu (Groq / zgodne z OpenAI): „length” = ucięta limitem. */
    fun chatFinishReason(body: String): String? = runCatching { JSONObject(body).getJSONArray("choices").getJSONObject(0).optString("finish_reason").takeIf { it.isNotEmpty() } }.getOrNull()

    /** OpenAI Responses: „incomplete” (np. max_output_tokens) = odpowiedź niepełna. */
    fun openAiIncompleteReason(body: String): String? = runCatching {
        val o = JSONObject(body)
        if (o.optString("status") == "incomplete") o.optJSONObject("incomplete_details")?.optString("reason")?.ifEmpty { "incomplete" } ?: "incomplete" else null
    }.getOrNull()

    fun extractGeminiText(body: String): String =
        JSONObject(body).getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
}
