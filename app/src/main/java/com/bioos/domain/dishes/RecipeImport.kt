package com.bioos.domain.dishes

import org.json.JSONObject

/** Składnik odczytany z wklejonego tekstu przepisu. Gramatura albo sztuki; null = w tekście nie podano (NIE zgadujemy). */
data class ParsedIngredient(
    val name: String,
    val grams: Double?,
    val pieces: Double?,
    /** Linia składnika dosłownie z tekstu — z niej KOD odczytuje ilość (gramy/ml/miary domowe); model tylko przepisuje. */
    val text: String? = null,
    /** Ilość odczytana kodem z [text] (miary, ml, szczypta, zakresy); pusta, gdy tekstu nie podano. */
    val qty: LineQuantity = LineQuantity(),
    /** „opcjonalnie” w tekście: domyślnie poza sumami, użytkownik może włączyć. */
    val optional: Boolean = false
)

data class ParsedRecipe(
    val name: String,
    val portions: Int?,
    val prepMinutes: Int?,
    val ingredients: List<ParsedIngredient>,
    val steps: List<String>,
    val tags: List<String>,
    /** Pierwszy adres URL z wklejonego tekstu (źródło przepisu). */
    val source: String? = null
)

sealed class RecipeParse {
    data class Ok(val recipe: ParsedRecipe) : RecipeParse()
    data class Bad(val reason: String) : RecipeParse()
}

/**
 * Wklejony tekst przepisu → AI TYLKO porządkuje w strukturę (składniki z gramaturami, kroki, czas). Żadnych wartości odżywczych od modelu:
 * składniki są potem dopasowywane do bazy produktów obecną drabiną (kod), a niczego nie zapisujemy bez potwierdzenia użytkownika.
 */
object RecipePrompts {
    const val MAX_TEXT = 8000

    const val SYSTEM = "Jesteś asystentem, który porządkuje wklejony tekst przepisu kulinarnego w strukturę. Zwracasz WYŁĄCZNIE jeden obiekt JSON, bez żadnego innego tekstu. " +
        "Format: {\"nazwa\":\"...\",\"porcje\":liczba lub null,\"czas_min\":liczba lub null,\"skladniki\":[{\"nazwa\":\"...\",\"tekst\":\"cała linia składnika dokładnie jak w tekście\",\"opcjonalny\":true lub false,\"gramy\":liczba lub null,\"sztuki\":liczba lub null}],\"kroki\":[\"...\"],\"tagi\":[\"...\"]}. " +
        "ZASADY: 1) Ilości przepisuj dokładnie z tekstu. Gdy podano gramy lub mililitry z wagą — wpisz gramy; gdy podano sztuki („2 jajka”) — wpisz sztuki (NIE przeliczaj na gramy). " +
        "Pole „tekst” = cała linia składnika dokładnie tak, jak w przepisie (z ilością i jednostką) — ilości przelicza aplikacja, nie Ty; mililitry, łyżki i szklanki zostaw w „tekst” i NIE przeliczaj na gramy. „opcjonalny”=true tylko gdy w linii jest „opcjonalnie”. " +
        "Gdy ilości nie ma w tekście (np. „szczypta soli”, „do smaku”) — gramy i sztuki ustaw na null; NIE zgaduj gramatur. " +
        "2) NIGDY nie podawaj kalorii, białka, tłuszczu, węglowodanów ani mikroelementów. 3) Kroki: krótkie, po polsku, w kolejności z tekstu (3–20 kroków). " +
        "4) Pomiń komentarze, reklamy i rozmowy poboczne. 5) Tagi: 1–4 zwykłe słowa (np. „obiad”, „szybkie”), tylko jeśli wynikają z tekstu."

    fun user(text: String): String = "Tekst przepisu:\n" + text.trim().take(MAX_TEXT)
}

object RecipeParser {
    const val MAX_GRAMS = 5000.0
    const val MAX_PIECES = 100.0

    fun parse(raw: String): RecipeParse {
        val a = raw.indexOf('{'); val b = raw.lastIndexOf('}')
        if (a < 0 || b <= a) return RecipeParse.Bad("odpowiedź nie jest JSON-em")
        val o = runCatching { JSONObject(raw.substring(a, b + 1)) }.getOrNull() ?: return RecipeParse.Bad("odpowiedź nie jest poprawnym JSON-em")
        val name = o.optString("nazwa").trim().take(80)
        if (name.length < 2) return RecipeParse.Bad("brak nazwy przepisu")
        val arr = o.optJSONArray("skladniki") ?: return RecipeParse.Bad("brak listy składników")
        val ingredients = ArrayList<ParsedIngredient>()
        for (i in 0 until arr.length()) {
            val j = arr.optJSONObject(i) ?: continue
            val n = j.optString("nazwa").trim().take(80)
            if (n.isEmpty()) continue
            fun num(key: String, max: Double): Double? = if (j.has(key) && !j.isNull(key)) j.optDouble(key, Double.NaN).takeIf { it.isFinite() && it > 0.0 && it <= max } else null
            val text = j.optString("tekst").trim().takeIf { it.isNotEmpty() }
            val code = text?.let { QuantityParser.parse(it) } ?: LineQuantity()
            // ilość: gramy/ml/miary z tekstu (kod) mają pierwszeństwo przed polami modelu; model jest zapasem, gdy kod niczego nie znalazł
            var grams = num("gramy", MAX_GRAMS); var pieces = num("sztuki", MAX_PIECES)
            if (code.grams != null) { grams = code.grams.takeIf { it <= MAX_GRAMS }; pieces = null }
            else if (code.needsProduct) { grams = null; pieces = null }
            else if (code.pieces != null && grams == null && pieces == null) pieces = code.pieces.takeIf { it <= MAX_PIECES }
            ingredients += ParsedIngredient(n, grams, pieces, text, code, optional = code.optional || j.optBoolean("opcjonalny", false))
        }
        if (ingredients.isEmpty()) return RecipeParse.Bad("brak składników")
        val stepsArr = o.optJSONArray("kroki")
        val steps = (0 until (stepsArr?.length() ?: 0)).map { stepsArr!!.optString(it).trim() }.filter { it.isNotEmpty() }.take(RecipeMetaCodec.MAX_STEPS)
        val tagsArr = o.optJSONArray("tagi")
        val tags = RecipeMetaCodec.parseTags((0 until (tagsArr?.length() ?: 0)).joinToString(",") { tagsArr!!.optString(it) })
        fun intOrNull(key: String, range: IntRange): Int? = if (o.has(key) && !o.isNull(key)) o.optDouble(key, Double.NaN).takeIf { it.isFinite() }?.toInt()?.takeIf { it in range } else null
        return RecipeParse.Ok(ParsedRecipe(name, intOrNull("porcje", 1..50), intOrNull("czas_min", 1..1440), ingredients, steps, tags))
    }
}
