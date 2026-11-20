package com.bioos.domain.kitchen

import com.bioos.domain.products.PolishText
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSearch

/**
 * Polecenia tworzone KODEM, gdy model odpowiedział samym tekstem (pytaniem) i nie wywołał żadnego narzędzia:
 *  • lista składników z ilością w wiadomości użytkownika („50 g olej lub roztopione masło”) — [RuleFallback] (alternatywy dzieli wykonawca);
 *  • sam produkt bez ilości („kakao Deco moreno”) — dodajemy go do szkicu jako „brak ilości” (karta „Podaj ilość”), zamiast tylko pytać tekstem.
 * Nic nie jest zgadywane: produkt bez ilości musi istnieć w bazach, a zdanie nie może być pytaniem ani zawierać liczby.
 */
object CodeCalls {
    private const val MAX_WORDS = 6
    private val NON_PRODUCT = setOf("tak", "nie", "ok", "dobrze", "dzieki", "dziekuje", "czesc", "hej", "dalej", "stop", "zapisz", "cofnij", "anuluj")

    fun fromRules(text: String): List<ToolCall.AddIngredient> = RuleFallback.parse(text).calls

    /** Nazwa produktu, jeśli [text] to wyłącznie nazwa produktu znanego w [known] (ścisłe dopasowanie wszystkich słów); inaczej null. */
    fun bareProduct(text: String, known: List<ProductData>): String? {
        val t = text.trim().trimEnd('.', '!', ',')
        if (t.isEmpty() || '?' in t || t.any { it.isDigit() }) return null
        val words = PolishText.tokens(t)
        if (words.isEmpty() || words.size > MAX_WORDS || words.size == 1 && words[0] in NON_PRODUCT) return null
        return if (ProductSearch.search(t, known, limit = 1, strict = true).isNotEmpty()) t else null
    }
}
