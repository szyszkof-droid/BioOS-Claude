package com.bioos.domain.dishes

import com.bioos.domain.products.PolishText
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream

/** Limity pobierania strony z przepisem (tylko na polecenie użytkownika, jedna strona, bez crawlowania). */
object PageLimits {
    const val MAX_BYTES = 2_000_000          // ok. 2 MB
    const val CONNECT_TIMEOUT_S = 10L
    const val READ_TIMEOUT_S = 15L
    const val CALL_TIMEOUT_S = 25L
    /** Do AI idzie najwyżej tyle znaków tekstu strony (reszta jest ucinana już w [RecipePrompts]); dłuższy tekst przycina [PageText.fit] wokół przepisu. */
    const val MAX_PAGE_TEXT = 30_000
}

sealed class LinkCheck {
    data class Ok(val url: String) : LinkCheck()
    data class Rejected(val message: String) : LinkCheck()
}

/** Adres z udostępnienia/wklejenia + reguły: tylko https, bez serwisów wymagających logowania (bez prób obchodzenia). */
object LinkPolicy {
    private val URL = Regex("""https?://[^\s<>"')\]]+""", RegexOption.IGNORE_CASE)
    private val SOCIAL = listOf("instagram.com", "tiktok.com", "facebook.com", "fb.com", "fb.watch", "fb.me", "threads.net", "x.com", "twitter.com")
    private val LOGIN_WORDS = listOf("login", "signin", "sign-in", "sign_in", "logowanie", "zaloguj", "accounts.google", "/auth/", "/oauth")

    const val SOCIAL_MESSAGE = "Ten serwis wymaga logowania, więc nie pobiorę z niego przepisu. Wklej opis lub tekst przepisu albo zrzut ekranu (obsługa zrzutów — wkrótce)."
    const val LOGIN_MESSAGE = "Ta strona wymaga logowania (albo blokuje pobieranie) — nie próbuję tego obchodzić. Wklej tekst przepisu albo zrzut ekranu (obsługa zrzutów — wkrótce)."

    /** Pierwszy adres URL w tekście (z udostępnienia często „Zobacz przepis: https://… ”). Końcowa interpunkcja jest odcinana. */
    fun firstUrl(text: String): String? = URL.find(text)?.value?.trimEnd('.', ',', ';', ':', '!', '?')

    fun host(url: String): String? = Regex("""^https?://([^/:?#]+)""", RegexOption.IGNORE_CASE).find(url)?.groupValues?.get(1)?.lowercase()

    fun isSocial(url: String): Boolean = host(url)?.let { h -> SOCIAL.any { h == it || h.endsWith(".$it") } } == true

    fun check(input: String): LinkCheck {
        val url = firstUrl(input.trim()) ?: return LinkCheck.Rejected("Nie widzę w tym tekście adresu strony. Wklej adres zaczynający się od https://")
        if (url.startsWith("http://", ignoreCase = true)) return LinkCheck.Rejected("Pobieram tylko strony z szyfrowaniem (https://). Ten adres zaczyna się od http:// — otwórz stronę w przeglądarce i wklej tekst przepisu.")
        if (isSocial(url)) return LinkCheck.Rejected(SOCIAL_MESSAGE)
        return LinkCheck.Ok(url)
    }

    /** Czy adres po przekierowaniach wygląda na stronę logowania. */
    fun looksLikeLogin(finalUrl: String): Boolean = finalUrl.lowercase().let { u -> isSocial(u) || LOGIN_WORDS.any { it in u } }
}

/** Bezpieczne czytanie odpowiedzi z limitem rozmiaru (czysta funkcja — testowalna bez sieci). null = przekroczono limit. */
object BoundedRead {
    fun read(stream: InputStream, max: Int = PageLimits.MAX_BYTES): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val n = stream.read(buf)
            if (n < 0) break
            total += n
            if (total > max) return null
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    /** Kodowanie: z nagłówka, a gdy brak — z <meta charset>; domyślnie UTF-8. */
    fun decode(bytes: ByteArray, headerCharset: String?): String {
        val cs = headerCharset?.let { runCatching { charset(it) }.getOrNull() }
            ?: Regex("""(?i)<meta[^>]+charset\s*=\s*["']?([\w-]+)""").find(String(bytes, 0, minOf(bytes.size, 4096), Charsets.ISO_8859_1))?.groupValues?.get(1)?.let { runCatching { charset(it) }.getOrNull() }
            ?: Charsets.UTF_8
        return String(bytes, cs)
    }
}

sealed class FetchResult {
    data class Ok(val html: String, val finalUrl: String) : FetchResult()
    data class Failed(val message: String) : FetchResult()
}

/** Dane przepisu ze znaczników schema.org (JSON-LD). */
data class StructuredRecipe(
    val name: String,
    val ingredients: List<String>,
    val steps: List<String>,
    val portions: Int?,
    val minutes: Int?
)

object HtmlText {
    private val ENTITY = Regex("""&(#x?[0-9a-fA-F]+|[a-zA-Z]+);""")
    private val NAMED = mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ", "ndash" to "–", "mdash" to "—", "frac12" to "½", "frac14" to "¼", "frac34" to "¾",
        "deg" to "°", "hellip" to "…", "rsquo" to "’", "lsquo" to "‘", "ldquo" to "“", "rdquo" to "”", "times" to "×")

    fun decode(s: String): String = ENTITY.replace(s) { m ->
        val e = m.groupValues[1]
        when {
            e.startsWith("#x") || e.startsWith("#X") -> e.drop(2).toIntOrNull(16)?.let { String(Character.toChars(it)) } ?: m.value
            e.startsWith("#") -> e.drop(1).toIntOrNull()?.let { String(Character.toChars(it)) } ?: m.value
            else -> NAMED[e.lowercase()] ?: m.value
        }
    }

    /** Tekst z fragmentu HTML (bez znaczników, z zakodowanymi znakami), spacje zwinięte. */
    fun plain(s: String): String = decode(s.replace(Regex("(?i)<br\\s*/?>|</p>|</li>|</div>|</h[1-6]>"), "\n").replace(Regex("<[^>]+>"), ""))
        .lines().joinToString("\n") { it.replace(Regex("\\s+"), " ").trim() }.lines().filter { it.isNotEmpty() }.joinToString("\n")
}

object IsoDuration {
    private val RE = Regex("""^P(?:(\d+)D)?(?:T(?:(\d+)H)?(?:(\d+)M)?(?:(\d+(?:\.\d+)?)S)?)?$""", RegexOption.IGNORE_CASE)
    /** „PT1H30M” → 90, „P0DT45M” → 45, „PT90M” → 90; nieczytelne albo 0 → null. */
    fun minutes(s: String?): Int? {
        val m = RE.find(s?.trim().orEmpty()) ?: return null
        val d = m.groupValues[1].toIntOrNull() ?: 0; val h = m.groupValues[2].toIntOrNull() ?: 0; val mi = m.groupValues[3].toIntOrNull() ?: 0
        val sec = m.groupValues[4].toDoubleOrNull() ?: 0.0
        val total = d * 1440 + h * 60 + mi + if (sec >= 30) 1 else 0
        return total.takeIf { it in 1..1440 * 3 }
    }
}

object YieldParser {
    private val NUM = Regex("""(\d{1,3})(?:\s*[-–—]\s*(\d{1,3}))?""")
    /** „4”, „4 servings”, „8-10 sztuk”, „Makes 12 pancakes” → liczba (przy zakresie dolna wartość), 1..50; inaczej null. */
    fun portions(raw: String?): Int? {
        val m = NUM.find(raw.orEmpty()) ?: return null
        val lo = m.groupValues[1].toIntOrNull() ?: return null
        val hi = m.groupValues[2].toIntOrNull()
        return (if (hi != null) minOf(lo, hi) else lo).takeIf { it in 1..50 }
    }
}

object JsonLdRecipe {
    private val SCRIPT = Regex("""(?is)<script[^>]*type\s*=\s*["']?application/ld\+json["']?[^>]*>(.*?)</script>""")

    /** Pierwszy przepis ze znaczników JSON-LD strony (pojedynczy obiekt, tablica, @graph, zagnieżdżenia) albo null. */
    fun find(html: String): StructuredRecipe? {
        for (m in SCRIPT.findAll(html)) {
            val raw = m.groupValues[1].trim().removePrefix("<![CDATA[").removeSuffix("]]>").trim()
            val root: Any = runCatching { JSONObject(raw) }.getOrNull() ?: runCatching { JSONArray(raw) }.getOrNull() ?: continue
            findRecipe(root, 0)?.let { toStructured(it)?.let { r -> return r } }
        }
        return null
    }

    private fun isRecipe(o: JSONObject): Boolean {
        val t = o.opt("@type")
        val types = when (t) { is String -> listOf(t); is JSONArray -> (0 until t.length()).map { t.optString(it) }; else -> emptyList() }
        return types.any { it == "Recipe" || it.endsWith("/Recipe") }
    }

    private fun findRecipe(node: Any?, depth: Int): JSONObject? {
        if (depth > 5) return null
        when (node) {
            is JSONArray -> for (i in 0 until node.length()) findRecipe(node.opt(i), depth + 1)?.let { return it }
            is JSONObject -> {
                if (isRecipe(node)) return node
                for (key in listOf("@graph", "mainEntity", "mainEntityOfPage", "itemListElement", "hasPart")) findRecipe(node.opt(key), depth + 1)?.let { return it }
            }
        }
        return null
    }

    private fun str(v: Any?): String? = when (v) {
        is String -> HtmlText.plain(v).takeIf { it.isNotBlank() }
        is JSONArray -> (0 until v.length()).firstNotNullOfOrNull { str(v.opt(it)) }
        is JSONObject -> str(v.opt("text") ?: v.opt("name"))
        is Number -> v.toString()
        else -> null
    }

    private fun instructions(v: Any?, out: MutableList<String>, depth: Int = 0) {
        if (depth > 4) return
        when (v) {
            is String -> HtmlText.plain(v).lines().map { it.trim().trimStart('-', '•', '*').trim() }.filter { it.isNotEmpty() }.forEach { out += it.replace(Regex("^\\d+[.)]\\s*"), "") }
            is JSONArray -> for (i in 0 until v.length()) instructions(v.opt(i), out, depth + 1)
            is JSONObject -> {
                val items = v.opt("itemListElement")
                if (items != null) instructions(items, out, depth + 1)       // HowToSection / ItemList
                else (v.opt("text") ?: v.opt("name"))?.let { instructions(it, out, depth + 1) }   // HowToStep / HowToDirection
            }
        }
    }

    private fun toStructured(o: JSONObject): StructuredRecipe? {
        val name = str(o.opt("name"))?.take(80) ?: return null
        val ing = ArrayList<String>()
        when (val v = o.opt("recipeIngredient") ?: o.opt("ingredients")) {
            is JSONArray -> for (i in 0 until v.length()) str(v.opt(i))?.let { ing += cleanWpOf(it.replace(Regex("\\s+"), " ")) }
            is String -> v.lines().map { cleanWpOf(HtmlText.plain(it)) }.filter { it.isNotBlank() }.forEach { ing += it }
        }
        if (ing.isEmpty()) return null
        val steps = ArrayList<String>(); instructions(o.opt("recipeInstructions"), steps)
        val prep = IsoDuration.minutes(o.optString("prepTime")); val cook = IsoDuration.minutes(o.optString("cookTime")); val total = IsoDuration.minutes(o.optString("totalTime"))
        val minutes = total ?: if (prep != null || cook != null) (prep ?: 0) + (cook ?: 0) else null
        return StructuredRecipe(name, ing.take(80), steps.take(RecipeMetaCodec.MAX_STEPS), YieldParser.portions(str(o.opt("recipeYield"))), minutes?.takeIf { it in 1..1440 })
    }

    /** Wtyczki WordPress na polskich blogach (WP Recipe Maker) wstawiają „of” po jednostce („200 g of ryż”, „2 szczypty of sól”, „1 szt. of cebula”). */
    private val WP_PL_OF = Regex(
        """(?i)(?<=\b(?:g|kg|dag|dkg|ml|l|szt\.?|sztuk[ai]?|łyżk[ai]|lyzk[ai]|łyżek|lyzek|łyżeczk[ai]|lyzeczk[ai]|łyżeczek|lyzeczek|szklank[ai]|szklanek|szczypt[ay]?|opakowani[ea]|puszk[ai]|puszek|ząbk[ai]|zabk[ai]|ząbek|zabek|plastr[y]?|plasterk[i]?|garść|garsci|garści|pęczek|peczek|pęczki|peczki|kostk[ai])\s)of\s+"""
    )
    internal fun cleanWpOf(line: String): String = WP_PL_OF.replace(line, "")
}

/** Awaryjnie, gdy strona nie ma JSON-LD: główny tekst strony (artykuł/main/body) bez skryptów, menu i stopek. */
object PageText {
    private val DROP = Regex("""(?is)<(script|style|noscript|svg|nav|header|footer|aside|form|iframe)[^>]*>.*?</\1>|<!--.*?-->""")
    private val MAIN = listOf(Regex("""(?is)<article[^>]*>(.*?)</article>"""), Regex("""(?is)<main[^>]*>(.*?)</main>"""), Regex("""(?is)<body[^>]*>(.*?)</body>"""))

    fun extract(html: String): String {
        val cleaned = DROP.replace(html, " ")
        val body = MAIN.firstNotNullOfOrNull { re -> re.find(cleaned)?.groupValues?.get(1)?.takeIf { it.length > 200 } } ?: cleaned
        return fit(trimBoilerplate(HtmlText.plain(body)))
    }

    /**
     * Nagłówek listy składników w osobnej linii („Składniki”, „Składniki (na 4 porcje):”, „Składniki na ciasto:”, „Ingredients”, „Ingredients for the sauce”)
     * — początek właściwego przepisu. Zdanie we wstępie („Składniki oraz przepis podaję poniżej.”) nim nie jest.
     */
    private val RECIPE_START = Regex("""(?im)^[ \t]*(?:sk[łl]adniki|potrzebne sk[łl]adniki|lista sk[łl]adnik[óo]w|ingredients|ingredient list)(?:[ \t]+(?:na|do|for)[ \t][^\n:.]{1,40})?[ \t]*(?:\([^)\n]{0,60}\))?[ \t]*:?[ \t]*$""")
    /** Początek strony (tytuł, nagłówek) zachowany przy przycinaniu długiego wpisu. */
    private const val HEAD_KEEP = 1_500
    /** Tyle tekstu przed nagłówkiem składników zostaje w oknie (nazwa przepisu, porcje, czas). */
    private const val BEFORE_START = 2_000
    private const val GAP = "\n…\n"

    /** Nagłówek sekcji przygotowania — jego bliskość potwierdza, że nagłówek składników otwiera właściwy przepis. */
    private val PREP_START = Regex("""(?im)^[ \t]*(?:przygotowanie|spos[óo]b przygotowania|wykonanie|instrukcj\p{L}*|instructions|directions|method|preparation)[ \t]*:?[ \t]*$""")
    /** Tyle niepustych linii po nagłówku liczymy jako „jego” listę składników. */
    private const val SCORE_LINES = 40
    /** W takim zasięgu po nagłówku szukamy sekcji przygotowania. */
    private const val PREP_WINDOW = 8_000

    /**
     * Początek właściwego przepisu spośród WSZYSTKICH nagłówków składników: ocena = liczba linii z ilością tuż pod nagłówkiem
     * (jak w [RecipeCompleteness.ingredientLines]) + bliska sekcja przygotowania. Pozycja ze spisu treści („Składniki” → „Przygotowanie” → wstęp)
     * nie ma pod sobą składników i przegrywa. Wybierany jest pierwszy nagłówek z oceną co najmniej połowy najlepszej (podsekcje „na ciasto” / „na krem”
     * zostają razem); bez żadnej listy — jak dotąd pierwszy nagłówek.
     */
    private fun recipeStart(text: String): Int? {
        val starts = RECIPE_START.findAll(text).toList()
        if (starts.isEmpty()) return null
        val scores = starts.map { m ->
            val from = m.range.last + 1
            val lines = text.substring(from, minOf(text.length, from + 6_000)).lines().map { it.trim() }.filter { it.isNotEmpty() }.take(SCORE_LINES)
            val ingredients = RecipeCompleteness.ingredientLines(lines.joinToString("\n")).size
            val prep = ingredients > 0 && PREP_START.containsMatchIn(text.substring(from, minOf(text.length, from + PREP_WINDOW)))
            ingredients * 2 + (if (prep) 1 else 0)
        }
        val best = scores.max()
        if (best <= 0) return starts.first().range.first
        return starts[scores.indexOfFirst { it > 0 && it * 2 >= best }].range.first
    }

    /**
     * Tekst w limicie [PageLimits.MAX_PAGE_TEXT]. Długi wpis blogowy ma przepis dopiero po długim wstępie: zamiast ucinać koniec
     * (i przepis), zostaje początek strony z tytułem, a okno tekstu zaczyna się tuż przed właściwym nagłówkiem składników ([recipeStart]:
     * nie pozycja ze spisu treści, tylko nagłówek z listą składników pod spodem). Bez takiego nagłówka — jak dotąd początek tekstu do limitu.
     */
    fun fit(text: String, max: Int = PageLimits.MAX_PAGE_TEXT): String {
        if (text.length <= max) return text
        val start = recipeStart(text) ?: return text.take(max)
        if (start <= max / 2) return text.take(max) // nagłówek w pierwszej połowie limitu: po nim zostaje co najmniej połowa limitu
        val head = text.take(HEAD_KEEP)
        val from = (start - BEFORE_START).coerceAtLeast(head.length)
        val window = text.substring(from, minOf(text.length, from + max - head.length - GAP.length))
        return head + GAP + window
    }

    /** Linie, od których zaczyna się „ogon” strony (zachęty, polecane wpisy, komentarze, reklamy) — wszystko od nich w dół jest odcinane. */
    private val TAIL = Regex(
        """(?i)^(zobacz też|zobacz także|podobne (przepisy|wpisy)|powiązane( wpisy| przepisy)?|polecane|czytaj (też|także|więcej)|komentarze|dodaj komentarz|zostaw komentarz|napisz komentarz|leave a (reply|comment)|related( posts| recipes)?|you may also like|more recipes|wyślij link do przepisu.*|.*postaw mi kawę.*|.*buy me a coffee.*|ebooki.*|zapisz się.*|newsletter.*|udostępnij.*|share this.*|przepisy z tej kategorii.*)$"""
    )
    /** Pojedyncze linie szumu (autor, data, liczba komentarzy, przyciski udostępniania). */
    private val NOISE = Regex("""(?i)^(by|przez|autor:?)\s+\S+.*|^on\s+\d.*|^\d+\s+komentarz\p{L}*$|^(share|udostępnij|pin|tweet|print|drukuj|zapisz|save)$|^[:.\s]*$""")
    private const val MIN_KEEP = 200

    fun trimBoilerplate(text: String): String {
        val lines = text.lines()
        var cut = lines.size; var seen = 0
        for ((i, l) in lines.withIndex()) {
            if (seen >= MIN_KEEP && TAIL.matches(l.trim())) { cut = i; break }
            seen += l.length + 1
        }
        return lines.take(cut).filterNot { NOISE.matches(it.trim()) }.joinToString("\n").trim()
    }
}

/** Nazwa składnika z linii przepisu („1 1/2 cups all-purpose flour, sifted” → „all-purpose flour”) — do dopasowania do bazy; ilość czyta [QuantityParser] z całej linii. */
object IngredientLine {
    internal val UNITS = setOf("g", "kg", "dag", "dkg", "ml", "l", "szklanka", "szklanki", "szklanek", "lyzka", "lyzki", "lyzek", "lyzeczka", "lyzeczki", "lyzeczek", "szczypta", "szczypte", "szczypty", "szczypt", "szczyptach", "pol", "opakowanie",
        "garsc", "garsci", "plaster", "plastry", "plastrow", "plasterki", "zabek", "zabki", "zabkow", "cup", "cups", "tbsp", "tbs", "tablespoon", "tablespoons", "tsp", "teaspoon", "teaspoons", "oz", "ounce", "ounces", "lb", "lbs", "pound", "pounds",
        "stick", "sticks", "can", "cans", "pinch", "dash", "large", "medium", "small", "of", "a", "an", "about", "ok", "okolo", "optional", "optionally", "opcjonalnie", "fl", "duze", "duzy", "duza", "srednie", "sredni", "mala", "male", "maly", "pkg", "package", "packages", "to", "do", "or", "lub",
        // polskie jednostki i opakowania z ustrukturyzowanych źródeł („800 Gramy Mięso Mielone”, „1 Sztuka Marchewka”, „2 Łodygi Seler naciowy”); „liść/liście” zostają — to część nazwy („liść laurowy”)
        "gram", "gramy", "gramow", "sztuka", "sztuki", "sztuk", "szt", "kubek", "kubki", "kubkow", "lodyga", "lodygi", "lodyg", "ziarenko", "ziarenka", "ziarno", "ziarna", "ziaren", "troche", "odrobina", "odrobine",
        "kostka", "kostki", "puszka", "puszki", "puszek", "sloik", "sloiki", "galazka", "galazki", "peczek", "peczki", "kawalek", "kawalki", "paczka", "paczki", "torebka", "torebki", "saszetka", "saszetki", "kilka", "kilku",
        "litr", "litry", "litrow", "mililitr", "mililitry", "kilogram", "kilogramy", "dekagram", "dekagramy", "plasterek", "porcja", "porcje", "glowka", "glowki")
    private val NUMBERISH = Regex("""^[\d/.,½¼¾⅓⅔⅛-]+$""")

    /** Nazwa składnika: klasy reguł w [IngredientNameRules] (przypisy, ceny, nawiasy, uwagi, „do smaku”, opisy przygotowania, liczby/zakresy/miary na początku). */
    fun nameOf(line: String): String = IngredientNameRules.nameOf(line, UNITS)
}
