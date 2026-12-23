package com.bioos.domain.products

/** Kolizja to odrębny wynik. Nie można potraktować jej jako braku rekordu i spróbować adopcji. */
class DietProductConflict(message: String) : IllegalStateException(message)

/** Przy uzgadnianiu rekordów z dwóch źródeł EAN jest kluczem wyszukiwania, a nie dowodem tożsamości. */
internal fun ProductData.checkedDietRecord(stored: ProductData?): ProductData? {
    if (portionBased || stored?.portionBased == true) {
        throw DietProductConflict("Wartości dotyczą porcji. Podaj masę porcji na karcie produktu i przelicz na 100 g lub wybierz produkt z danymi na 100 g.")
    }
    if (stored == null) {
        if (id > 0) throw DietProductConflict("Produkt jest niedostępny. Wybierz go ponownie.")
        return null
    }
    fun key(value: String) = value.trim().lowercase().replace(Regex("""\s+"""), " ")
        .replace(Regex("""(?<=\d),(?=\d)"""), ".")
    val names = buildSet {
        add(key(name))
        if (ProductSource.isReference(source)) PolishProductDisplay.resolvePolishName(this@checkedDietRecord)?.let { add(key(it)) }
    }
    val differentBrand = !brand.isNullOrBlank() && !stored.brand.isNullOrBlank() && key(brand) != key(stored.brand)
    if (key(stored.name) !in names || differentBrand ||
        Ean.clean(barcode.orEmpty()) != Ean.clean(stored.barcode.orEmpty()) ||
        (id > 0 && id != stored.id)) {
        throw DietProductConflict("Dane z katalogu i wybranego źródła są sprzeczne. Sprawdź nazwę, wariant i kod kreskowy, a następnie wybierz produkt.")
    }
    return stored
}
