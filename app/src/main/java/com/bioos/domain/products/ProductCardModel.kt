package com.bioos.domain.products

import com.bioos.domain.micro.Micro
import com.bioos.domain.micro.MicroProfile

/** Ton znacznika na karcie (bez zależności od Androida; UI mapuje na kolory). */
enum class TagTone { OK, WARN, DANGER, NEUTRAL }

/** Znacznik karty produktu/dania/przepisu (tekst + ton). */
data class CardTag(val text: String, val tone: TagTone)

/**
 * Model karty produktu w nowym interfejsie (2d): tylko PREZENTACJA gotowych danych — żadnych nowych obliczeń ani decyzji. Liczby i etykiety źródeł pochodzą z [ProductData] i [ProductSource].
 * Znacznik źródła jest zawsze; „do potwierdzenia !”, ostrzeżenie jakości i szacunek AI mikro są dodawane tylko, gdy dane o nich mówią.
 */
object ProductCardModel {
    fun fmt(v: Double): String = if (v == Math.floor(v)) v.toLong().toString() else "%.1f".format(v).replace('.', ',')

    fun value(p: ProductData): String = "${fmt(p.nutrients.kcal)} kcal"

    /** „B 18 g • T 4 g • W 3 g • na 100 g” albo „… • na porcję: 1 saszetka”. */
    fun subtitle(p: ProductData): String {
        val n = p.nutrients
        return "B ${fmt(n.proteinG)} g • T ${fmt(n.fatG)} g • W ${fmt(n.carbsG)} g" + (n.fiberG?.let { " • błonnik ${fmt(it)} g" } ?: "") +
            if (p.portionBased) " • na porcję: ${p.portionLabel ?: "porcja"}" else " • na 100 g"
    }

    private fun sourceTone(source: String): TagTone = when (source) {
        ProductSource.OWN, ProductSource.LABEL, ProductSource.LABEL_PHOTO, ProductSource.USDA, ProductSource.USDA_EDITED, ProductSource.MATVARE, ProductSource.CIQUAL -> TagTone.OK
        ProductSource.OFF_TYPICAL, ProductSource.AI_ESTIMATE -> TagTone.WARN
        else -> TagTone.NEUTRAL
    }

    fun tags(p: ProductData): List<CardTag> = buildList {
        add(CardTag(ProductSource.label(p.source), sourceTone(p.source)))
        // etykiety „!” (szacunek AI, typowa wartość) już niosą znak; „do potwierdzenia” dopisujemy tylko dla pozostałych niepotwierdzonych
        if (!p.confirmed && p.source != ProductSource.AI_ESTIMATE && p.source != ProductSource.OFF_TYPICAL) add(CardTag("do potwierdzenia !", TagTone.WARN))
        DataQuality.effectiveQualityNote(p)?.let { add(CardTag(it, if (it == DataQuality.NOTE_OFF_FLAGGED || it == DataQuality.NOTE_ATWATER) TagTone.DANGER else TagTone.WARN)) }
        val ai = MicroProfile.aiCount(p)
        if (ai > 0) add(CardTag("mikro: $ai z szacunku AI !", TagTone.WARN))
        if (p.pieceWeightAi) add(CardTag("waga sztuki: szacunek AI !", TagTone.WARN))
    }

    /**
     * Linia mikro („mikro: 12/15”) z dopiskiem o niekompletnych sumach dnia. Szacunek AI mikro NIE jest tu powtarzany: pokazuje go raz znacznik karty ([tags], „mikro: N z szacunku AI !”).
     */
    fun microNote(p: ProductData): String =
        "mikro: ${MicroProfile.known(p)}/${Micro.ALL.size}" + if (MicroProfile.known(p) < Micro.ALL.size) " • w sumach dnia: niekompletne" else ""

    /** Karta wymaga uwagi (żółty/czerwony obrys): niepotwierdzony produkt albo ostrzeżenie jakości. */
    fun needsAttention(p: ProductData): Boolean = !p.confirmed || DataQuality.effectiveQualityNote(p) != null
}
