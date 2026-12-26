package com.bioos.domain.products

/** Kolizja to odrębny wynik. Nie można potraktować jej jako braku rekordu i spróbować adopcji. */
class DietProductConflict(message: String) : IllegalStateException(message)

/** Przy uzgadnianiu rekordów z dwóch źródeł EAN jest kluczem wyszukiwania, a nie dowodem tożsamości. */
internal fun ProductData.checkedDietRecord(stored: ProductData?): ProductData? {
    if (portionBased || stored?.portionBased == true) {
        throw DietProductConflict("Wartości dotyczą porcji. Podaj masę porcji na karcie produktu i przelicz na 100 g lub wybierz produkt z danymi na 100 g.")
    }
    return checkedIdentity(stored)
}

private fun ProductData.checkedIdentity(stored: ProductData?): ProductData? {
    if (stored == null) return null
    fun key(value: String) = value.trim().lowercase().replace(Regex("""\s+"""), " ")
        .replace(Regex("""(?<=\d),(?=\d)"""), ".")
    val names = buildSet {
        add(key(name))
        if (ProductSource.isReference(source)) PolishProductDisplay.resolvePolishName(this@checkedIdentity)?.let { add(key(it)) }
    }
    val differentBrand = !brand.isNullOrBlank() && !stored.brand.isNullOrBlank() && key(brand) != key(stored.brand)
    if (key(stored.name) !in names || differentBrand ||
        Ean.clean(barcode.orEmpty()) != Ean.clean(stored.barcode.orEmpty()) ||
        (id > 0 && id != stored.id)) {
        throw DietProductConflict("Dane z katalogu i wybranego źródła są sprzeczne. Sprawdź nazwę, wariant i kod kreskowy, a następnie wybierz produkt.")
    }
    return stored
}

/** Check what the user selected, including the reference basis and the values used by the preview.
 * A new catalog record may receive a local id and localized name. */
internal fun ProductData.matchesScanSelection(stored: ProductData, decision: DiaryDecision.Ready? = null): Boolean {
    try {
        checkedIdentity(stored)
    } catch (_: DietProductConflict) {
        return false
    }
    // Także ID 0 może zostać powiązane z istniejącą kartą o innej masie sztuki lub gęstości.
    decision?.conversionInput?.let { input ->
        val converted = ScannerRules.amount(stored, input) as? com.bioos.domain.kitchen.AmountResult.Ok ?: return false
        if (converted.grams != decision.grams) return false
    }
    return portionBased == stored.portionBased && nutrients == stored.nutrients &&
        micro == stored.micro && brand.orEmpty().trim().equals(stored.brand.orEmpty().trim(), ignoreCase = true) &&
        (!portionBased || (portionLabel == stored.portionLabel && pieceWeightG == stored.pieceWeightG)) &&
        (id == 0L || (source == stored.source && confirmed == stored.confirmed &&
            pieceWeightG == stored.pieceWeightG && densityGPerMl == stored.densityGPerMl &&
            cupG == stored.cupG && tbspG == stored.tbspG && tspG == stored.tspG))
}
