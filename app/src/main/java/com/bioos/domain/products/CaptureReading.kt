package com.bioos.domain.products

import com.bioos.domain.micro.MicroConfidence

enum class CaptureBasis(val label: String) {
    GRAMS("100 g"), ML("100 ml"), PORTION("porcję"), UNKNOWN("nieodczytana podstawa")
}

data class CaptureValue(val field: LabelField, val value: Double, val basis: CaptureBasis)
data class CaptureChoice(val reading: CaptureValue, val origin: ReadOrigin, val photo: Int)

/** Compare readings in the form's units. Keep other bases visible without assigning them to a different column. */
fun MergedLabel.withViewfinder(captures: List<CaptureChoice>, photos: List<PhotoReading>): MergedLabel {
    if (captures.isEmpty()) return this
    val printedBasis = photos.any { !it.reading.columnsAssumed && it.reading.columns.isNotEmpty() }
    val previewBasis = captures.firstOrNull { it.reading.basis != CaptureBasis.UNKNOWN }?.reading?.basis
    val basis = when {
        portionMode -> CaptureBasis.PORTION
        basisMl -> CaptureBasis.ML
        !printedBasis && values.isEmpty() && conflicts.isEmpty() && previewBasis != null -> previewBasis
        else -> CaptureBasis.GRAMS
    }
    val updated = values.toMutableMap()
    val choices = mutableMapOf<LabelField, List<CaptureChoice>>()
    for ((f, live) in captures.groupBy { it.reading.field }) {
        val still = photos.filter { it.origin == ReadOrigin.LOCAL }.flatMap { photo ->
            val r = photo.reading
            listOfNotNull(
                r.per100[f]?.let { value ->
                    val unit = when { r.columnsAssumed -> CaptureBasis.UNKNOWN; r.per100Unit == "ml" -> CaptureBasis.ML; else -> CaptureBasis.GRAMS }
                    CaptureChoice(CaptureValue(f, value, unit), photo.origin, photo.photo)
                },
                r.perPortion[f]?.let { value -> CaptureChoice(CaptureValue(f, value, CaptureBasis.PORTION), photo.origin, photo.photo) }
            )
        }
        val old = values[f]
        val mergedChoices = conflicts[f].orEmpty() + listOfNotNull(old?.let { Candidate(it.value, it.origin, it.photo, it.converted) })
        val others = mergedChoices.filter { c -> still.none { it.photo == c.photo && it.origin == c.origin && it.reading.value == c.value } }
            .map { CaptureChoice(CaptureValue(f, it.value, basis), it.origin, it.photo) }
        choices[f] = (live + still + others).distinct()
        val preferred = live.firstOrNull { it.reading.basis == basis }
        if (preferred != null) {
            updated[f] = MergedValue(preferred.reading.value, ReadOrigin.VIEWFINDER, preferred.photo, false, MicroConfidence.MEDIUM, 1)
        }
    }
    return copy(values = updated, captureChoices = choices, basisMl = basis == CaptureBasis.ML, portionMode = basis == CaptureBasis.PORTION)
}
