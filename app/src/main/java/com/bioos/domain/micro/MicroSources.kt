package com.bioos.domain.micro

import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSearch
import com.bioos.domain.products.ProductSource
import org.json.JSONObject

/** Parametry uzupełniania mikro (jedno miejsce; bez nazw modeli i cen). */
data class MicroFillParams(
    /** Maks. liczba zapytań AI na dobę (licznik z tabeli `micro_fill_log`). */
    val dailyAiLimit: Int = 30,
    /** Wartość AI musi mieścić się w [wartość_z_kategorii / f, wartość_z_kategorii · f], jeśli kategoria USDA ma tę wartość. */
    val categoryFactor: Double = 3.0,
    /** Kategoria USDA jest „bliska”, gdy kcal produktu/kcal kategorii mieści się w [min, max] (albo różnica ≤ [kcalAbs]). */
    val kcalRatioMin: Double = 0.6, val kcalRatioMax: Double = 1.67, val kcalAbs: Double = 60.0,
    /** Minimalny wynik dopasowania nazwy do kategorii USDA ([ProductSearch]). */
    val minCategoryScore: Double = 0.6,
    /** Szacunek kosztu: przybliżona liczba tokenów jednego zapytania (nazwa i marka w górę, JSON w dół). */
    val approxTokensPerQuery: Int = 600
)

/** Open Food Facts: wartości mikro z JSON-a `api/v2/product/{kod}` (OFF podaje gramy na 100 g → przeliczenie na jednostki aplikacji). */
object OffMicros {
    private data class Spec(val key: String, val micro: Micro, val factor: Double)
    private val specs = listOf(
        Spec("fiber_100g", Micro.FIBER, 1.0), Spec("sodium_100g", Micro.SODIUM, 1000.0), Spec("potassium_100g", Micro.POTASSIUM, 1000.0),
        Spec("magnesium_100g", Micro.MAGNESIUM, 1000.0), Spec("zinc_100g", Micro.ZINC, 1000.0), Spec("selenium_100g", Micro.SELENIUM, 1_000_000.0),
        Spec("vitamin-d_100g", Micro.VITAMIN_D, 1_000_000.0 * 40.0), // g → µg → IU (1 µg = 40 IU)
        Spec("omega-3-fat_100g", Micro.OMEGA3, 1000.0), Spec("iron_100g", Micro.IRON, 1000.0), Spec("calcium_100g", Micro.CALCIUM, 1000.0),
        Spec("phosphorus_100g", Micro.PHOSPHORUS, 1000.0), Spec("vitamin-b12_100g", Micro.VITAMIN_B12, 1_000_000.0),
        Spec("vitamin-c_100g", Micro.VITAMIN_C, 1000.0), Spec("vitamin-e_100g", Micro.VITAMIN_E, 1000.0), Spec("vitamin-b9_100g", Micro.FOLATE, 1_000_000.0)
    )

    fun parse(json: String): Map<Micro, MicroCandidate> {
        val n = runCatching { JSONObject(json) }.getOrNull()?.optJSONObject("product")?.optJSONObject("nutriments") ?: return emptyMap()
        val out = LinkedHashMap<Micro, MicroCandidate>()
        for (s in specs) {
            if (!n.has(s.key) || n.isNull(s.key)) continue
            val v = n.optDouble(s.key, Double.NaN).takeIf { it.isFinite() }?.times(s.factor) ?: continue
            val c = MicroCandidate(v, MicroSource.OFF, MicroConfidence.HIGH)
            if (MicroMerge.acceptable(s.micro, c)) out[s.micro] = c
        }
        return out
    }
}

/** Najbliższa kategoria w bazie startowej USDA (po nazwie), z kontrolą spójności kcal — inaczej null (nie zgadujemy kategorii). */
data class CategoryMatch(val usda: ProductData, val values: Map<Micro, MicroCandidate>)

object UsdaCategory {
    fun nearest(target: ProductData, usda: List<ProductData>, params: MicroFillParams = MicroFillParams()): CategoryMatch? {
        val pool = usda.filter { it.source == ProductSource.USDA && it.id != target.id }
        if (pool.isEmpty()) return null
        // cała nazwa, a gdy nic nie pasuje — coraz krótszy początek nazwy („Mleko 2% UHT” → „mleko 2” → „mleko”): kategoria to rodzaj produktu, nie wariant
        val tokens = com.bioos.domain.products.PolishText.tokens(target.name)
        val queries = (tokens.size downTo 1).map { k -> tokens.take(k).joinToString(" ") }.ifEmpty { listOf(target.name) }
        val hit = queries.firstNotNullOfOrNull { q ->
            ProductSearch.search(q, pool, 5).firstOrNull { it.score >= params.minCategoryScore && kcalClose(target, it.product, params) }
        } ?: return null
        val values = LinkedHashMap<Micro, MicroCandidate>()
        for (m in Micro.ALL) {
            val v = MicroProfile.slot(hit.product, m).value ?: continue
            val c = MicroCandidate(v, MicroSource.USDA_CATEGORY, MicroConfidence.MEDIUM)
            if (MicroMerge.acceptable(m, c)) values[m] = c
        }
        return if (values.isEmpty()) null else CategoryMatch(hit.product, values)
    }

    fun kcalClose(a: ProductData, b: ProductData, p: MicroFillParams): Boolean {
        val x = a.nutrients.kcal; val y = b.nutrients.kcal
        if (kotlin.math.abs(x - y) <= p.kcalAbs) return true
        if (y <= 0.0) return false
        return (x / y) in p.kcalRatioMin..p.kcalRatioMax
    }
}

/** Szacunek AI mikro: JEDNO zapytanie na produkt (wszystkie brakujące składniki naraz); wysyłana jest tylko nazwa i marka. */
object MicroAiPrompts {
    const val SYSTEM = "Jesteś asystentem żywieniowym. Podajesz WYŁĄCZNIE przybliżone zawartości mikroelementów w 100 g wskazanego produktu spożywczego, jako JSON, " +
        "i tylko dla produktów o dobrze znanym profilu (np. mleko, jajka, ryż, banan). Format: {\"znany_profil\":true|false,\"pewnosc\":\"niska\"|\"srednia\"|\"wysoka\"," +
        "\"uzasadnienie\":\"jedno krótkie zdanie\",\"wartosci\":{\"<klucz>\":liczba lub null}}. Podaj tylko żądane klucze; jeśli nie znasz wartości, daj null. " +
        "Nigdy nie wpisuj 0 jako domyślnej. Jeśli nie rozpoznajesz produktu albo jego skład bardzo różni się między wariantami, zwróć {\"znany_profil\":false}. Żadnego innego tekstu."

    fun user(name: String, brand: String?, missing: List<Micro>): String =
        "Produkt: ${name.trim()}" + (brand?.trim()?.takeIf { it.isNotEmpty() }?.let { ", marka: $it" } ?: "") +
            ". Wartości na 100 g dla kluczy (jednostka): " + missing.joinToString(", ") { "${it.key} (${it.unit})" } + "."
}

sealed class MicroAiParse {
    data class Ok(val confidence: MicroConfidence, val reason: String, val values: Map<Micro, Double>) : MicroAiParse()
    object UnknownProfile : MicroAiParse()
    data class Bad(val reason: String) : MicroAiParse()
}

object MicroAiParser {
    fun parse(raw: String, requested: List<Micro>): MicroAiParse {
        val a = raw.indexOf('{'); val b = raw.lastIndexOf('}')
        if (a < 0 || b <= a) return MicroAiParse.Bad("odpowiedź nie jest JSON-em")
        val o = runCatching { JSONObject(raw.substring(a, b + 1)) }.getOrNull() ?: return MicroAiParse.Bad("odpowiedź nie jest poprawnym JSON-em")
        if (!o.optBoolean("znany_profil", false)) return MicroAiParse.UnknownProfile
        val conf = when (o.optString("pewnosc").lowercase()) {
            "wysoka" -> MicroConfidence.HIGH; "srednia", "średnia" -> MicroConfidence.MEDIUM; else -> MicroConfidence.LOW
        }
        val reason = o.optString("uzasadnienie").trim()
        val vals = o.optJSONObject("wartosci") ?: return MicroAiParse.Bad("brak pola „wartosci”")
        val out = LinkedHashMap<Micro, Double>()
        for (m in requested) {
            if (!vals.has(m.key) || vals.isNull(m.key)) continue
            val v = vals.optDouble(m.key, Double.NaN).takeIf { it.isFinite() } ?: continue
            out[m] = v
        }
        return MicroAiParse.Ok(conf, reason, out)
    }
}

/** Walidacja szacunku AI w kodzie: niska pewność, brak uzasadnienia, wartość spoza zakresu / zero / sprzeczna z kategorią USDA → nie zapisujemy (zostaje NULL). */
object MicroAiValidator {
    fun validate(parsed: MicroAiParse.Ok, category: Map<Micro, MicroCandidate>?, params: MicroFillParams = MicroFillParams()): Map<Micro, MicroCandidate> {
        if (parsed.confidence == MicroConfidence.LOW) return emptyMap()
        if (parsed.reason.isBlank()) return emptyMap()
        val out = LinkedHashMap<Micro, MicroCandidate>()
        for ((m, v) in parsed.values) {
            val c = MicroCandidate(v, MicroSource.AI_ESTIMATE, parsed.confidence)
            if (!MicroMerge.acceptable(m, c)) continue
            val ref = category?.get(m)?.value
            if (ref != null && ref > 0.0 && (v < ref / params.categoryFactor || v > ref * params.categoryFactor)) continue
            out[m] = c
        }
        return out
    }
}
