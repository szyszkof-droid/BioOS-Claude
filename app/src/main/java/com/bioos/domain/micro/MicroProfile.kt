package com.bioos.domain.micro

import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource

/** Stan jednego mikroelementu produktu: wartość (null = brak danych) i skąd pochodzi. */
data class MicroSlot(val micro: Micro, val value: Double?, val source: MicroSource?, val confidence: MicroConfidence?)

/** Wartość kandydująca z jednego źródła drabiny (OFF → USDA z kategorii → szacunek AI). */
data class MicroCandidate(val value: Double, val source: MicroSource, val confidence: MicroConfidence)

/** Widok mikroelementów produktu: wartości legacy z kolumn, pozostałe z [ProductData.micro]; źródło wnioskowane z produktu, gdy brak zapisu pochodzenia. */
object MicroProfile {
    fun slot(p: ProductData, m: Micro): MicroSlot {
        val value = if (m.legacy) m.fromNutrients(p.nutrients) else p.micro[m]?.value
        if (value == null) return MicroSlot(m, null, null, null)
        val e = p.micro[m]
        if (e != null) return MicroSlot(m, value, e.source, e.confidence)
        val (src, conf) = when (p.source) {
            ProductSource.OFF -> MicroSource.OFF to MicroConfidence.HIGH
            ProductSource.USDA -> MicroSource.USDA to MicroConfidence.HIGH
            ProductSource.MATVARE -> MicroSource.MATVARE to MicroConfidence.HIGH
            ProductSource.CIQUAL -> MicroSource.CIQUAL to MicroConfidence.HIGH
            ProductSource.AI_ESTIMATE -> MicroSource.AI_ESTIMATE to MicroConfidence.MEDIUM
            ProductSource.LABEL_PHOTO -> MicroSource.LABEL_PHOTO to MicroConfidence.MEDIUM
            else -> MicroSource.MANUAL to MicroConfidence.HIGH
        }
        return MicroSlot(m, value, src, conf)
    }

    fun slots(p: ProductData): List<MicroSlot> = Micro.ALL.map { slot(p, it) }
    fun missing(p: ProductData): List<Micro> = slots(p).filter { it.value == null }.map { it.micro }
    fun known(p: ProductData): Int = slots(p).count { it.value != null }
    fun aiCount(p: ProductData): Int = slots(p).count { it.value != null && it.source == MicroSource.AI_ESTIMATE }

    /** „mikro: 9/15 (2 szacunki AI !)” — adnotacja przy produkcie. */
    fun summary(p: ProductData): String {
        val ai = aiCount(p)
        return "mikro: ${known(p)}/${Micro.ALL.size}" + if (ai > 0) " ($ai ${if (ai == 1) "szacunek" else "szacunków"} AI !)" else ""
    }
}

/** Reguły zapisu: NIE nadpisujemy wartości wyższej jakości; wartość spoza zakresu albo „0 z AI” jest odrzucana (zostaje NULL). */
object MicroMerge {
    fun acceptable(m: Micro, c: MicroCandidate): Boolean {
        if (!c.value.isFinite() || c.value < 0.0 || c.value > m.maxPer100g) return false
        if (c.source == MicroSource.AI_ESTIMATE && c.value == 0.0) return false // zero z AI to zgadywanie, nie dane
        return true
    }

    /** Czy kandydat zastąpi bieżącą wartość: brak wartości, albo ściśle wyższa jakość źródła. */
    fun replaces(current: MicroSlot, m: Micro, c: MicroCandidate): Boolean {
        if (!acceptable(m, c)) return false
        if (current.value == null) return true
        val curRank = current.source?.rank ?: 0
        return c.source.rank > curRank
    }

    /** Zwraca produkt z naniesionymi kandydatami (tylko tymi, które przechodzą [replaces]); reszta bez zmian. */
    fun apply(p: ProductData, candidates: Map<Micro, MicroCandidate>, nowMs: Long): ProductData {
        var out = p
        for ((m, c) in candidates) {
            if (!replaces(MicroProfile.slot(out, m), m, c)) continue
            val nutrients = if (m.legacy) m.withValue(out.nutrients, c.value) else out.nutrients
            val entry = MicroEntry(if (m.legacy) null else c.value, c.source, c.confidence, nowMs)
            out = out.copy(nutrients = nutrients, micro = out.micro + (m to entry))
        }
        return out
    }

    /** Ręczna zmiana wartości legacy w edytorze: zmienione mikro dostają źródło MANUAL; reszta zachowuje pochodzenie z [existing]. */
    fun afterManualEdit(existing: ProductData?, edited: ProductData, nowMs: Long): ProductData {
        var out = edited.copy(micro = (existing?.micro.orEmpty()) + edited.micro)
        if (existing == null) return out
        for (m in Micro.ALL.filter { it.legacy }) {
            val before = m.fromNutrients(existing.nutrients); val after = m.fromNutrients(edited.nutrients)
            if (after != null && after != before) out = out.copy(micro = out.micro + (m to MicroEntry(null, MicroSource.MANUAL, MicroConfidence.HIGH, nowMs)))
            if (after == null && before != null) out = out.copy(micro = out.micro - m)
        }
        return out
    }
}
