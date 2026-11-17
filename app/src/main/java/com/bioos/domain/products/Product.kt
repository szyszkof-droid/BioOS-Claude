package com.bioos.domain.products

/** Skąd pochodzą wartości produktu. */
object ProductSource {
    /** Wpisane ręcznie przez użytkownika (po potwierdzeniu). */
    const val OWN = "OWN"
    /** Open Food Facts (dane społeczności, bufor offline). */
    const val OFF = "OFF"
    /** Z etykiety (podyktowane/wklejone albo ze zdjęcia) — po obowiązkowym potwierdzeniu liczb. */
    const val LABEL = "LABEL"
    /** Baza startowa: USDA FoodData Central (dane referencyjne pobrane z publicznego pliku USDA). */
    const val USDA = "USDA"

    fun label(source: String): String = when (source) {
        OWN -> "własny"
        OFF -> "Open Food Facts"
        LABEL -> "z etykiety"
        USDA -> "USDA FoodData Central"
        else -> "nieznane źródło"
    }
}

/** Wartości odżywcze NA 100 g. Mikro opcjonalne (null = brak danych, NIE zero). */
data class Nutrients100(
    val kcal: Double,
    val proteinG: Double,
    val fatG: Double,
    val carbsG: Double,
    val fiberG: Double? = null,
    val sodiumMg: Double? = null,
    val potassiumMg: Double? = null,
    val magnesiumMg: Double? = null,
    val zincMg: Double? = null,
    val seleniumMcg: Double? = null,
    val vitaminDIu: Double? = null,
    val omega3Mg: Double? = null
)

/** Produkt w postaci niezależnej od Room (domain/ bez Androida). */
data class ProductData(
    val id: Long = 0L,
    val name: String,
    val brand: String? = null,
    val barcode: String? = null,
    val aliases: List<String> = emptyList(),
    val nutrients: Nutrients100,
    val source: String,
    /** false = dane z zewnątrz (OFF) jeszcze niepotwierdzone przez użytkownika. */
    val confirmed: Boolean = true,
    /** Waga jednej sztuki w gramach (np. 1 jajko = 55 g); null = nie podano. */
    val pieceWeightG: Double? = null
) {
    val displayName: String get() = if (brand.isNullOrBlank()) name else "$name ($brand)"
}
