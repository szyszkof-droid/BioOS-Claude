package com.bioos.domain.products

import org.json.JSONObject
import kotlin.math.abs

/**
 * Szacunek AI wartości na 100 g dla produktu spoza wszystkich baz. WYJĄTEK od zasady „liczby tylko z danych”: wolno, ale wyłącznie przez to osobne,
 * strukturalne zapytanie, z walidacją w kodzie ([AiEstimateValidator]) i zawsze jako produkt ze źródłem [ProductSource.AI_ESTIMATE], „do potwierdzenia”,
 * oznaczony „!” jako możliwy błąd. W tekście odpowiedzi czatu nadal żadnych liczb odżywczych ([com.bioos.domain.kitchen.NumberGuard]).
 */
enum class AiConfidence(val label: String) { LOW("niska"), MEDIUM("średnia"), HIGH("wysoka") }

data class AiEstimate(val name: String, val brand: String?, val nutrients: Nutrients100, val confidence: AiConfidence)

/** Parametry walidacji (jedno miejsce). Tolerancja: |kcal − (4·B + 4·W + 9·T)| ≤ max([kcalTolerancePct] × obliczone, [kcalToleranceAbs]). */
data class AiEstimateParams(val kcalTolerancePct: Double = 0.20, val kcalToleranceAbs: Double = 25.0)

object AiEstimatePrompts {
    const val SYSTEM = "Jesteś asystentem żywieniowym. Podajesz WYŁĄCZNIE przybliżone wartości odżywcze na 100 g wskazanego produktu spożywczego, jako JSON. " +
        "Format: {\"kcal\":liczba,\"bialko_g\":liczba,\"tluszcz_g\":liczba,\"weglowodany_g\":liczba,\"blonnik_g\":liczba lub null,\"pewnosc\":\"niska\"|\"srednia\"|\"wysoka\"}. " +
        "Jeśli nie rozpoznajesz produktu, zwróć {\"nieznany\":true}. Nie dodawaj żadnego innego tekstu. Nie zgaduj na siłę: niska pewność jest dopuszczalna."

    fun user(name: String, brand: String?): String =
        "Produkt: ${name.trim()}" + (brand?.trim()?.takeIf { it.isNotEmpty() }?.let { ", marka: $it" } ?: "") + ". Wartości na 100 g."
}

sealed class AiEstimateParse {
    data class Ok(val estimate: AiEstimate) : AiEstimateParse()
    object Unknown : AiEstimateParse()
    data class Bad(val reason: String) : AiEstimateParse()
}

object AiEstimateParser {
    fun parse(name: String, brand: String?, raw: String): AiEstimateParse {
        val start = raw.indexOf('{'); val end = raw.lastIndexOf('}')
        if (start < 0 || end <= start) return AiEstimateParse.Bad("odpowiedź nie jest JSON-em")
        val o = runCatching { JSONObject(raw.substring(start, end + 1)) }.getOrNull() ?: return AiEstimateParse.Bad("odpowiedź nie jest poprawnym JSON-em")
        if (o.optBoolean("nieznany", false)) return AiEstimateParse.Unknown
        fun num(key: String): Double? = if (o.has(key) && !o.isNull(key)) o.optDouble(key, Double.NaN).takeIf { it.isFinite() } else null
        val kcal = num("kcal"); val p = num("bialko_g"); val f = num("tluszcz_g"); val c = num("weglowodany_g")
        if (kcal == null || p == null || f == null || c == null) return AiEstimateParse.Bad("brak wymaganych pól (kcal, białko, tłuszcz, węglowodany)")
        val conf = when (o.optString("pewnosc").lowercase()) {
            "wysoka" -> AiConfidence.HIGH; "srednia", "średnia" -> AiConfidence.MEDIUM; else -> AiConfidence.LOW
        }
        return AiEstimateParse.Ok(AiEstimate(name.trim(), brand?.trim()?.takeIf { it.isNotEmpty() }, Nutrients100(kcal, p, f, c, fiberG = num("blonnik_g")), conf))
    }
}

sealed class AiEstimateCheck {
    object Ok : AiEstimateCheck()
    data class Rejected(val reason: String) : AiEstimateCheck()
}

object AiEstimateValidator {
    fun validate(e: AiEstimate, params: AiEstimateParams = AiEstimateParams()): AiEstimateCheck {
        val n = e.nutrients
        val range = ProductValidation.check(e.name, n)
        if (!range.ok) return AiEstimateCheck.Rejected("wartości poza rozsądnym zakresem (${range.errors.first()})")
        if (n.kcal <= 0.0 && n.proteinG + n.fatG + n.carbsG > 1.0) return AiEstimateCheck.Rejected("kcal równe 0 przy niezerowych makroskładnikach")
        val calc = 4 * n.proteinG + 4 * n.carbsG + 9 * n.fatG
        val tolerance = maxOf(params.kcalTolerancePct * calc, params.kcalToleranceAbs)
        if (abs(n.kcal - calc) > tolerance) {
            return AiEstimateCheck.Rejected("niespójne: ${n.kcal.toInt()} kcal, a z makroskładników wychodzi ok. ${calc.toInt()} kcal")
        }
        return AiEstimateCheck.Ok
    }
}
