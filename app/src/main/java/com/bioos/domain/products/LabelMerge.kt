package com.bioos.domain.products

import com.bioos.domain.micro.MicroConfidence
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

enum class ReadOrigin(val label: String) { LOCAL("lokalnie (OCR na telefonie)"), AI("AI ze zdjęcia") }

/** Odczyt z jednego zdjęcia (lokalny OCR albo AI) razem z kodem kreskowym ze zdjęcia, jeśli był widoczny. */
data class PhotoReading(val photo: Int, val origin: ReadOrigin, val reading: LabelReading, val barcode: String? = null)

/** Kandydat na wartość pola (na 100 g): skąd, z którego zdjęcia i czy po przeliczeniu z porcji. */
data class Candidate(val value: Double, val origin: ReadOrigin, val photo: Int, val converted: Boolean)

/** Wartość pola po scaleniu. [confidence]: HIGH = zgodne odczyty z ≥ 2 zdjęć, MEDIUM = jeden odczyt lokalny, LOW = AI / przeliczone z porcji / kolumny niepewne. */
data class MergedValue(val value: Double, val origin: ReadOrigin, val photo: Int, val converted: Boolean, val confidence: MicroConfidence, val agreedPhotos: Int, val byOrder: Boolean = false)

data class MergedLabel(
    val values: Map<LabelField, MergedValue>,
    /** Pola ze sprzecznymi odczytami (różne zdjęcia podały różne liczby) — użytkownik wybiera; do czasu wyboru pole jest puste. */
    val conflicts: Map<LabelField, List<Candidate>>,
    val portionG: Double?, val packageG: Double?, val pieceG: Double?, val portionsPerPack: Double?,
    val barcode: String?, val barcodeConflict: List<String>,
    val name: String?, val brand: String?,
    val warnings: List<String>,
    /** Produkt liczony w porcjach/sztukach: tabela ma tylko wartości NA PORCJĘ i nie podano wagi porcji — [values] to wartości na porcję, bez przeliczania na 100 g. */
    val portionMode: Boolean = false,
    val portionLabel: String? = null,
    /** Pary „nazwa → wartość” z podglądu i pozycje nieśledzone (zwinięty blok „pominięte”). */
    val pairs: List<PairedRow> = emptyList(),
    val skipped: List<SkippedRow> = emptyList(),
    val pairProblems: List<String> = emptyList()
) {
    val missingRequired: List<LabelField> get() = LabelField.REQUIRED.filter { it !in values }
    fun originOf(f: LabelField): ReadOrigin? = values[f]?.origin
}

/**
 * Scala odczyty ze WSZYSTKICH zdjęć w jeden produkt: pola z różnych zdjęć uzupełniają się, zgodne odczyty się potwierdzają, sprzeczne trafiają do wyboru.
 * Przeliczenie „na porcję” → „na 100 g” tylko z jawną wagą porcji (oznaczone jako przeliczone, pewność niska). Odczyt AI nigdy nie nadpisuje odczytu lokalnego.
 */
object LabelMerge {
    private fun agree(f: LabelField, a: Double, b: Double): Boolean = abs(a - b) <= max(f.agreeAbs, LabelParams.AGREE_REL * max(abs(a), abs(b)))

    fun merge(readings: List<PhotoReading>): MergedLabel {
        val ordered = readings.sortedWith(compareBy({ it.origin.ordinal }, { it.photo }))
        val warnings = ArrayList<String>()
        val portionG = ordered.firstNotNullOfOrNull { it.reading.portionG }
        val packageG = ordered.firstNotNullOfOrNull { it.reading.packageG }
        val pieceG = ordered.firstNotNullOfOrNull { it.reading.pieceG }
        val perPack = ordered.firstNotNullOfOrNull { it.reading.portionsPerPack }
        val portions = ordered.mapNotNull { it.reading.portionG }.distinct()
        if (portions.size > 1) warnings += "Zdjęcia podają różne wagi porcji (${portions.joinToString { fmt(it) + " g" }}) — użyto ${fmt(portions.first())} g, sprawdź."

        val values = LinkedHashMap<LabelField, MergedValue>(); val conflicts = LinkedHashMap<LabelField, List<Candidate>>()
        val allPairs = ordered.flatMap { it.reading.pairs }
        val orderFields = allPairs.filter { it.byOrder }.mapNotNull { it.field }.toSet()
        // tylko wartości na porcję i brak wagi porcji → produkt liczony w porcjach (suplementy): zostają wartości na porcję, bez przeliczania na 100 g
        val portionMode = ordered.none { it.reading.per100.isNotEmpty() } && portionG == null && ordered.any { it.reading.perPortion.isNotEmpty() }
        if (portionMode) {
            for (f in LabelField.values()) {
                val cands = ordered.mapNotNull { r -> r.reading.perPortion[f]?.let { Candidate(it, r.origin, r.photo, false) to r.reading.columnsAssumed } }
                val local = cands.filter { it.first.origin == ReadOrigin.LOCAL }
                val pool = local.ifEmpty { cands }
                if (pool.isNotEmpty()) resolve(f, pool.map { it.first }, assumed = pool.any { it.second }, values, conflicts)
            }
        } else for (f in LabelField.values()) {
            val explicit = ordered.mapNotNull { r -> r.reading.per100[f]?.let { Candidate(it, r.origin, r.photo, false) to r.reading.columnsAssumed } }
            // odczyt AI uzupełnia tylko to, czego lokalnie nie ustalono
            val hasLocal = explicit.any { it.first.origin == ReadOrigin.LOCAL }
            val pool = (if (hasLocal) explicit.filter { it.first.origin == ReadOrigin.LOCAL } else explicit)
            if (pool.isNotEmpty()) { resolve(f, pool.map { it.first }, assumed = pool.any { it.second }, values, conflicts); continue }
            val converted = ordered.mapNotNull { r ->
                val v = r.reading.perPortion[f] ?: return@mapNotNull null
                val pg = r.reading.portionG ?: portionG ?: return@mapNotNull null
                if (pg <= 0.0) null else Candidate(v * 100.0 / pg, r.origin, r.photo, true)
            }
            if (converted.isNotEmpty()) resolve(f, converted, assumed = true, values, conflicts)
            else if (ordered.any { f in it.reading.perPortion }) warnings += "${f.label}: jest tylko wartość na porcję, a nie ma wagi porcji — nie przeliczam na 100 g."
        }
        for (f in orderFields) values[f]?.let { values[f] = it.copy(byOrder = true) }
        val codes = ordered.mapNotNull { it.barcode }.distinct()
        val plabel = ordered.firstNotNullOfOrNull { it.reading.portionLabel }
        val skipped = ordered.flatMap { it.reading.skipped }.distinctBy { it.name.lowercase() }
        val problems = ordered.flatMap { it.reading.pairProblems }.distinct()
        val name = ordered.firstNotNullOfOrNull { it.reading.name?.takeIf { n -> n.isNotBlank() } }
        val brand = ordered.firstNotNullOfOrNull { it.reading.brand?.takeIf { n -> n.isNotBlank() } }
        ordered.flatMap { it.reading.warnings }.distinct().forEach { warnings += it }
        return MergedLabel(values, conflicts, portionG, packageG, pieceG, perPack, codes.firstOrNull(), if (codes.size > 1) codes else emptyList(), name, brand, warnings, portionMode, plabel, allPairs.distinctBy { it.section to it.name.lowercase() }, skipped, problems)
    }

    private fun resolve(f: LabelField, cands: List<Candidate>, assumed: Boolean, values: MutableMap<LabelField, MergedValue>, conflicts: MutableMap<LabelField, List<Candidate>>) {
        val first = cands.first()
        val group = cands.filter { agree(f, first.value, it.value) }
        if (group.size == cands.size) {
            val photos = cands.map { it.photo }.distinct().size
            val conf = when {
                first.origin == ReadOrigin.AI || first.converted || assumed -> MicroConfidence.LOW
                photos >= 2 -> MicroConfidence.HIGH
                else -> MicroConfidence.MEDIUM
            }
            values[f] = MergedValue(first.value, first.origin, first.photo, first.converted, conf, photos)
        } else {
            conflicts[f] = cands.distinctBy { (it.value * 100).roundToInt() }
        }
    }

    private fun fmt(v: Double) = if (v == Math.floor(v)) v.toLong().toString() else "%.1f".format(java.util.Locale.US, v)
}

/** Wynik kontroli (w kodzie): [errors] blokują zapis do czasu poprawy, [warnings] tylko informują. */
data class LabelIssues(val errors: List<String>, val warnings: List<String>) { val ok: Boolean get() = errors.isEmpty() }

object LabelChecks {
    /** Kontrola wartości w edytorze (po poprawkach użytkownika): wymagane pola, zakresy, spójność kcal z makro, cukry/nasycone ≤ rodzic, sprzeczności. */
    fun check(values: Map<LabelField, Double?>, conflicts: Set<LabelField> = emptySet()): LabelIssues {
        val errors = ArrayList<String>(); val warnings = ArrayList<String>()
        for (f in LabelField.REQUIRED) if (values[f] == null) errors += "Brak: ${f.label.lowercase()} — uzupełnij z opakowania."
        conflicts.forEach { f -> if (values[f] == null) errors += "${f.label}: zdjęcia podają różne liczby — wybierz właściwą." }
        for ((f, v) in values) {
            if (v == null) continue
            if (v < 0.0 || !v.isFinite()) { errors += "${f.label}: wartość ujemna lub nieczytelna."; continue }
            when {
                f == LabelField.KCAL && v > ProductValidation.MAX_KCAL_100G -> errors += "Energia: ${v.roundToInt()} kcal na 100 g jest poza zakresem (max ${ProductValidation.MAX_KCAL_100G.roundToInt()})."
                f.isMacro && v > 100.0 -> errors += "${f.label}: ${v.roundToInt()} g na 100 g jest poza zakresem (max 100 g)."
                f.micro != null && !f.isMacro && v > f.micro.maxPer100g -> errors += "${f.label}: $v ${f.unit} na 100 g jest poza rozsądnym zakresem — sprawdź jednostkę (mg/µg)."
            }
        }
        val p = values[LabelField.PROTEIN]; val c = values[LabelField.CARBS]; val t = values[LabelField.FAT]; val k = values[LabelField.KCAL]
        if (p != null && c != null && t != null) {
            if (p + c + t > 102.0) errors += "Białko + tłuszcz + węglowodany przekraczają 100 g na 100 g produktu — sprawdź liczby."
            else if (k != null) {
                val expected = 4 * p + 4 * c + 9 * t
                val tol = max(LabelParams.KCAL_TOLERANCE_MIN_ABS, LabelParams.KCAL_TOLERANCE * max(expected, k))
                if (abs(k - expected) > tol) warnings += "Energia (${k.roundToInt()} kcal) nie zgadza się z makro (z B/W/T wychodzi ok. ${expected.roundToInt()} kcal) — sprawdź z opakowaniem."
            }
        }
        val sat = values[LabelField.SATURATED]; val sug = values[LabelField.SUGARS]
        if (sat != null && t != null && sat > t + LabelParams.SUBFIELD_SLACK_G) errors += "Nasycone (${fmtN(sat)} g) nie mogą przekraczać tłuszczu (${fmtN(t)} g)."
        if (sug != null && c != null && sug > c + LabelParams.SUBFIELD_SLACK_G) errors += "Cukry (${fmtN(sug)} g) nie mogą przekraczać węglowodanów (${fmtN(c)} g)."
        return LabelIssues(errors, warnings)
    }

    private fun fmtN(v: Double) = if (v == Math.floor(v)) v.toLong().toString() else "%.1f".format(java.util.Locale.US, v)
}
