package com.bioos.domain.micro

import com.bioos.domain.products.Nutrients100

/**
 * Śledzone mikroelementy produktu (na 100 g). [legacy] = wartość żyje w kolumnach `products` ([Nutrients100]); pozostałe w tabeli `product_micro`.
 * [maxPer100g] = górna granica wiarygodności (walidacja w kodzie: wartość większa jest odrzucana, nie przycinana).
 * NULL = brak danych (NIGDY zero); zero zapisujemy tylko, gdy pochodzi z danych (OFF/USDA/ręczne), nie z szacunku AI.
 */
enum class Micro(val key: String, val label: String, val unit: String, val maxPer100g: Double, val legacy: Boolean) {
    FIBER("blonnik", "Błonnik", "g", 100.0, true),
    SODIUM("sod", "Sód", "mg", 40_000.0, true),
    POTASSIUM("potas", "Potas", "mg", 6_000.0, true),
    MAGNESIUM("magnez", "Magnez", "mg", 800.0, true),
    ZINC("cynk", "Cynk", "mg", 100.0, true),
    SELENIUM("selen", "Selen", "µg", 3_000.0, true),
    VITAMIN_D("wit_d", "Witamina D", "IU", 10_000.0, true),
    OMEGA3("omega3", "Omega-3", "mg", 70_000.0, true),
    IRON("zelazo", "Żelazo", "mg", 100.0, false),
    CALCIUM("wapn", "Wapń", "mg", 3_000.0, false),
    PHOSPHORUS("fosfor", "Fosfor", "mg", 2_000.0, false),
    VITAMIN_B12("b12", "Witamina B12", "µg", 200.0, false),
    VITAMIN_C("wit_c", "Witamina C", "mg", 2_500.0, false),
    VITAMIN_E("wit_e", "Witamina E", "mg", 300.0, false),
    FOLATE("foliany", "Foliany", "µg", 3_000.0, false);

    /** Wartość z kolumn produktu (tylko [legacy]); dla pozostałych null. */
    fun fromNutrients(n: Nutrients100): Double? = when (this) {
        FIBER -> n.fiberG; SODIUM -> n.sodiumMg; POTASSIUM -> n.potassiumMg; MAGNESIUM -> n.magnesiumMg; ZINC -> n.zincMg
        SELENIUM -> n.seleniumMcg; VITAMIN_D -> n.vitaminDIu; OMEGA3 -> n.omega3Mg
        else -> null
    }

    fun withValue(n: Nutrients100, v: Double?): Nutrients100 = when (this) {
        FIBER -> n.copy(fiberG = v); SODIUM -> n.copy(sodiumMg = v); POTASSIUM -> n.copy(potassiumMg = v); MAGNESIUM -> n.copy(magnesiumMg = v)
        ZINC -> n.copy(zincMg = v); SELENIUM -> n.copy(seleniumMcg = v); VITAMIN_D -> n.copy(vitaminDIu = v); OMEGA3 -> n.copy(omega3Mg = v)
        else -> n
    }

    companion object {
        val ALL: List<Micro> = values().toList()
        fun byKey(key: String): Micro? = ALL.firstOrNull { it.key == key }
    }
}

/** Źródło wartości mikroelementu; [rank] = jakość (wyższa nie jest nadpisywana niższą): MANUAL > OFF > USDA > USDA_CATEGORY > AI_ESTIMATE. */
enum class MicroSource(val rank: Int, val label: String) {
    MANUAL(5, "wpisane ręcznie"),
    /** Odczytane ze zdjęć etykiety i potwierdzone przez użytkownika z opakowaniem. */
    LABEL_PHOTO(5, "ze zdjęć etykiety"),
    OFF(4, "Open Food Facts"),
    /** Wartość z wpisu USDA tego samego produktu (produkt bazy startowej). */
    USDA(3, "USDA"),
    /** Wartość z wpisu Matvaretabellen tego samego produktu (CC BY 4.0). */
    MATVARE(3, "Matvaretabellen"),
    /** Wartość z wpisu CIQUAL (ANSES) tego samego produktu. */
    CIQUAL(3, "CIQUAL"),
    /** Wartość z najbliższej kategorii USDA (inny, podobny produkt) — przybliżenie. */
    USDA_CATEGORY(2, "USDA z kategorii"),
    AI_ESTIMATE(1, "szacunek AI !");
}

enum class MicroConfidence(val rank: Int, val label: String) { LOW(1, "niska"), MEDIUM(2, "średnia"), HIGH(3, "wysoka") }

/** Wartość + pochodzenie. [value] == null przy wierszach „samo pochodzenie” (wartość legacy żyje w kolumnie produktu). */
data class MicroEntry(val value: Double?, val source: MicroSource, val confidence: MicroConfidence, val updatedAtMs: Long = 0L)
