package com.bioos.domain.kitchen

import com.bioos.domain.dishes.ParsedIngredient
import com.bioos.domain.dishes.ParsedRecipe
import com.bioos.domain.dishes.RecipeParser
import com.bioos.domain.products.PolishText
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * Przyprawy, zioła i dodatki smakowe, które wolno podać „do smaku” (bez ilości): sól, pieprz, zioła, kurkuma, curry, cynamon, oregano, bazylia,
 * tymianek, rozmaryn, majeranek, kminek, gałka muszkatołowa, chili, koperek, natka, liść laurowy, ziele angielskie, „przyprawa do …” itp.;
 * papryka, imbir i czosnek tylko w postaci przyprawy (mielona / słodka / ostra / wędzona, granulowany, w proszku). Główny składnik („filet z dorsza”,
 * „pierś kurczaka”, „ryż”) nim NIE jest — bez ilości blokuje zapis.
 */
object Seasonings {
    private val LEADING_ADJ = Regex("""^(?:swiez\p{L}*|suszon\p{L}*|mielon\p{L}*|posiekan\p{L}*|drobno|grubo|swiezo|czarn\p{L}*|bial\p{L}*|zielon\p{L}*)\s+""")
    private val HEADS = listOf("pieprz", "ziol", "kurkum", "curry", "cynamon", "oregano", "bazyli", "tymian", "rozmaryn", "majeran", "kmin", "chili", "chilli",
        "koper", "natk", "przypraw", "gozdzik", "kolendr", "lubczyk", "estragon", "szalwi", "czaber", "kardamon", "anyz", "kozieradk", "galk", "lisc", "ziele")
    private val SPICE_FORM = Regex("""mielon|slodk|ostr|wedzon|prosz|granul|suszon|przypraw""")

    fun isSeasoning(name: String): Boolean {
        val whole = com.bioos.domain.products.PolishText.fold(name).trim()
        var t = whole
        repeat(3) { t = t.replaceFirst(LEADING_ADJ, "") }
        val words = t.split(Regex("""[^\p{L}]+""")).filter { it.isNotEmpty() }
        val head = words.firstOrNull() ?: return false
        val rest = words.drop(1).joinToString(" ")
        return when {
            head == "sol" || head == "soli" -> true
            head.startsWith("galk") -> "muszkatol" in rest
            head.startsWith("lisc") -> "laurow" in rest
            head == "ziele" -> "angielsk" in rest
            head.startsWith("papryk") || head.startsWith("imbir") || head.startsWith("czosn") -> SPICE_FORM.containsMatchIn(whole)
            else -> HEADS.any { head.startsWith(it) }
        }
    }
}

/** Składnik propozycji AI: nazwa, ilość i jednostka dokładnie tak, jak podał model (np. 2 łyżki, 80 g, 1 szt). Gramy liczy KOD. */
data class ProposalIngredient(val name: String, val amount: Double?, val unit: String?) {
    /** Przyprawa „do smaku” (bez ilości i jednostki, a nazwa to przyprawa z [Seasonings]). */
    val isSeasoningToTaste: Boolean get() = amount == null && unit.isNullOrBlank() && Seasonings.isSeasoning(name)

    /**
     * Linia tekstowa do tego samego parsera ilości, co wklejony przepis („2 łyżki miód”, „sól do smaku”). „Do smaku” tylko dla przyprawy —
     * główny składnik bez ilości („filet z dorsza”) zostaje bez ilości (do uzupełnienia), a nie umowną szczyptą.
     */
    fun line(): String = when {
        isSeasoningToTaste -> "$name do smaku"
        amount == null && unit.isNullOrBlank() -> name
        amount == null -> "$unit $name"
        else -> "${fmt(amount)} ${unit.orEmpty()} $name".replace("  ", " ")
    }
    fun display(): String = when {
        isSeasoningToTaste -> "$name (do smaku)"
        amount == null && unit.isNullOrBlank() -> "$name (podaj ilość)"
        amount == null -> "$name (do smaku)"
        else -> "${fmt(amount)}${unit?.takeIf { it.isNotBlank() }?.let { " ${inflectUnit(amount, it)}" } ?: ""} $name"
    }
    companion object {
        fun fmt(v: Double) = if (v == Math.floor(v)) v.toLong().toString() else String.format(Locale.US, "%.1f", v).replace('.', ',')
        fun inflectUnit(amount: Double, raw: String): String {
            val u = raw.trim().lowercase(Locale.ROOT)
            val isInt = amount == Math.floor(amount)
            val n = amount.toInt()
            fun pick(one: String, few: String, many: String, frac: String = few) = when {
                !isInt -> frac
                n == 1 -> one
                n % 10 in 2..4 && n % 100 !in 12..14 -> few
                else -> many
            }
            return when (u) {
                "łyżka", "łyżki", "łyżek", "lyzka", "lyzki", "lyzek" -> pick("łyżka", "łyżki", "łyżek")
                "łyżeczka", "łyżeczki", "łyżeczek", "lyzeczka", "lyzeczki", "lyzeczek" -> pick("łyżeczka", "łyżeczki", "łyżeczek")
                "szklanka", "szklanki", "szklanek" -> pick("szklanka", "szklanki", "szklanek")
                "szczypta", "szczypty", "szczypt" -> pick("szczypta", "szczypty", "szczypt")
                "sztuka", "sztuki", "sztuk" -> pick("sztuka", "sztuki", "sztuk")
                else -> raw.trim()
            }
        }
    }
}

/** Propozycja przepisu od modelu (po walidacji schematu): to PROPOZYCJA AI — liczby odżywcze liczy dopiero kod z bazy. */
data class RecipeProposal(
    val name: String, val servings: Int?, val minutes: Int?,
    val ingredients: List<ProposalIngredient>, val steps: List<String>, val tips: List<String>
)

sealed class ProposalParse {
    data class Ok(val proposal: RecipeProposal) : ProposalParse()
    data class Bad(val reason: String) : ProposalParse()
}

/** Rozpoznanie prośby o przepis / pomysł na danie (słowa kluczowe); lista składników z ilościami albo polecenia na szkicu to NIE jest prośba o przepis. */
object RecipeIntent {
    private val ASK = Regex("""\b(daj|dasz|podaj|poda[jz]|zaproponuj|zaproponowac|wymysl|pokaz|chce|chcialbym|szukam|potrzebuje|prosze o|moge prosic o|masz)\b""")
    private val RECIPE_WORD = Regex("""\b(przepis\w*|pomysl\w*|propozycj\w*)\b""")
    /** Czasowniki prośby o propozycję (tekst po [PolishText.fold]: bez polskich znaków). */
    private const val PROPOSE = """(?:zaproponuj|zaproponowac|zaproponujesz|wymysl|wymyslisz|wymyslic|podsun|podpowiedz)"""
    /** Posiłek albo „coś/danie” jako przedmiot propozycji. */
    private const val MEAL = """(?:cos|danie|obiad\w*|sniadani\w*|kolacj\w*|przekask\w*|posil\w*|deser\w*|lunch\w*|zup\w*|salatk\w*)"""
    /** 0–2 słowa (przymiotniki: „szybki”, „lekką”, „jakiś”) między czasownikiem a posiłkiem — bez spójników i przyimków („zamiennik dla …” to nie posiłek). */
    private const val ADJECTIVES = """(?:(?!(?:do|z|ze|na|dla|w|we|bez|od|i|oraz|lub)\s)[a-z]+\s+){0,2}"""
    private val PATTERNS = listOf(
        Regex("""\bprzepis na\b"""), Regex("""\bpomysl na\b"""), Regex("""\bco (zrobic|ugotowac|przygotowac|zjesc|zrobic) (na|z)\b"""),
        Regex("""\bjak (zrobic|ugotowac|przygotowac|usmazyc|upiec|zrobic)\b"""),
        Regex("""\b$PROPOSE\s+(?:mi\s+)?$ADJECTIVES$MEAL\b""")
    )
    /**
     * Wypowiedź ZACZYNA SIĘ od prośby o propozycję („zaproponuj obiad z 200 g kurczaka i 100 g ryżu”, „przepis na …”, „daj przepis …”):
     * ilości dalej to warunki przepisu, a nie lista składników do szkicu. Wypowiedź zaczynająca się od składników („100 g ryżu i 2 jajka, daj przepis”) — nie.
     */
    private val LEADS_WITH_PROPOSAL = Regex(
        """^\s*(?:prosze\s+)?(?:$PROPOSE\s+(?:mi\s+)?$ADJECTIVES(?:przepis\w*|pomysl\w*|propozycj\w*|$MEAL)\b|(?:daj|podaj)\s+(?:mi\s+)?(?:jakis\s+)?(?:przepis|pomysl)\w*\b|(?:przepis|pomysl)\s+na\b)"""
    )
    private val QUANTITY = Regex("""\b\d+(?:[.,]\d+)?\s*(g|dag|kg|ml|l|szt|sztuk\w*|lyzk\w*|lyzecz\w*|szklank\w*)\b|\b\d+\s+(jajk|jaj)""")
    private val COMMAND = Regex("""^\s*(dodaj|dodaje|usun|zmien|podmien|zapisz|skaluj|ustaw|pokaz sumy|wyczysc|cofnij)\b""")

    fun detect(userText: String): Boolean {
        val t = PolishText.fold(userText)
        if (COMMAND.containsMatchIn(t)) return false
        if (LEADS_WITH_PROPOSAL.containsMatchIn(t)) return true            // prośba o propozycję na początku: ilości to warunki przepisu
        if (QUANTITY.findAll(t).count() >= 2) return false          // wypowiedź z listą składników = tryb budowania szkicu
        return (ASK.containsMatchIn(t) && RECIPE_WORD.containsMatchIn(t)) || PATTERNS.any { it.containsMatchIn(t) }
    }
}

object RecipeProposalPrompts {
    const val MARKER = "PROPOZYCJA_PRZEPISU"
    const val MAX_INGREDIENTS = 25
    const val MAX_STEPS = 20

    fun system(exclusions: List<FoodExclusion>): String = buildString {
        appendLine("$MARKER: Jesteś doświadczonym kucharzem i dietetykiem sportowym w aplikacji BioOS. Użytkownik prosi o PRZEPIS. Napisz pełny, dobry przepis po polsku — nie skracaj go i nie pytaj o gramatury: ty je podajesz.")
        appendLine()
        appendLine("ZASADY (obowiązują bezwzględnie):")
        appendLine("1. Podaj nazwę dania, liczbę porcji, czas przygotowania (minuty), składniki z ILOŚCIAMI, kroki ze wskazówkami technicznymi (temperatura, czas, na co zwrócić uwagę, jak poznać, że gotowe) oraz krótkie wskazówki (tips: warianty, przechowywanie, podmiany).")
        appendLine("2. Składniki: proste, tanie, z polskich sklepów (Biedronka, Lidl, Auchan, Kaufland, Dino, Żabka); 3–10 składników; przygotowanie najlepiej do 30 minut; bez egzotyki i bez suplementów.")
        appendLine("3. Ilości tylko jako: amount (liczba) + unit: „g”, „kg”, „ml”, „l”, „łyżka”, „łyżeczka”, „szklanka”, „szt” (sztuki, np. jajka) albo „szczypta”. Dla „do smaku” ustaw amount: null i unit: null. Nie podawaj ilości w nazwie składnika.")
        appendLine("4. NIGDY nie podawaj kalorii, białka, tłuszczu, węglowodanów, błonnika ani mikroelementów — ani liczb, ani przybliżeń, ani w tekście kroków. Wartości liczy aplikacja z bazy produktów. Ilości składników, czasy i temperatury podawaj swobodnie.")
        appendLine("5. ${com.bioos.domain.micro.PlanningPriorities.TEXT}")
        if (exclusions.isNotEmpty()) appendLine("6. WYKLUCZENIA użytkownika — NIE używaj tych produktów ani ich pochodnych: " + exclusions.joinToString("; ") { "${it.kind}: ${it.term}" } + ".")
        appendLine()
        appendLine("FORMAT — wyłącznie jeden obiekt JSON, bez tekstu poza nim:")
        append("""{"name":"nazwa dania","servings":2,"time_min":15,"ingredients":[{"name":"płatki owsiane","amount":80,"unit":"g"},{"name":"sól","amount":null,"unit":null}],"steps":["krok 1 ze wskazówką techniczną","krok 2"],"tips":["wskazówka"]}""")
    }

    fun user(plan: ContextPlan, request: String, extra: String? = null, draftIngredients: String = ""): String = buildString {
        plan.summaryText?.let { appendLine("Streszczenie wcześniejszej części rozmowy: $it"); appendLine() }
        if (plan.recent.isNotEmpty()) {
            appendLine("Ostatnie wiadomości:")
            plan.recent.forEach { appendLine("${if (it.role == ChatRole.USER) "Użytkownik" else "Asystent"}: ${it.text}") }
            appendLine()
        }
        if (draftIngredients.isNotBlank()) appendLine("Aktualne składniki szkicu (kontekst, jeśli dotyczy prośby) — $draftIngredients")
        append("Prośba użytkownika: $request")
        extra?.let { appendLine(); appendLine(); append(it) }
    }

    fun repair(bad: String) = "Poprzednia odpowiedź nie była poprawnym obiektem JSON w wymaganym formacie. Odpowiedz jeszcze raz WYŁĄCZNIE jednym obiektem JSON " +
        "{\"name\":...,\"servings\":...,\"time_min\":...,\"ingredients\":[{\"name\":...,\"amount\":...,\"unit\":...}],\"steps\":[...],\"tips\":[...]}. Poprzednia odpowiedź (pierwsze 300 znaków): ${bad.take(300)}"

    fun excludedNote(terms: List<String>) = "Poprzednia propozycja zawierała produkty z wykluczeń użytkownika (${terms.joinToString()}). Napisz przepis BEZ nich i bez ich pochodnych."
}

object RecipeProposalParser {
    fun parse(raw: String): ProposalParse {
        val a = raw.indexOf('{'); val b = raw.lastIndexOf('}')
        if (a < 0 || b <= a) return ProposalParse.Bad("brak obiektu JSON")
        val o = runCatching { JSONObject(raw.substring(a, b + 1)) }.getOrNull() ?: return ProposalParse.Bad("niepoprawny JSON")
        val name = o.optString("name").trim().take(80)
        if (name.length < 2) return ProposalParse.Bad("brak nazwy dania")
        val ing = o.optJSONArray("ingredients") ?: return ProposalParse.Bad("brak listy składników")
        val ingredients = ArrayList<ProposalIngredient>()
        for (i in 0 until ing.length()) {
            val j = ing.optJSONObject(i) ?: continue
            val n = j.optString("name").trim().take(80); if (n.isEmpty()) continue
            val amount = if (j.has("amount") && !j.isNull("amount")) j.optDouble("amount", Double.NaN).takeIf { it.isFinite() && it > 0.0 && it <= 5000.0 } else null
            val unit = j.optString("unit").trim().takeIf { it.isNotEmpty() && it != "null" }
            ingredients += ProposalIngredient(n, amount, unit)
        }
        if (ingredients.isEmpty()) return ProposalParse.Bad("brak składników")
        fun strings(key: String, max: Int): List<String> = o.optJSONArray(key)?.let { arr -> (0 until arr.length()).map { arr.optString(it).trim() }.filter { it.isNotEmpty() }.take(max) }.orEmpty()
        val steps = strings("steps", RecipeProposalPrompts.MAX_STEPS)
        if (steps.isEmpty()) return ProposalParse.Bad("brak kroków")
        fun int(vararg keys: String, range: IntRange): Int? = keys.firstNotNullOfOrNull { k -> if (o.has(k) && !o.isNull(k)) o.optDouble(k, Double.NaN).takeIf { it.isFinite() }?.toInt()?.takeIf { it in range } else null }
        return ProposalParse.Ok(RecipeProposal(name, int("servings", range = 1..50), int("time_min", "time", range = 1..1440), ingredients.take(RecipeProposalPrompts.MAX_INGREDIENTS), steps, strings("tips", 8)))
    }

    /** Postać do zapisu w wiadomości (wznowienie rozmowy). */
    fun toJson(p: RecipeProposal): JSONObject = JSONObject()
        .put("name", p.name).put("servings", p.servings ?: JSONObject.NULL).put("time_min", p.minutes ?: JSONObject.NULL)
        .put("ingredients", JSONArray().also { a -> p.ingredients.forEach { a.put(JSONObject().put("name", it.name).put("amount", it.amount ?: JSONObject.NULL).put("unit", it.unit ?: JSONObject.NULL)) } })
        .put("steps", JSONArray(p.steps)).put("tips", JSONArray(p.tips))
}

object RecipeProposalChecks {
    /** Składniki (i nazwa dania) z wykluczeń użytkownika — twardy filtr w KODZIE, niezależnie od tego, co zrobił model. */
    fun excluded(p: RecipeProposal, exclusions: List<FoodExclusion>): List<String> {
        if (exclusions.isEmpty()) return emptyList()
        val hits = LinkedHashSet<String>()
        (p.ingredients.map { it.name } + p.name).forEach { n -> ExclusionFilter.matchName(n, exclusions)?.let { hits += it.term } }
        return hits.toList()
    }

    /** Liczby odżywcze w tekście modelu (nazwa, kroki, wskazówki) są usuwane tak samo jak w zwykłym czacie; ilości, czasy i temperatury zostają. */
    fun sanitize(p: RecipeProposal): Pair<RecipeProposal, Int> {
        var removed = 0
        fun s(t: String): String { val g = NumberGuard.sanitize(t); removed += g.removedClauses; return g.text }
        return p.copy(name = s(p.name), steps = p.steps.map(::s), tips = p.tips.map(::s)) to removed
    }

    /** Propozycja jako przepis do tego samego dopasowania i przeliczania miar co wklejony tekst ([RecipeParser.ingredientOf]). */
    fun toParsed(p: RecipeProposal): ParsedRecipe =
        ParsedRecipe(p.name, p.servings, p.minutes, p.ingredients.map { ing -> toParsedIngredient(ing) }, p.steps, emptyList())

    fun toParsedIngredient(ing: ProposalIngredient): ParsedIngredient =
        RecipeParser.ingredientOf(ing.name, ing.line())
}

/** Dopasowanie propozycji do tego, co zostało na dziś (liczy KOD): współczynnik wielkości porcji i opis różnicy. */
object ProposalFit {
    const val MIN_FACTOR = 0.5
    const val MAX_FACTOR = 1.5
    const val NO_CHANGE_BAND = 0.05
    const val LOW_PROTEIN_SHARE = 0.5

    data class Fit(val factor: Double, val changed: Boolean, val kcalBefore: Int, val kcalAfter: Int, val proteinBefore: Int, val proteinAfter: Int, val remKcal: Int, val remProtein: Int, val proteinLow: Boolean, val message: String)

    fun compute(perServingKcal: Double, perServingProtein: Double, remKcal: Int, remProtein: Int): Fit? {
        if (perServingKcal <= 0.0) return null
        if (remKcal <= 0) return Fit(1.0, false, perServingKcal.toInt(), perServingKcal.toInt(), perServingProtein.toInt(), perServingProtein.toInt(), remKcal, remProtein, false,
            "Na dziś nie zostało kalorii do celu — nie zmieniam porcji.")
        val raw = remKcal / perServingKcal
        val f = raw.coerceIn(MIN_FACTOR, MAX_FACTOR)
        val changed = Math.abs(f - 1.0) >= NO_CHANGE_BAND
        val factor = if (changed) f else 1.0
        val kAfter = (perServingKcal * factor).toInt(); val pAfter = (perServingProtein * factor).toInt()
        val low = remProtein > 0 && pAfter < remProtein * LOW_PROTEIN_SHARE
        val msg = buildString {
            if (!changed) append("Porcja już mieści się w tym, co zostało na dziś ($kAfter kcal z $remKcal kcal) — bez zmian.")
            else append("Porcja ${if (factor > 1) "powiększona" else "zmniejszona"} ×${"%.2f".format(Locale.US, factor).replace('.', ',')}: z ${perServingKcal.toInt()} do $kAfter kcal (zostało $remKcal kcal); białko z ${perServingProtein.toInt()} do $pAfter g (zostało $remProtein g).")
            if (changed && raw > MAX_FACTOR) append(" To maksimum zmiany porcji — reszta kalorii zostaje na inny posiłek.")
            if (low) append(" Białka na porcję jest mało względem tego, co zostało — poproś w czacie np. „podmień … na …” (różnicę policzy aplikacja).")
        }
        return Fit(factor, changed, perServingKcal.toInt(), kAfter, perServingProtein.toInt(), pAfter, remKcal, remProtein, low, msg)
    }

    /** Nowa gramatura po skalowaniu (zaokrąglona do 1 g; do 5 g od 100 g). */
    fun scaled(grams: Double, factor: Double): Double {
        val v = grams * factor
        return if (v >= 100.0) Math.round(v / 5.0) * 5.0 else Math.round(v).toDouble()
    }
}

/** Czytelny tekst propozycji (nagłówki i listy) — składany przez KOD z pól strukturalnych, z oznaczeniem „Propozycja AI”. */
object RecipeProposalText {
    const val BADGE = "Propozycja AI — sprawdź przed użyciem"

    fun render(p: RecipeProposal, lineNotes: List<String?> = emptyList(), valuesLine: String? = null): String = buildString {
        appendLine(BADGE)
        appendLine(p.name)
        appendLine(listOfNotNull(p.servings?.let { "Porcje: $it" }, p.minutes?.let { "Czas: ok. $it min" }).joinToString(" • ").ifEmpty { "" })
        appendLine()
        appendLine("Składniki")
        p.ingredients.forEachIndexed { i, ing -> appendLine("• ${ing.display()}${lineNotes.getOrNull(i)?.let { " $it" } ?: ""}") }
        appendLine()
        appendLine("Kroki")
        p.steps.forEachIndexed { i, s -> appendLine("${i + 1}. $s") }
        if (p.tips.isNotEmpty()) { appendLine(); appendLine("Wskazówki"); p.tips.forEach { appendLine("• $it") } }
        valuesLine?.let { appendLine(); append(it) }
    }.trimEnd()
}
