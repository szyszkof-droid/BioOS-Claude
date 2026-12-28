package com.bioos.domain.products

import com.bioos.domain.micro.MicroConfidence
import java.util.Locale

/** Linia tekstu z OCR z pozycją na zdjęciu (px) — do odtworzenia wierszy tabeli. */
data class PosLine(val text: String, val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val cy: Float get() = (top + bottom) / 2f
    val height: Float get() = bottom - top
}

/**
 * Odtwarza WIERSZE tabeli z pozycji linii OCR: nazwy i wartości, które OCR zwrócił jako osobne bloki, lądują w jednym wierszu (po wysokości środka),
 * a w wierszu kolejność jest od lewej do prawej. Dzięki temu parser tabeli dostaje „Białko 12 g 3,6 g” zamiast osobnych kolumn.
 */
object OcrRows {
    fun build(lines: List<PosLine>): String = group(lines).joinToString("\n") { it.text }

    fun group(lines: List<PosLine>): List<PosLine> {
        val sorted = lines.sortedBy { it.cy }
        val rows = ArrayList<MutableList<PosLine>>()
        for (l in sorted) {
            val row = rows.lastOrNull()
            val rowCy = row?.map { it.cy }?.average()?.toFloat()
            val h = row?.map { it.height }?.average()?.toFloat() ?: l.height
            if (row != null && rowCy != null && kotlin.math.abs(l.cy - rowCy) <= 0.6f * maxOf(h, l.height, 1f)) row += l else rows += mutableListOf(l)
        }
        return rows.map { r ->
            PosLine(r.sortedBy { it.left }.joinToString(" ") { it.text.trim() },
                r.minOf { it.left }, r.minOf { it.top }, r.maxOf { it.right }, r.maxOf { it.bottom })
        }
    }
}

/**
 * Stan ekranu potwierdzenia (czysty kod): teksty pól, które użytkownik może poprawić, + informacja, które pola ruszył ręcznie.
 * [sync] wpisuje nowe odczyty tylko do pól nietkniętych. Zapis jest możliwy dopiero po [build] z zaznaczonym „sprawdzone z opakowaniem”.
 */
data class LabelEdit(
    val texts: Map<LabelField, String> = emptyMap(),
    val touched: Set<LabelField> = emptySet(),
    val name: String = "", val brand: String = "", val barcode: String = "", val pieceWeight: String = "",
    val portionLabel: String = "", val portionLabelTouched: Boolean = false,
    val nameTouched: Boolean = false, val brandTouched: Boolean = false, val barcodeTouched: Boolean = false, val pieceTouched: Boolean = false,
    val checkedWithPackage: Boolean = false,
    /** Gęstość (g/ml) wpisana przez użytkownika — WYMAGANA dla etykiety na 100 ml; bez wartości domyślnej i bez 1 g/ml. */
    val density: String = "",
    val chosenCaptures: Map<LabelField, CaptureChoice> = emptyMap(),
    val sourceCodes: Set<String> = emptySet(),
    private val evidence: MergedLabel? = null,
    private val decidedCodes: Set<String> = emptySet()
) {
    companion object {
        fun fmt(v: Double): String = when {
            v == Math.floor(v) && v < 1e9 -> v.toLong().toString()
            else -> String.format(Locale.US, "%.2f", v).trimEnd('0').trimEnd('.').replace('.', ',')
        }
        fun parse(s: String): Double? = s.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }
    }

    /** Nowe odczyty trafiają tylko do pól, których użytkownik nie ruszył; zmiana odczytów cofa zaznaczenie „sprawdzone z opakowaniem”. */
    fun sync(m: MergedLabel, startName: String = "", startBarcode: String = ""): LabelEdit {
        val t = LinkedHashMap(texts)
        val kept = chosenCaptures.filter { (f, c) -> c in m.captureChoices[f].orEmpty() &&
            (c.reading.basis == CaptureBasis.UNKNOWN || c.reading.basis == m.captureBasis) }
        val stillTouched = touched - (chosenCaptures.keys - kept.keys)
        for (f in LabelField.values()) if (f !in stillTouched) {
            val v = m.values[f]?.value
            if (v != null) t[f] = fmt(v) else t.remove(f)
        }
        val newName = if (nameTouched) name else (startName.ifBlank { m.name.orEmpty() })
        val newBrand = if (brandTouched) brand else m.brand.orEmpty()
        val codes = (m.barcodeConflict + listOfNotNull(m.barcode, startBarcode))
            .map(Ean::clean).filter(String::isNotEmpty).toSet()
        val newCode = when {
            barcodeTouched && codes == sourceCodes -> barcode
            codes.size > 1 -> ""
            else -> m.barcode ?: startBarcode
        }
        val newPortionLabel = if (portionLabelTouched) portionLabel else m.portionLabel.orEmpty()
        val newPiece = if (pieceTouched) pieceWeight else (m.pieceG?.let { fmt(it) } ?: "")
        val changed = m != evidence || codes != sourceCodes || newPiece != pieceWeight || t != texts || newName != name || newBrand != brand || newCode != barcode || newPortionLabel != portionLabel
        return copy(
            texts = t, touched = stillTouched, chosenCaptures = kept, name = newName, brand = newBrand,
            barcodeTouched = barcodeTouched && codes == sourceCodes,
            barcode = newCode, pieceWeight = newPiece, portionLabel = newPortionLabel,
            evidence = m, sourceCodes = codes, decidedCodes = decidedCodes.takeIf { it == codes }.orEmpty(),
            checkedWithPackage = checkedWithPackage && !changed && kept == chosenCaptures
        )
    }

    fun set(f: LabelField, text: String) = copy(texts = texts + (f to text), touched = touched + f, chosenCaptures = chosenCaptures - f, checkedWithPackage = false)
    fun chooseCapture(choice: CaptureChoice): LabelEdit {
        val f = choice.reading.field
        return choose(f, choice.reading.value).copy(chosenCaptures = chosenCaptures + (f to choice))
    }
    fun pendingCaptures(m: MergedLabel) = m.captureChoices.keys.filter { it !in touched && m.hasCaptureConflict(it) }
    fun choose(f: LabelField, value: Double) = set(f, fmt(value))
    fun withName(v: String) = copy(name = v, nameTouched = true, checkedWithPackage = false)
    fun withBrand(v: String) = copy(brand = v, brandTouched = true, checkedWithPackage = false)
    fun withBarcode(v: String) = copy(barcode = v, barcodeTouched = true, checkedWithPackage = false, decidedCodes = sourceCodes)
    fun withPortionLabel(v: String) = copy(portionLabel = v, portionLabelTouched = true, checkedWithPackage = false)
    fun withPiece(v: String) = copy(pieceWeight = v, pieceTouched = true, checkedWithPackage = false)
    fun comparison(p: ProductData, m: MergedLabel): String {
        val n = p.nutrients
        val basis = if (!p.portionBased) "100 g" else buildString {
            append(p.portionLabel.orEmpty().ifBlank { "porcja" })
            p.pieceWeightG?.let { append(" (${fmt(it)} g)") }
        }
        val portion = m.portionSize?.let { " · porcja ${fmt(it)} ${m.portionSizeUnit.orEmpty()}" }.orEmpty()
        val readBasis = when {
            m.portionMode -> m.portionLabel ?: "porcja"
            m.basisMl -> "100 ml"
            else -> "100 g"
        }
        fun field(f: LabelField) = texts[f]?.takeIf(String::isNotBlank) ?: "?"
        return "Katalog · ${p.displayName} · na $basis\n" +
            "${fmt(n.kcal)} kcal · B ${fmt(n.proteinG)} g · T ${fmt(n.fatG)} g · W ${fmt(n.carbsG)} g\n" +
            "Etykieta · na $readBasis$portion\n" +
            "${field(LabelField.KCAL)} kcal · B ${field(LabelField.PROTEIN)} g · T ${field(LabelField.FAT)} g · W ${field(LabelField.CARBS)} g\n" +
            "Sprawdź podstawę i kod. Ten odczyt nie zmienia karty w katalogu."
    }

    fun withChecked(c: Boolean) = copy(checkedWithPackage = c)

    fun values(): Map<LabelField, Double?> = LabelField.values().associateWith { f -> texts[f]?.let { parse(it) } }

    /** Błędy pól tekstowych (nie-liczba), zanim zadziała kontrola wartości. */
    fun badFields(): List<LabelField> = texts.filter { (_, s) -> s.isNotBlank() && parse(s) == null }.keys.toList()

    fun issues(m: MergedLabel): LabelIssues = LabelChecks.check(values(), m.conflicts.keys)

    /** Niemożliwe wartości (np. zgubiony przecinek: nasycone 530 g przy tłuszczu 76,3 g) — blokują zapis do poprawy; podpowiedzi tylko jako przycisk. */
    fun plausibility(m: MergedLabel): List<FieldIssue> {
        val own = LabelPlausibility.check(values(), m.portionMode)
        val cross = crossCheck(m).issues.filter { ci -> own.none { it.field == ci.field } }
        return own + cross
    }

    fun withDensity(t: String) = copy(density = t, checkedWithPackage = false)
    /** Gęstość z pola (g/ml); null = brak albo poza rozsądnym zakresem 0,2–3 g/ml. */
    fun densityValue(): Double? = parse(density)?.takeIf { it in 0.2..3.0 }

    /** Sprawdzenie krzyżowe kolumn „na 100” i „w porcji” (po poprawkach użytkownika); nie dotyczy produktu liczonego w porcjach. */
    fun crossCheck(m: MergedLabel): LabelCrossCheck.Result =
        if (m.portionMode) LabelCrossCheck.Result(emptyList(), emptyMap())
        else LabelCrossCheck.check(values(), m.portionColumn, m.portionSize, m.portionSizeUnit, m.basisMl, densityValue())

    /** Etykieta na 100 ml bez poprawnej gęstości: zapis zablokowany (komunikat mówi, co wpisać). */
    fun densityIssue(m: MergedLabel): String? =
        if (m.basisMl && !m.portionMode && densityValue() == null) "Etykieta podaje wartości na 100 ml — wpisz gęstość produktu (g/ml, 0,2–3), żeby przeliczyć na 100 g. Nie przyjmuję jej domyślnie." else null

    /** Przeliczenie „na 100 ml” → „na 100 g”: wartość ÷ gęstość (np. 704 kcal/100 ml przy 0,92 g/ml = 765 kcal/100 g). */
    fun per100g(v: Double, density: Double): Double = v / density

    /** Pewność per pole: wartości zmienione ręcznie = wysoka; reszta z odczytu (zgodne zdjęcia > pojedynczy OCR > AI / przeliczone). */
    fun confidence(m: MergedLabel): Map<LabelField, MicroConfidence> = LabelField.values().associateWith { f -> if (f in touched) MicroConfidence.HIGH else m.values[f]?.confidence ?: MicroConfidence.MEDIUM }

    /** Budowa produktu — wymaga zaznaczenia „sprawdzone z opakowaniem”; bez niego nic nie powstaje. */
    fun build(m: MergedLabel, nowMs: Long = 0L): LabelBuild {
        if (evidence != null && evidence != m)
            return LabelBuild.Errors(listOf("Odczyt lub podstawa przeliczenia zmieniły się. Sprawdź wartości ponownie."))
        val codes = sourceCodes + m.barcodeConflict.map(Ean::clean)
        if (codes.size > 1 && (codes != decidedCodes || !Ean.isValid(barcode) || Ean.clean(barcode) !in codes))
            return LabelBuild.Errors(listOf("Odczyty kodu różnią się. Wybierz kod z opakowania albo usuń błędne zdjęcie."))
        val pending = pendingCaptures(m)
        if (pending.isNotEmpty()) return LabelBuild.Errors(listOf("Wybierz odczyt lub wpisz wartość dla pól: " + pending.joinToString { it.label }))
        if (!checkedWithPackage) return LabelBuild.Errors(listOf("Potwierdź, że liczby są sprawdzone z opakowaniem — bez tego nie zapiszę produktu."))
        val bad = badFields()
        if (bad.isNotEmpty()) return LabelBuild.Errors(bad.map { "${it.label}: „${texts[it]}” nie jest liczbą." })
        val implausible = plausibility(m)
        if (implausible.isNotEmpty()) return LabelBuild.Errors(implausible.map { "${it.field.label}: ${it.message}." })
        densityIssue(m)?.let { return LabelBuild.Errors(listOf(it)) }
        val piece = pieceWeight.takeIf { it.isNotBlank() }?.let { parse(it) ?: return LabelBuild.Errors(listOf("Waga sztuki: „$pieceWeight” nie jest liczbą.")) }
        val d = if (m.basisMl && !m.portionMode) densityValue() else null
        val vals = if (d != null) values().mapValues { (_, v) -> v?.let { per100g(it, d) } } else values()
        val built = LabelProductBuilder.build(name, brand, barcode, piece, vals, confidence(m), m.conflicts.keys, nowMs, portionBased = m.portionMode, portionLabel = portionLabel)
        return if (d != null && built is LabelBuild.Ok) built.copy(product = built.product.copy(densityGPerMl = d)) else built
    }
}
