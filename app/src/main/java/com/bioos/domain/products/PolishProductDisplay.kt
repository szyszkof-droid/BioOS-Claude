package com.bioos.domain.products

import java.util.Locale

/**
 * Polonizacja nazw wyświetlanych dla produktów ze źródeł referencyjnych (USDA, Matvaretabellen, CIQUAL) — Etap 4 (sekcja 6 planu):
 * - zachowuje oryginalny angielski opis w `ProductData.name` w katalogu rozpoznawacza (`IngredientDict.catalog`), dzięki czemu zamrożony
 *   rozpoznawacz składników (decyzja 69) i zbiory kontrolne działają bez zmian,
 * - w interfejsie (`ProductData.displayName`) oraz przy adopcji do bazy użytkownika (`ProductRepository.adoptCatalog`) używa polskiej nazwy
 *   ze słownika startowego (`UsdaNameMap`) lub słownika składników (`ingredient_dict.tsv`),
 * - oryginalny angielski opis pozycji źródłowej pozostaje widoczny małym drukiem w informacji o źródle (`UsdaSourceInfo`).
 */
object PolishProductDisplay {
    private val PL = Locale.forLanguageTag("pl-PL")

    private val byUsdaDescription: Map<String, String> by lazy {
        UsdaNameMap.rules.associate { it.description to it.name }
    }

    private val knownPolishNames: Set<String> by lazy {
        UsdaNameMap.rules.mapTo(HashSet()) { it.name.lowercase(PL) }
    }

    /** Doprecyzowane polskie nazwy dla pozycji z grup „do wyboru” (choose=1 w ingredient_dict.tsv), aby warianty różniły się czytelnie po polsku. */
    private val chooseGroupDescriptions: Map<String, String> = mapOf(
        "Yogurt, Greek, plain, lowfat" to "Jogurt grecki naturalny niskotłuszczowy",
        "Chicken, broiler or fryers, breast, skinless, boneless, meat only, raw" to "Pierś z kurczaka bez skóry, surowa",
        "Chicken, broilers or fryers, breast, meat and skin, raw" to "Pierś z kurczaka ze skórą, surowa",
        "Chicken, broilers or fryers, dark meat, thigh, meat only, raw" to "Udko z kurczaka bez skóry, surowe",
        "Chicken, broilers or fryers, meat and skin, raw" to "Kurczak (mięso ze skórą), surowy",
        "Pork, cured, bacon, unprepared" to "Boczek wędzony, surowy",
        "Pork, cured, bacon, pre-sliced, cooked, pan-fried" to "Boczek wędzony, smażony",
        "Puddings, vanilla, dry mix, regular" to "Budyń waniliowy (proszek)",
        "Puddings, vanilla, ready-to-eat" to "Budyń waniliowy (gotowy)",
        "Yoghurt, plain, 2 % fat, Greek/Turkish" to "Jogurt grecki naturalny 2%",
        "Yoghurt, plain, 10 % fat, Greek/Turkish" to "Jogurt grecki naturalny 10%",
        "Pasta, fresh, filled with meat, tortellini, industrially made, uncooked" to "Tortellini z mięsem, świeże",
        "Pasta, fresh, filled with meat and cheese, Tortellini, industrially made, uncooked" to "Tortellini z mięsem i serem, świeże",
        "Mushrooms, oyster, raw" to "Boczniaki, surowe",
        "Mushrooms, shiitake, raw" to "Grzyby shiitake, surowe",
        "Cranberries, dried, sweetened (Includes foods for USDA's Food Distribution Program)" to "Żurawina suszona, słodzona",
        "Cranberries, raw" to "Żurawina świeża, surowa",
        "Beans, white, mature seeds, canned" to "Fasola biała konserwowa (z puszki)",
        "Beans, kidney, red, mature seeds, raw" to "Fasola czerwona, sucha",
        "Beans, kidney, red, mature seeds, canned, drained solids" to "Fasola czerwona konserwowa (z puszki)",
        "Beans, black, mature seeds, raw" to "Fasola czarna, sucha",
        "Beans, black turtle, mature seeds, canned" to "Fasola czarna konserwowa (z puszki)",
        "Salad dressing, mayonnaise, regular" to "Majonez klasyczny",
        "Salad dressing, mayonnaise, light" to "Majonez lekki",
        "Sauerkraut, canned, solids and liquids" to "Kapusta kiszona",
        "Spices, pepper, black" to "Pieprz czarny mielony",
        "Candies, gumdrops, starch jelly pieces" to "Żelki owocowe",
        "Salt, table" to "Sól kuchenna",
        "Sugars, granulated" to "Cukier biały",
        "Butter, without salt" to "Masło niesolone",
        "Butter, salted" to "Masło solone",
        "Egg, whole, raw, fresh" to "Jajko kurze, surowe",
        "Oil, olive, salad or cooking" to "Oliwa z oliwek",
        "Oil, canola" to "Olej rzepakowy",
        "Spices, marjoram, dried" to "Majeranek suszony",
        "Spices, oregano, dried" to "Oregano suszone",
        "Spices, basil, dried" to "Bazylia suszona",
        "Spices, thyme, dried" to "Tymianek suszony",
        "Spices, paprika" to "Papryka słodka mielona",
        "Spices, cinnamon, ground" to "Cynamon mielony",
        "Spices, turmeric, ground" to "Kurkuma mielona",
        "Spices, garlic powder" to "Czosnek granulowany",
        "Spices, ginger, ground" to "Imbir mielony",
        "Spices, cumin seed" to "Kmin rzymski"
    )

    fun capitalizePl(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return trimmed
        return trimmed.replaceFirstChar { if (it.isLowerCase()) it.titlecase(PL) else it.toString() }
    }

    /** Wyznacza polską etykietę dla pozycji ze słownika podczas budowania katalogu referencyjnego. */
    fun labelFromDict(description: String, plAliases: List<String>): String? {
        byUsdaDescription[description]?.let { return it }
        chooseGroupDescriptions[description]?.let { return it }
        val firstPl = plAliases.firstOrNull { it.isNotBlank() } ?: return null
        return capitalizePl(firstPl)
    }

    /** Zwraca polską nazwę produktu referencyjnego (lub null, jeśli produkt nie jest referencyjny albo brak mapowania). */
    fun resolvePolishName(p: ProductData): String? {
        if (!ProductSource.isReference(p.source)) return null
        p.polishLabel?.takeIf { it.isNotBlank() }?.let { return it }
        byUsdaDescription[p.name]?.let { return it }
        chooseGroupDescriptions[p.name]?.let { return it }
        if (p.name.lowercase(PL) in knownPolishNames) return p.name
        return null
    }

    /** Czy produkt referencyjny ma polską nazwę wyświetlaną (ze słownika lub mapy nazw, bez surowego angielskiego opisu). */
    fun hasPolishName(p: ProductData): Boolean = resolvePolishName(p) != null

    /** Nazwa bazowa do wyświetlania w UI (bez marki): polska nazwa dla pozycji referencyjnej lub `p.name`. */
    fun displayTitle(p: ProductData): String = resolvePolishName(p) ?: p.name
}
