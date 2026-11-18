package com.bioos.domain.products

import com.bioos.domain.micro.MicroConfidence
import com.bioos.domain.micro.MicroEntry
import com.bioos.domain.micro.MicroSource

sealed class LabelBuild {
    data class Ok(val product: ProductData, val warnings: List<String>) : LabelBuild()
    data class Errors(val messages: List<String>) : LabelBuild()
}

/** Budowa produktu z wartości z ekranu potwierdzenia. Nic nie jest zapisywane tutaj — zapis robi [com.bioos.data.products.ProductRepository.save] po zatwierdzeniu użytkownika. */
object LabelProductBuilder {
    fun build(
        name: String, brand: String, barcode: String, pieceWeightG: Double?,
        values: Map<LabelField, Double?>, confidence: Map<LabelField, MicroConfidence>, conflicts: Set<LabelField> = emptySet(), nowMs: Long = 0L,
        portionBased: Boolean = false, portionLabel: String = ""
    ): LabelBuild {
        val issues = LabelChecks.check(values, conflicts)
        if (name.trim().length < 2) return LabelBuild.Errors(issues.errors + "Podaj nazwę produktu (min. 2 znaki).")
        if (!issues.ok) {
            val hint = if (portionBased && issues.errors.any { it.startsWith("Brak:") }) listOf("W produkcie liczonym w porcjach wpisz 0 przy polach, których etykieta nie podaje (np. białko, węglowodany) — tylko jeśli etykieta faktycznie ich nie ma.") else emptyList()
            return LabelBuild.Errors(issues.errors + hint)
        }
        if (portionBased && portionLabel.isBlank()) return LabelBuild.Errors(listOf("Podaj etykietę porcji (np. „1 saszetka (8 tabletek)”) — bez niej nie wiadomo, co oznacza „1 porcja”."))
        fun v(f: LabelField) = values[f]
        val n = Nutrients100(
            kcal = v(LabelField.KCAL)!!, proteinG = v(LabelField.PROTEIN)!!, fatG = v(LabelField.FAT)!!, carbsG = v(LabelField.CARBS)!!,
            fiberG = v(LabelField.FIBER), sodiumMg = v(LabelField.SODIUM), potassiumMg = v(LabelField.POTASSIUM), magnesiumMg = v(LabelField.MAGNESIUM),
            zincMg = v(LabelField.ZINC), seleniumMcg = v(LabelField.SELENIUM), vitaminDIu = v(LabelField.VITAMIN_D)
        )
        val micro = LinkedHashMap<com.bioos.domain.micro.Micro, MicroEntry>()
        for (f in LabelField.values()) {
            val m = f.micro ?: continue
            val value = values[f] ?: continue
            val conf = confidence[f] ?: MicroConfidence.MEDIUM
            micro[m] = MicroEntry(if (m.legacy) null else value, MicroSource.LABEL_PHOTO, conf, nowMs)
        }
        val check = ProductValidation.check(name, n)
        if (!check.ok) return LabelBuild.Errors(check.errors)
        ProductValidation.pieceWeightError(pieceWeightG)?.let { return LabelBuild.Errors(listOf(it)) }
        val p = ProductData(
            name = name.trim(), brand = brand.trim().takeIf { it.isNotEmpty() }, barcode = barcode.trim().takeIf { it.isNotEmpty() },
            nutrients = n, source = ProductSource.LABEL_PHOTO, confirmed = true, pieceWeightG = if (portionBased) null else pieceWeightG, micro = micro,
            portionBased = portionBased, portionLabel = if (portionBased) portionLabel.trim() else null
        )
        return LabelBuild.Ok(p, (issues.warnings + check.warnings).distinct())
    }
}
