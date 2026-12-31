package com.bioos.ui.newui

import android.os.Bundle
import androidx.core.os.bundleOf
import com.bioos.domain.products.DetectedPhotoItem
import com.bioos.domain.products.MultiPhotoDraftItem
import com.bioos.domain.products.MultiPhotoMatchStatus

internal fun photoFields(items: List<MultiPhotoDraftItem>) = Bundle().apply {
    putInt("size", items.size)
    items.forEachIndexed { index, item ->
        val (product, amount) = item.rememberQuantity() ?: (null to item.gramsText)
        putBundle("row$index", bundleOf(
            "id" to item.id, "raw" to item.detected.rawName, "brand" to item.detected.brand,
            "guess" to (item.detected.suggestedGrams ?: 0.0), "partial" to item.detected.partialRead,
            "name" to item.editedPhrase, "include" to item.included,
            "grams" to if (product == null) item.gramsText else "",
            "previous" to product?.let {
                val basis = if (it.portionBased) it.portionLabel ?: "porcje" else "g"
                "Przed przerwą wybrano ${it.displayName} ($amount $basis). Dopasuj ponownie i sprawdź ilość."
            }
        ))
    }
}

internal fun readPhotoFields(data: Bundle) = List(data.getInt("size")) { index ->
    with(requireNotNull(data.getBundle("row$index"))) {
        MultiPhotoDraftItem(
            getInt("id"),
            DetectedPhotoItem(getString("raw").orEmpty(), getString("brand"),
                getDouble("guess").takeIf { it > 0 }, getBoolean("partial")),
            getString("name").orEmpty(), getString("grams").orEmpty(), MultiPhotoMatchStatus.UNKNOWN,
            note = getString("previous") ?: "Odtworzono pola. Sprawdź dopasowanie i ilość.",
            included = getBoolean("include")
        )
    }
}
