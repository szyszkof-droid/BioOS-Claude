package com.bioos.domain.ingredients

import com.bioos.domain.products.ProductData

/** Trwałe odwołanie do produktu w pamięci wyborów: niezależne od identyfikatorów w Room (źródło + kod kreskowy albo nazwa). */
object ProductRefs {
    fun of(p: ProductData): String = "${p.source}:${p.barcode?.takeIf { it.isNotBlank() } ?: p.name}"
    fun source(ref: String): String = ref.substringBefore(':')
    fun key(ref: String): String = ref.substringAfter(':')
}
