package com.bioos.domain.products

import java.util.Locale

/** Wynik zamiany pól formularza (tekstów) na produkt. */
sealed class FormResult {
    data class Ok(val product: ProductData) : FormResult()
    data class Errors(val messages: List<String>) : FormResult()
}

/**
 * Formularz produktu jako same teksty (tak, jak wpisuje użytkownik) — cała logika zamiany na liczby jest tu, poza Composable.
 * Pole puste = brak danych (null), a nie zero; tylko kalorie i makro są wymagane.
 */
data class ProductForm(
    val id: Long = 0L,
    val name: String = "",
    val brand: String = "",
    val barcode: String = "",
    val aliases: String = "",
    val kcal: String = "",
    val protein: String = "",
    val fat: String = "",
    val carbs: String = "",
    val fiber: String = "",
    val sodiumMg: String = "",
    val pieceWeight: String = "",
    val source: String = ProductSource.OWN,
    /** Mikro bez pól w formularzu (np. z OFF) zostają przy edycji bez zmian. */
    val extraMicro: Nutrients100? = null,
    /** Produkt liczony w porcjach: wartości w formularzu są NA PORCJĘ; tryb i etykieta porcji zostają przy edycji. */
    val portionBased: Boolean = false,
    val portionLabel: String = ""
) {
    companion object {
        private fun fmt(v: Double?): String = when {
            v == null -> ""
            v == Math.floor(v) && v < 1e9 -> v.toLong().toString()
            else -> String.format(Locale.US, "%.2f", v).trimEnd('0').trimEnd('.').replace('.', ',')
        }

        fun from(p: ProductData) = ProductForm(
            id = p.id, name = p.name, brand = p.brand.orEmpty(), barcode = p.barcode.orEmpty(), aliases = p.aliases.joinToString(", "),
            kcal = fmt(p.nutrients.kcal), protein = fmt(p.nutrients.proteinG), fat = fmt(p.nutrients.fatG), carbs = fmt(p.nutrients.carbsG),
            fiber = fmt(p.nutrients.fiberG), sodiumMg = fmt(p.nutrients.sodiumMg), pieceWeight = fmt(p.pieceWeightG), source = p.source, extraMicro = p.nutrients, portionBased = p.portionBased, portionLabel = p.portionLabel.orEmpty()
        )
    }

    /** Uzupełnia pola liczbami odczytanymi z etykiety (tekst/zdjęcie); istniejące wpisy bez odczytu zostają. Źródło = z etykiety. */
    fun withLabel(parse: LabelParse, name: String? = null, brand: String? = null) = copy(
        name = this.name.ifBlank { name.orEmpty() },
        brand = this.brand.ifBlank { brand.orEmpty() },
        kcal = parse.kcal?.let(::fmt) ?: kcal,
        protein = parse.proteinG?.let(::fmt) ?: protein,
        fat = parse.fatG?.let(::fmt) ?: fat,
        carbs = parse.carbsG?.let(::fmt) ?: carbs,
        fiber = parse.fiberG?.let(::fmt) ?: fiber,
        sodiumMg = parse.sodiumMg?.let(::fmt) ?: sodiumMg,
        source = ProductSource.LABEL
    )

    private fun number(label: String, raw: String, required: Boolean, errors: MutableList<String>): Double? {
        val t = raw.trim().replace(',', '.')
        if (t.isEmpty()) { if (required) errors += "Podaj: $label."; return null }
        val v = t.toDoubleOrNull()
        if (v == null || v.isNaN() || v.isInfinite()) { errors += "$label: „$raw” nie jest liczbą."; return null }
        return v
    }

    fun build(): FormResult {
        val errors = mutableListOf<String>()
        val kcal = number("kalorie na 100 g", kcal, true, errors)
        val protein = number("białko na 100 g", protein, true, errors)
        val fat = number("tłuszcz na 100 g", fat, true, errors)
        val carbs = number("węglowodany na 100 g", carbs, true, errors)
        val fiber = number("błonnik na 100 g", fiber, false, errors)
        val sodium = number("sód (mg na 100 g)", sodiumMg, false, errors)
        val piece = number("waga sztuki (g)", pieceWeight, false, errors)
        if (errors.isNotEmpty() || kcal == null || protein == null || fat == null || carbs == null) return FormResult.Errors(errors)
        val extra = extraMicro
        val n = Nutrients100(
            kcal = kcal, proteinG = protein, fatG = fat, carbsG = carbs, fiberG = fiber, sodiumMg = sodium,
            potassiumMg = extra?.potassiumMg, magnesiumMg = extra?.magnesiumMg, zincMg = extra?.zincMg,
            seleniumMcg = extra?.seleniumMcg, vitaminDIu = extra?.vitaminDIu, omega3Mg = extra?.omega3Mg
        )
        return FormResult.Ok(
            ProductData(
                id = id, name = name, brand = brand.ifBlank { null }, barcode = barcode.ifBlank { null },
                aliases = aliases.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() },
                nutrients = n, source = source, pieceWeightG = piece, portionBased = portionBased, portionLabel = portionLabel.ifBlank { null }
            )
        )
    }
}
