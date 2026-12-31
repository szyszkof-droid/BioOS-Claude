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
    val optional: Boolean = false,
    /** Nazwa składnika w języku oryginału (np. angielska) — do dopasowania wprost do nazw USDA. */
    val originalName: String? = null,
    /** Alternatywy z nazwy („olej lub roztopione masło” → name = „olej”, alternatives = [„roztopione masło”]); każda dopasowywana osobno, nigdy w jeden produkt. */
    val alternatives: List<String> = emptyList(),
    /** Linia tekstu źródłowego, z której pochodzi składnik (pokazywana przy składniku); null = jeszcze nie sprawdzono pokrycia. */
    val sourceFragment: String? = null,
    /** Sekcja w przepisie lub przeznaczenie dodatkowej ilości. */
    val role: String? = null,
    /** Dodatkowa ilość rozdzielona z tej samej pozycji nie zwiększa pokrycia źródła. */
    val additionalPortion: Boolean = false
)

data class ParsedRecipe(
    val name: String,
    val portions: Int?,
    val prepMinutes: Int?,
    val ingredients: List<ParsedIngredient>,
    val steps: List<String>,
    val tags: List<String>,
    /** Pierwszy adres URL z wklejonego tekstu (źródło przepisu). */
    val source: String? = null,
    /** Język wklejonego tekstu; dla innego niż polski tytuł, kroki i nazwy składników zostały przetłumaczone przez AI. */
    val language: RecipeLang = RecipeLang.PL,
    /** Oryginalny (oczyszczony) tekst do podglądu „pokaż oryginał”; tylko dla tekstów obcojęzycznych. */
    val originalText: String? = null,
    /** Kroki w oryginale (z odpowiedzi modelu) — do kontroli liczb po tłumaczeniu. */
    val originalSteps: List<String> = emptyList(),
    /** Niezgodności do poprawy (np. liczby z kroków po tłumaczeniu). */
    val warnings: List<String> = emptyList()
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
    /** Limit tekstu wysyłanego do AI (znaki). Dłuższy tekst jest ucinany, a szkic dostaje OSTRZEŻENIE o obcięciu (nigdy po cichu). */
    const val MAX_TEXT = 30_000

    const val SYSTEM = "Jesteś asystentem, który porządkuje wklejony tekst przepisu kulinarnego w strukturę. Zwracasz WYŁĄCZNIE jeden obiekt JSON, bez żadnego innego tekstu. " +
        "Format: {\"nazwa\":\"...\",\"porcje\":liczba lub null,\"czas_min\":liczba lub null,\"skladniki\":[{\"nazwa\":\"...\",\"tekst\":\"cała linia składnika dokładnie jak w tekście\",\"opcjonalny\":true lub false,\"gramy\":liczba lub null,\"sztuki\":liczba lub null}],\"kroki\":[\"...\"],\"tagi\":[\"...\"]}. " +
        "ZASADY: 1) Ilości przepisuj dokładnie z tekstu. Gdy podano gramy lub mililitry z wagą — wpisz gramy; gdy podano sztuki („2 jajka”) — wpisz sztuki (NIE przeliczaj na gramy). " +
        "Pole „tekst” = cała linia składnika dokładnie tak, jak w przepisie (z ilością i jednostką) — ilości przelicza aplikacja, nie Ty; mililitry, łyżki i szklanki zostaw w „tekst” i NIE przeliczaj na gramy. „opcjonalny”=true tylko gdy w linii jest „opcjonalnie”. " +
        "Gdy ilości nie ma w tekście (np. „szczypta soli”, „do smaku”) — gramy i sztuki ustaw na null; NIE zgaduj gramatur. " +
        "2) NIGDY nie podawaj kalorii, białka, tłuszczu, węglowodanów ani mikroelementów. 3) Kroki: krótkie, po polsku, w kolejności z tekstu (3–20 kroków). " +
        "4) Pomiń komentarze, reklamy i rozmowy poboczne. 5) Tagi: 1–4 zwykłe słowa (np. „obiad”, „szybkie”), tylko jeśli wynikają z tekstu. " +
        "6) Wpisuj WYŁĄCZNIE składniki, które są wypisane w tekście; nigdy nie dodawaj składników z własnej wiedzy ani „typowych” dla takiego dania. Każdy składnik musi mieć w polu „tekst” linię skopiowaną z tekstu. " +
        "Gdy w linii są dwie ilości („8-10 łyżek … +2-3 łyżki do podsypania”), zostaw całą linię w „tekst” — aplikacja ją rozdzieli. Alternatywy („X lub Y”) zostaw w jednej linii „tekst”. " +
        "7) Gdy jedna linia wymienia kilka przypraw lub składników po etykiecie albo średniku (np. „przyprawy: pół łyżeczki pieprzu; płaska łyżeczka słodkiej papryki”), rozdziel każdy na osobny wpis w „skladniki” z jego fragmentem w „tekst”. Pomiń sklejony nagłówek „Składniki”. " +
        "8) Nazwę części przepisu z nagłówka przepisz przy każdym jej składniku w polu „sekcja”. Bez nagłówka pomiń pole. Zachowaj osobne wystąpienia w różnych częściach."

    /** Schemat odpowiedzi (JSON Schema) dla dostawców z trybem strukturalnym; dostawca bez obsługi schematu dostaje zwykłe żądanie JSON (zapas w [com.bioos.core.ai.AiProviders]). */
    const val SCHEMA = "{\"type\":\"object\",\"properties\":{\"nazwa\":{\"type\":\"string\"},\"porcje\":{\"type\":\"number\"},\"czas_min\":{\"type\":\"number\"}," +
        "\"skladniki\":{\"type\":\"array\",\"items\":{\"type\":\"object\",\"properties\":{\"nazwa\":{\"type\":\"string\"},\"tekst\":{\"type\":\"string\"},\"sekcja\":{\"type\":\"string\"},\"opcjonalny\":{\"type\":\"boolean\"},\"gramy\":{\"type\":\"number\"},\"sztuki\":{\"type\":\"number\"}},\"required\":[\"nazwa\",\"tekst\"]}}," +
        "\"kroki\":{\"type\":\"array\",\"items\":{\"type\":\"string\"}},\"tagi\":{\"type\":\"array\",\"items\":{\"type\":\"string\"}}},\"required\":[\"nazwa\",\"skladniki\",\"kroki\"]}"

    /** Dla tekstu w innym języku: te same zasady + tłumaczenie na polski. Ilości, jednostki i liczby model NIE przelicza ani nie zmienia — robi to kod. */
    const val SYSTEM_FOREIGN = SYSTEM + " " +
        "TEKST JEST W INNYM JĘZYKU NIŻ POLSKI. Przetłumacz na polski: nazwę przepisu, kroki i nazwy składników. Dodatkowo zwróć w każdym składniku pole \"nazwa_oryg\" (nazwa składnika w oryginale, bez ilości) " +
        "oraz na najwyższym poziomie pole \"kroki_oryg\" (kroki w oryginale, w tej samej liczbie i kolejności co „kroki”). Pole „tekst” składnika = linia w ORYGINALE (nie tłumacz jej). " +
        "WAŻNE: wszystkie liczby, ułamki, temperatury (np. 350°F), jednostki angielskie (oz, lb, cup, tbsp, tsp, inch, °F) w krokach przepisz BEZ ZMIAN i BEZ PRZELICZANIA — przeliczy je aplikacja. Nie dodawaj ani nie pomijaj liczb."

    fun user(text: String): String = "Tekst przepisu:\n" + text.trim().take(MAX_TEXT)
}

object RecipeParser {
    /** Składnik z linii tekstu (np. z JSON-LD): ilość czyta kod z całej linii (gramy/ml/miary/uncje/kubki/zakresy/szczypta), nazwa służy do dopasowania do bazy. */
    fun ingredientOf(name: String, line: String, originalName: String? = null): ParsedIngredient {
        val code = QuantityParser.parse(line)
        val grams = code.grams?.takeIf { it <= 5000.0 }
        val pieces = if (code.grams == null && !code.needsProduct) code.pieces?.takeIf { it <= 100.0 } else null
        return Alternatives.apply(ParsedIngredient(name, grams, pieces, line, code, optional = code.optional, originalName = originalName))
    }

    /**
     * Linia składnika → jedna albo dwie pozycje: „8-10 łyżek … +2-3 łyżki do podsypania” daje składnik główny i osobną, opcjonalną pozycję „do podsypania”.
     * Nazwa dla dodatkowej pozycji jest ta sama co głównej; [nameOf] dostaje tylko część główną.
     */
    fun ingredientsOf(line: String, nameFor: (String) -> String = IngredientLine::nameOf): List<ParsedIngredient> {
        val cleanLine = IngredientNameRules.stripSectionHeader(line).ifBlank { line.trim() }
        // części listy („A, B”, „A i B”, „przyprawy: A; B”) przechodzą przez te same reguły nazwy co pojedyncza linia („fresh parsley for serving” → „fresh parsley”); same modyfikatory („sliced”, „optional”) odpadają
        (Companions.parts(cleanLine) ?: IngredientNameRules.splitCompoundLine(cleanLine))?.let { raw ->
            val parts = IngredientNameRules.dropModifierParts(raw)
            if (parts.size >= 2) {
                val ownQty = parts.any { val q = QuantityParser.parse(it); q.hasAmount || q.pieces != null }
                return parts.map { part ->
                    val qtySource = if (ownQty) part else cleanLine
                    ingredientOf(nameFor(part), qtySource).copy(sourceFragment = cleanLine)
                }
            }
            if (parts.size == 1 && parts.size < raw.size) return listOf(ingredientOf(nameFor(parts[0]), cleanLine).copy(sourceFragment = cleanLine))
        }
        val split = ExtraQuantity.split(cleanLine) ?: return listOf(ingredientOf(nameFor(cleanLine), cleanLine).copy(sourceFragment = cleanLine))
        val main = ingredientOf(nameFor(split.main), split.main).copy(sourceFragment = cleanLine)
        val extra = ingredientOf(nameFor(split.main), split.extra).copy(optional = true, role = split.role, sourceFragment = cleanLine, additionalPortion = true)
        return listOf(main, extra)
    }

    const val MAX_GRAMS = 5000.0
    const val MAX_PIECES = 100.0

    /** [source] = tekst źródłowy przepisu (do kontroli liczb w krokach, gdy model nie zwrócił oryginału kroków). */
    fun parse(raw: String, foreign: Boolean = false, source: String? = null): RecipeParse {
        val a = raw.indexOf('{'); val b = raw.lastIndexOf('}')
        if (a < 0 || b <= a) return RecipeParse.Bad("odpowiedź nie jest JSON-em")
        val o = runCatching { JSONObject(raw.substring(a, b + 1)) }.getOrNull() ?: return RecipeParse.Bad("odpowiedź nie jest poprawnym JSON-em")
        val name = o.optString("nazwa").trim().take(80)
        if (name.length < 2) return RecipeParse.Bad("brak nazwy przepisu")
        val arr = o.optJSONArray("skladniki") ?: return RecipeParse.Bad("brak listy składników")
        val textCounts = HashMap<String, Int>()
        for (i in 0 until arr.length()) {
            val ft = arr.optJSONObject(i)?.optString("tekst")?.trim()?.takeIf { it.isNotEmpty() } ?: continue
            textCounts[ft] = (textCounts[ft] ?: 0) + 1
        }
        val ingredients = ArrayList<ParsedIngredient>()
        val sections = RecipeSections(source)
        for (i in 0 until arr.length()) {
            val j = arr.optJSONObject(i) ?: continue
            val n = j.optString("nazwa").trim().take(80)
            if (n.isEmpty()) continue
            fun num(key: String, max: Double): Double? = if (j.has(key) && !j.isNull(key)) j.optDouble(key, Double.NaN).takeIf { it.isFinite() && it > 0.0 && it <= max } else null
            val rawFullText = j.optString("tekst").trim().takeIf { it.isNotEmpty() }
            val role = sections.resolve(rawFullText, j.opt("sekcja") as? String)
            val cleanedFullText = rawFullText?.let { IngredientNameRules.stripSectionHeader(it).ifBlank { it } }
            val sharedCount = rawFullText?.let { textCounts[it] ?: 1 } ?: 1
            if (cleanedFullText != null && sharedCount == 1 && !foreign) {
                val compound = IngredientNameRules.splitCompoundLine(cleanedFullText)?.let { IngredientNameRules.dropModifierParts(it) }?.takeIf { it.size >= 2 }
                if (compound != null) {
                    val ownQty = compound.any { val q = QuantityParser.parse(it); q.hasAmount || q.pieces != null }
                    val opt = j.optBoolean("opcjonalny", false)
                    compound.forEach { part ->
                        val qtySource = if (ownQty) part else cleanedFullText
                        val item = ingredientOf(IngredientLine.nameOf(part), qtySource)
                        ingredients += item.copy(optional = item.optional || opt, role = role)
                    }
                    continue
                }
            }
            val fullText = if (cleanedFullText != null && sharedCount > 1) {
                val nWords = SourceCoverage.norm(n).split(' ').filter { it.length >= 3 }
                IngredientNameRules.splitCompoundLine(cleanedFullText)?.firstOrNull { part ->
                    val pWords = SourceCoverage.norm(part).split(' ')
                    nWords.isNotEmpty() && nWords.all { w -> pWords.any { SourceCoverage.sameWord(w, it) } }
                } ?: cleanedFullText
            } else cleanedFullText
            // dwie ilości w jednej linii („… +2-3 łyżki do podsypania”): składnik główny + osobna pozycja opcjonalna
            val split = ExtraQuantity.split(fullText)
            val text = split?.main ?: fullText
            val code = text?.let { QuantityParser.parse(it) } ?: LineQuantity()
            // ilość: gramy/ml/miary z tekstu (kod) mają pierwszeństwo przed polami modelu; model jest zapasem, gdy kod niczego nie znalazł
            var grams = num("gramy", MAX_GRAMS); var pieces = num("sztuki", MAX_PIECES)
            // ilość musi mieć pokrycie w tekście linii: liczba od modelu, której nie ma w linii (np. „sztuki”: 1 przy „awokado”), jest ignorowana — brak liczby = „brak ilości”, nigdy domyślne 1
            if (text != null) {
                fun covered(v: Double?) = v == null || code.numbers.any { kotlin.math.abs(it - v) < 1e-6 }
                if (!covered(grams)) grams = null
                if (!covered(pieces)) pieces = null
            }
            if (code.grams != null) { grams = code.grams.takeIf { it <= MAX_GRAMS }; pieces = null }
            else if (code.needsProduct) { grams = null; pieces = null }
            else if (code.pieces != null && grams == null && pieces == null) pieces = code.pieces.takeIf { it <= MAX_PIECES }
            val orig = j.optString("nazwa_oryg").trim().takeIf { it.isNotEmpty() }?.take(80)
            val companions = if (!code.hasAmount || code.smallAmount) Companions.parts(n) else null
            if (companions != null) {
                companions.forEach { part -> ingredients += Alternatives.apply(ParsedIngredient(part, null, null, text, code, optional = code.optional || j.optBoolean("opcjonalny", false), originalName = null, role = role)) }
                continue
            }
            ingredients += Alternatives.apply(ParsedIngredient(n, grams, pieces, text, code, optional = code.optional || j.optBoolean("opcjonalny", false), originalName = orig, role = role))
            if (split != null) ingredients += ingredientOf(n, split.extra, orig).copy(optional = true, role = RecipeSections.combined(role, split.role), additionalPortion = true)
        }
        if (ingredients.isEmpty()) return RecipeParse.Bad("brak składników")
        val stepsArr = o.optJSONArray("kroki")
        val steps = (0 until (stepsArr?.length() ?: 0)).map { stepsArr!!.optString(it).trim() }.filter { it.isNotEmpty() }.take(RecipeMetaCodec.MAX_STEPS)
        // tekst obcojęzyczny: strażnik liczb (oryginał vs tłumaczenie) PRZED przeliczeniem jednostek, potem °F→°C, cale→cm, oz/lb→g, cup→ml w krokach
        val origArr = o.optJSONArray("kroki_oryg")
        val originalSteps = (0 until (origArr?.length() ?: 0)).map { origArr!!.optString(it).trim() }.filter { it.isNotEmpty() }
        var warnings = emptyList<String>()
        var finalSteps = steps
        if (foreign) {
            warnings = when {
                originalSteps.isNotEmpty() -> TranslationGuard.check(originalSteps, steps)
                source != null -> TranslationGuard.checkAgainstSource(steps, source)
                steps.isNotEmpty() -> listOf("Brak oryginału kroków — liczb po tłumaczeniu nie sprawdzono, sprawdź je ręcznie.")
                else -> emptyList()
            }
        }
        // jednostki angielskie w krokach (°F → °C, cale → cm, oz/lb → g) przelicza KOD niezależnie od tłumaczenia i od języka
        finalSteps = steps.map { StepUnits.convert(it) }
        val tagsArr = o.optJSONArray("tagi")
        val tags = RecipeMetaCodec.parseTags((0 until (tagsArr?.length() ?: 0)).joinToString(",") { tagsArr!!.optString(it) })
        fun intOrNull(key: String, range: IntRange): Int? = if (o.has(key) && !o.isNull(key)) o.optDouble(key, Double.NaN).takeIf { it.isFinite() }?.toInt()?.takeIf { it in range } else null
        return RecipeParse.Ok(ParsedRecipe(name, intOrNull("porcje", 1..50), intOrNull("czas_min", 1..1440), ingredients, finalSteps, tags, originalSteps = originalSteps, warnings = warnings + sections.warnings))
    }
}
