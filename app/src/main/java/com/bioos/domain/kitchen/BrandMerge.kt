package com.bioos.domain.kitchen

/**
 * Model bywa, że rozdziela „serek wiejski Piątnica” na DWA składniki: „serek wiejski” i „piątnica”. Marka nie jest składnikiem: jeśli składnik to wyłącznie znana marka
 * (indeks marek: produkty własne + baza PL), a sąsiedni składnik nie ma marki, marka jest dołączana do sąsiada (jego ilość zostaje; gdy sąsiad nie ma ilości, bierze ilość marki).
 * Gdy sąsiada nie ma, składnik zostaje i wykonawca zapyta o nazwę produktu tej marki ([ToolResult.NeedProductName]).
 */
object BrandMerge {
    suspend fun merge(calls: List<ParsedCall>, catalog: ProductCatalog): List<ParsedCall> {
        val out = calls.toMutableList()
        fun add(i: Int) = (out.getOrNull(i) as? ParsedCall.Ok)?.call as? ToolCall.AddIngredient
        var i = 0
        while (i < out.size) {
            val brand = add(i)
            if (brand != null && brand.productId == null && catalog.isKnownBrand(brand.product)) {
                var j = -1
                for (cand in listOf(i - 1, i + 1)) {
                    val n = add(cand) ?: continue
                    if (n.productId == null && !catalog.isKnownBrand(n.product) && !catalog.mentionsKnownBrand(n.product) && !(n.quantity.isGiven && brand.quantity.isGiven && n.quantity != brand.quantity)) { j = cand; break }          // obie z własną ilością = dwa osobne składniki („jajka 2 szt” + „cola 1 szklanka”)
                }
                if (j >= 0) {
                    val n = add(j)!!
                    val name = if (j < i) "${n.product.trim()} ${brand.product.trim()}" else "${brand.product.trim()} ${n.product.trim()}"
                    out[j] = ParsedCall.Ok(n.copy(product = name, quantity = if (n.quantity.isGiven) n.quantity else brand.quantity))
                    out.removeAt(i)
                    continue
                }
            }
            i++
        }
        return out
    }
}
