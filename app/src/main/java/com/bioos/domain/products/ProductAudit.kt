package com.bioos.domain.products

import com.bioos.domain.dishes.Alternatives

/**
 * Jednorazowy przegląd bazy produktów: (1) produkty o nazwie ZŁOŻONEJ z alternatyw („olej lub roztopione masło”) — nie powinny istnieć;
 * (2) niepotwierdzone szacunki AI, które przesłaniają pozycję USDA / bazy PL / internetu o tej samej nazwie (np. „duże jajka” przy „Jajko kurze, całe, surowe”).
 * Czysta funkcja: nic nie usuwa — wynik pokazuje UI z przyciskiem usunięcia przy każdej pozycji.
 */
object ProductAudit {
    enum class Kind(val label: String) { COMPOSITE_NAME("nazwa z alternatywą (lub / albo)"), SHADOWS_BETTER("szacunek AI przesłania lepsze dane") }

    data class Finding(val product: ProductData, val kind: Kind, val reason: String)

    /** [communityBetter] = (nazwa) → produkt z bazy PL o tej nazwie albo null (wstrzykiwane: baza PL to osobny plik, nie lista produktów). */
    fun audit(products: List<ProductData>, communityBetter: (String) -> ProductData? = { null }): List<Finding> {
        val out = ArrayList<Finding>()
        val reference = products.filter { !it.isUnconfirmedAiEstimate && !Alternatives.isComposite(it.name) }
        for (p in products) {
            if (Alternatives.isComposite(p.name)) { out += Finding(p, Kind.COMPOSITE_NAME, "to dwa różne produkty („${Alternatives.split(p.name).joinToString("” i „")}”), a nie jeden"); continue }
            if (!p.isUnconfirmedAiEstimate) continue
            val local = ProductSearch.search(p.name, reference, limit = 1, strict = true).firstOrNull()?.product
            val better = local ?: communityBetter(p.name)
            if (better != null) out += Finding(p, Kind.SHADOWS_BETTER, "w bazie jest „${better.displayName}” (${ProductSource.label(better.source)}) — to lepsze źródło niż szacunek AI")
        }
        return out
    }
}
