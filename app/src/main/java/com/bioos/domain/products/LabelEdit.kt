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
    fun build(lines: List<PosLine>): String {
        if (lines.isEmpty()) return ""
        val sorted = lines.sortedBy { it.cy }
        val rows = ArrayList<MutableList<PosLine>>()
        for (l in sorted) {
            val row = rows.lastOrNull()
            val rowCy = row?.map { it.cy }?.average()?.toFloat()
            val h = row?.map { it.height }?.average()?.toFloat() ?: l.height
            if (row != null && rowCy != null && kotlin.math.abs(l.cy - rowCy) <= 0.6f * maxOf(h, l.height, 1f)) row += l else rows += mutableListOf(l)
        }
        return rows.joinToString("\n") { r -> r.sortedBy { it.left }.joinToString(" ") { it.text.trim() } }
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
    val checkedWithPackage: Boolean = false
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
        for (f in LabelField.values()) if (f !in touched) {
            val v = m.values[f]?.value
            if (v != null) t[f] = fmt(v) else t.remove(f)
        }
        val newName = if (nameTouched) name else (startName.ifBlank { m.name.orEmpty() })
        val newBrand = if (brandTouched) brand else m.brand.orEmpty()
        val newCode = if (barcodeTouched) barcode else (m.barcode ?: startBarcode)
        val newPortionLabel = if (portionLabelTouched) portionLabel else m.portionLabel.orEmpty()
        val newPiece = if (pieceTouched) pieceWeight else (m.pieceG?.let { fmt(it) } ?: "")
        val changed = t != texts || newName != name || newBrand != brand || newCode != barcode || newPortionLabel != portionLabel
        return copy(texts = t, name = newName, brand = newBrand, barcode = newCode, pieceWeight = newPiece, portionLabel = newPortionLabel, checkedWithPackage = if (changed) false else checkedWithPackage)
    }

    fun set(f: LabelField, text: String) = copy(texts = texts + (f to text), touched = touched + f, checkedWithPackage = false)
    fun choose(f: LabelField, value: Double) = set(f, fmt(value))
    fun withName(v: String) = copy(name = v, nameTouched = true, checkedWithPackage = false)
    fun withBrand(v: String) = copy(brand = v, brandTouched = true, checkedWithPackage = false)
    fun withBarcode(v: String) = copy(barcode = v, barcodeTouched = true, checkedWithPackage = false)
    fun withPortionLabel(v: String) = copy(portionLabel = v, portionLabelTouched = true, checkedWithPackage = false)
    fun withPiece(v: String) = copy(pieceWeight = v, pieceTouched = true, checkedWithPackage = false)
    fun withChecked(c: Boolean) = copy(checkedWithPackage = c)

    fun values(): Map<LabelField, Double?> = LabelField.values().associateWith { f -> texts[f]?.let { parse(it) } }

    /** Błędy pól tekstowych (nie-liczba), zanim zadziała kontrola wartości. */
    fun badFields(): List<LabelField> = texts.filter { (_, s) -> s.isNotBlank() && parse(s) == null }.keys.toList()

    fun issues(m: MergedLabel): LabelIssues = LabelChecks.check(values(), m.conflicts.keys)

    /** Pewność per pole: wartości zmienione ręcznie = wysoka; reszta z odczytu (zgodne zdjęcia > pojedynczy OCR > AI / przeliczone). */
    fun confidence(m: MergedLabel): Map<LabelField, MicroConfidence> = LabelField.values().associateWith { f -> if (f in touched) MicroConfidence.HIGH else m.values[f]?.confidence ?: MicroConfidence.MEDIUM }

    /** Budowa produktu — wymaga zaznaczenia „sprawdzone z opakowaniem”; bez niego nic nie powstaje. */
    fun build(m: MergedLabel, nowMs: Long = 0L): LabelBuild {
        if (!checkedWithPackage) return LabelBuild.Errors(listOf("Potwierdź, że liczby są sprawdzone z opakowaniem — bez tego nie zapiszę produktu."))
        val bad = badFields()
        if (bad.isNotEmpty()) return LabelBuild.Errors(bad.map { "${it.label}: „${texts[it]}” nie jest liczbą." })
        val piece = pieceWeight.takeIf { it.isNotBlank() }?.let { parse(it) ?: return LabelBuild.Errors(listOf("Waga sztuki: „$pieceWeight” nie jest liczbą.")) }
        return LabelProductBuilder.build(name, brand, barcode, piece, values(), confidence(m), m.conflicts.keys, nowMs, portionBased = m.portionMode, portionLabel = portionLabel)
    }
}
