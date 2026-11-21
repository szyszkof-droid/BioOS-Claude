package com.bioos.domain.products

/**
 * Kategoria produktu do listy „Inny wariant” (na prośbę użytkownika): produkt markowy z bazy PL (np. „CocaCola 1.5 l”) ma rodzinę wariantów TYLKO po rdzeniu nazwy i marce ([VariantRank]);
 * dla napojów i nabiału pokazujemy dodatkowo kandydatów TEJ SAMEJ KATEGORII z różnych źródeł (rozpoznawacz + baza PL). Mała, jawna tabela — bez zgadywania spoza niej.
 */
object VariantCategory {
    private val TABLE = listOf(
        listOf("cola", "coca", "pepsi") to "cola",
        listOf("mleko", "milk", "mleka") to "mleko",
        listOf("jogurt", "yoghurt", "yogurt", "jogurt") to "jogurt",
        listOf("kefir") to "kefir",
        listOf("maslanka") to "maślanka",
        listOf("smietana", "smietanka") to "śmietana",
        listOf("serek", "twarog") to "twaróg"
    )

    /** Ogólna nazwa kategorii (po polsku) albo null, gdy nazwa/marka produktu nie wskazuje żadnej z tabeli. */
    fun genericFor(p: ProductData): String? {
        val t = PolishText.tokens(p.name + " " + p.brand.orEmpty()).map { PolishText.fold(it) }
        return TABLE.firstOrNull { (keys, _) -> t.any { w -> keys.any { k -> w.startsWith(k) } } }?.second
    }
}
