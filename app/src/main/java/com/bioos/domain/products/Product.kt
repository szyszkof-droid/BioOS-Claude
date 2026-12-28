package com.bioos.domain.products

/** Skąd pochodzą wartości produktu. */
object ProductSource {
    /** Wpisane ręcznie przez użytkownika (po potwierdzeniu). */
    const val OWN = "OWN"
    /** Open Food Facts (dane społeczności, bufor offline). */
    const val OFF = "OFF"
    /** Z etykiety (podyktowane/wklejone albo ze zdjęcia) — po obowiązkowym potwierdzeniu liczb. */
    const val LABEL = "LABEL"
    /** Ze zdjęć etykiety (OCR na telefonie i/lub AI) po obowiązkowym potwierdzeniu liczb z opakowaniem; pewność per pole w tabeli mikro. */
    const val LABEL_PHOTO = "LABEL_PHOTO"
    /** Baza startowa: USDA FoodData Central (dane referencyjne pobrane z publicznego pliku USDA). */
    const val USDA = "USDA"
    /** Starter row with user-confirmed nutrition. Refresh measures without replacing the label. */
    const val USDA_EDITED = "USDA_EDITED"
    /** Matvaretabellen (Mattilsynet, CC BY 4.0): europejskie dane referencyjne, zwalidowane kodem. */
    const val MATVARE = "MATVARE"
    /** CIQUAL 2020 (ANSES): francuska tabela składu żywności, zwalidowana kodem. */
    const val CIQUAL = "CIQUAL"
    /** „Typowy produkt z OFF”: mediana z ≥ 15 zwalidowanych produktów OFF z jednej kategorii (rekord generowany, nie konkretny produkt); zawsze „do potwierdzenia”, oznaczany „!”. */
    const val OFF_TYPICAL = "OFF_TYPICAL"
    /** Źródła referencyjne (dane z tabel składu, nie od użytkownika ani z OFF): USDA, Matvaretabellen, CIQUAL. */
    fun isReference(source: String) = source == USDA || source == MATVARE || source == CIQUAL
    /** Szacunek AI dla produktu spoza baz (osobne, walidowane zapytanie): zawsze „do potwierdzenia”, oznaczany „!” jako możliwy błąd. */
    const val AI_ESTIMATE = "AI_ESTIMATE"

    fun label(source: String): String = when (source) {
        OWN -> "własny"
        OFF -> "Open Food Facts"
        LABEL -> "z etykiety"
        LABEL_PHOTO -> "ze zdjęć etykiety (sprawdzone z opakowaniem)"
        USDA -> "USDA FoodData Central"
        USDA_EDITED -> "USDA · korekta użytkownika"
        MATVARE -> "Matvaretabellen (Mattilsynet)"
        CIQUAL -> "CIQUAL 2020 (ANSES)"
        AI_ESTIMATE -> "szacunek AI !"
        OFF_TYPICAL -> "typowa wartość z produktów OFF !"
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
    val pieceWeightG: Double? = null,
    /** true = waga sztuki to domyślna wartość z USDA (nie wpisana przez użytkownika); użytkownik może ją zmienić. */
    val pieceWeightDefault: Boolean = false,
    /** true = waga sztuki to szacunek AI („ok. X g/szt (szacunek AI) !”) — do poprawy albo potwierdzenia jednym stuknięciem. */
    val pieceWeightAi: Boolean = false,
    /** Pochodzenie i wartości mikroelementów spoza kolumn produktu ([com.bioos.domain.micro.Micro.legacy] = false) oraz pochodzenie pozostałych. Pusta mapa = brak informacji (źródło wnioskujemy z [source]). */
    val micro: Map<com.bioos.domain.micro.Micro, com.bioos.domain.micro.MicroEntry> = emptyMap(),
    /** Miary domowe z pliku porcji USDA (gramy na 1 szklankę / łyżkę / łyżeczkę) i gęstość (g/ml) — NULL = brak danych (nie zgadujemy). Używane tylko do przeliczania ilości z przepisów. */
    val cupG: Double? = null,
    val tbspG: Double? = null,
    val tspG: Double? = null,
    val densityGPerMl: Double? = null,
    /** true = produkt liczony w PORCJACH/sztukach (suplementy: saszetka, tabletki): [nutrients] i mikro to wartości NA JEDNĄ PORCJĘ, bez przeliczania na 100 g. */
    val portionBased: Boolean = false,
    /** Etykieta porcji z opakowania, np. „1 saszetka (8 tabletek)”; tylko dla [portionBased]. */
    val portionLabel: String? = null,
    /** Adnotacja jakości danych z polskiej bazy ([DataQuality]): „wartość odbiega od typowej” / „kcal nie zgadza się z makroskładnikami”. Nie jest zapisywana; null = brak uwag. */
    val qualityNote: String? = null,
    /** Tagi kategorii Open Food Facts (`en:colas`, `en:gummi-candies`…); pusta = brak informacji. Kategoria idzie po tych tagach, nie po tekście nazwy. Nie jest zapisywana w Room. */
    val categories: List<String> = emptyList(),
    /** Polska nazwa wyświetlana dla pozycji referencyjnej (USDA/Matvaretabellen/CIQUAL), wyznaczona ze słownika bez zmiany `name` używanego przez rozpoznawacz. */
    val polishLabel: String? = null
) {
    /** Szacunek AI jeszcze niepotwierdzony przez użytkownika — w UI oznaczany „!”. */
    val isUnconfirmedAiEstimate: Boolean get() = source == ProductSource.AI_ESTIMATE && !confirmed

    val displayName: String get() {
        val base = PolishProductDisplay.displayTitle(this)
        return if (brand.isNullOrBlank()) base else "$base ($brand)"
    }
}
