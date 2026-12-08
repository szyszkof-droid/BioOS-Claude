package com.bioos.domain.products

/**
 * Rodzaj produktu wg tagów kategorii Open Food Facts (`categories_tags`), NIE wg tekstu nazwy: „Hello zelo cola” (Zozole) to żelki (`en:gummi-candies`), więc fraza „cola”
 * (napój) nie może jej trafić, choć nazwa zawiera słowo „cola”. Brak tagów (USDA, produkt własny, stary plik) = „nie wiadomo” — nie wykluczamy.
 */
object ProductCategories {
    private val SWEET_TAGS = setOf(
        "en:candies", "en:confectioneries", "en:gummi-candies", "en:jelly-candies", "en:hard-candies", "en:chewing-gum", "en:lollipops", "en:marshmallows",
        "en:chocolate-candies", "en:sweet-snacks", "en:caramels", "en:licorice"
    )
    private val SOFT_DRINK_TAGS = setOf("en:colas", "en:carbonated-drinks", "en:sodas", "en:soft-drinks", "en:energy-drinks", "en:lemonades", "en:sweetened-beverages", "en:non-alcoholic-beverages", "en:beverages")

    /** Słowa frazy oznaczające NAPÓJ gazowany/bezalkoholowy (lematy złożone, bez ogonków). Rozszerzać tylko na podstawie błędów z użycia (każde z testem regresji). */
    private val DRINK_WORDS = setOf("cola", "pepsi", "sprite", "fanta", "oranzada", "lemoniada", "napoj", "tonic", "7up")
    /** Słowa frazy oznaczające SŁODYCZE. */
    private val SWEET_WORDS = setOf("zelki", "zelek", "zelka", "cukierek", "cukierki", "drazetki", "draze", "lizak", "gummi", "zele", "pianki", "guma")

    fun isSweet(tags: List<String>): Boolean = tags.any { it in SWEET_TAGS }
    fun isSoftDrink(tags: List<String>): Boolean = tags.any { it in SOFT_DRINK_TAGS } && !isSweet(tags)

    fun isDrinkPhrase(tokens: Collection<String>): Boolean = tokens.any { it in DRINK_WORDS } && tokens.none { it in SWEET_WORDS }
    fun isSweetPhrase(tokens: Collection<String>): Boolean = tokens.any { it in SWEET_WORDS }

    /**
     * Czy kandydat o tagach [tags] może odpowiadać frazie o lematach [tokens]: fraza napojowa wyklucza słodycze (i produkty bez tagów napojów, gdy tagi są znane),
     * fraza słodyczowa wymaga słodyczy (gdy tagi są znane). Brak tagów = zgodny (nie zgadujemy).
     */
    fun compatible(tokens: Collection<String>, tags: List<String>): Boolean {
        if (tags.isEmpty()) return true
        return when {
            isDrinkPhrase(tokens) -> !isSweet(tags) && isSoftDrink(tags)
            isSweetPhrase(tokens) -> isSweet(tags)
            else -> true
        }
    }
}
