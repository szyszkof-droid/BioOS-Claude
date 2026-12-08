package com.bioos.domain.products

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** Wartość z tabeli odczytana przez model (bez przeliczeń): ilość i jednostka dokładnie jak na etykiecie; %NRV jest ignorowane. */
data class AiValue(val amount: Double?, val unit: String?, val nrvPercent: Double?, val confidence: String?)
data class AiRow(val name: String, val value: AiValue)
data class AiSection(val header: String?, val names: List<String>, val values: List<AiValue>, val rows: List<AiRow>)

/** Odpowiedź modelu na JEDNO zapytanie ze WSZYSTKIMI zdjęciami sesji (tabela może być rozdzielona między zdjęcia). */
data class LabelRowsResult(
    val name: String?, val brand: String?,
    /** „porcja” / „100g” / null (nieznana). */
    val basis: String?, val portionLabel: String?, val portionG: Double?,
    val sections: List<AiSection>, val unpaired: List<String>
)

object LabelRowsJson {
    fun parse(raw: String): LabelRowsResult? {
        val a = raw.indexOf('{'); val b = raw.lastIndexOf('}')
        if (a < 0 || b <= a) return null
        val o = runCatching { JSONObject(raw.substring(a, b + 1)) }.getOrNull() ?: return null
        fun str(j: JSONObject, k: String) = if (j.has(k) && !j.isNull(k)) j.optString(k).trim().takeIf { it.isNotEmpty() && it != "null" } else null
        fun num(j: JSONObject, k: String) = AiNumber.read(j, k)
        fun value(j: JSONObject) = AiValue(num(j, "ilosc"), str(j, "jednostka"), num(j, "nrv"), str(j, "pewnosc"))
        val sections = ArrayList<AiSection>()
        val arr = o.optJSONArray("sekcje") ?: JSONArray()
        for (i in 0 until arr.length()) {
            val s = arr.optJSONObject(i) ?: continue
            val names = s.optJSONArray("nazwy")?.let { n -> (0 until n.length()).map { n.optString(it).trim() }.filter { it.isNotEmpty() } }.orEmpty()
            val values = s.optJSONArray("wartosci")?.let { n -> (0 until n.length()).mapNotNull { n.optJSONObject(it)?.let(::value) } }.orEmpty()
            val rows = s.optJSONArray("wiersze")?.let { n -> (0 until n.length()).mapNotNull { k -> n.optJSONObject(k)?.let { r -> str(r, "nazwa")?.let { nm -> AiRow(nm, value(r)) } } } }.orEmpty()
            sections += AiSection(str(s, "naglowek"), names, values, rows)
        }
        val unpaired = o.optJSONArray("niesparowane")?.let { n -> (0 until n.length()).map { n.optString(it).trim() }.filter { it.isNotEmpty() } }.orEmpty()
        if (sections.isEmpty() && str(o, "nazwa") == null) return null
        return LabelRowsResult(str(o, "nazwa"), str(o, "marka"), str(o, "podstawa")?.lowercase(Locale.ROOT), str(o, "porcja"), num(o, "porcja_g"), sections, unpaired)
    }
}

/** Zamiana odpowiedzi modelu na [LabelReading]: pary po kolejności liczy KOD (liczba nazw musi równać się liczbie wartości w sekcji), liczby idą tą samą ścieżką co OCR. */
object LabelRows {
    private fun fmt(v: Double) = if (v == Math.floor(v)) v.toLong().toString() else String.format(Locale.US, "%.3f", v).trimEnd('0').trimEnd('.')

    private fun valueText(v: AiValue): String? = v.amount?.let { "${fmt(it)} ${v.unit.orEmpty()}".trim() }

    fun toReading(r: LabelRowsResult): LabelReading {
        val warnings = ArrayList<String>(); val problems = ArrayList<String>()
        val pairs = ArrayList<PairedRow>(); val lines = ArrayList<String>()
        for (s in r.sections) {
            val label = s.header?.let { "sekcja „$it”" } ?: "sekcja"
            when {
                s.names.isNotEmpty() && s.names.size == s.values.size -> s.names.zip(s.values).forEach { (n, v) ->
                    val t = valueText(v)
                    if (t == null) problems += "$label: „$n” — wartość nieczytelna (do poprawy)."
                    else { pairs += PairedRow(s.header, n, t, null, true); lines += "$n $t" }
                }
                s.rows.isNotEmpty() && s.names.isEmpty() && s.values.isEmpty() -> s.rows.forEach { row ->
                    val t = valueText(row.value)
                    if (t == null) problems += "$label: „${row.name}” — wartość nieczytelna (do poprawy)."
                    else { pairs += PairedRow(s.header, row.name, t, null, false); lines += "${row.name} $t" }
                }
                s.names.isNotEmpty() || s.values.isNotEmpty() ->
                    problems += "$label: ${s.names.size} nazw, ale ${s.values.size} wartości — nie sparowano, niczego nie zgadujemy. Popraw ręcznie albo zrób zdjęcia z nakładaniem (z nagłówkami sekcji)."
            }
        }
        r.unpaired.forEach { problems += "Model nie sparował: $it" }
        // nagłówek kolumn: model mówi, jaka to podstawa; dalej liczy zwykły parser (jednostki, µg→IU, sól→sód, kJ→kcal)
        val header = when (r.basis) { "porcja", "portion" -> "na porcję"; "100g", "100 g" -> "na 100 g"; else -> "" }
        val base = LabelTable.parse((listOf(header) + lines).joinToString("\n"))
        if (header.isEmpty()) warnings += "Model nie rozpoznał, czy wartości są na porcję czy na 100 g — przyjęto na 100 g. Sprawdź."
        val resolved = pairs.map { p -> p.copy(field = LabelTable.fieldFor(PolishText.fold(p.name))) }
        val skipped = (resolved.filter { it.field == null }.map { SkippedRow(it.name, it.value) } + base.skipped).distinctBy { it.name.lowercase() }
        return base.copy(
            name = r.name, brand = r.brand, portionG = base.portionG ?: r.portionG, portionLabel = r.portionLabel ?: base.portionLabel,
            pairs = resolved, skipped = skipped, pairProblems = problems,
            warnings = (base.warnings + warnings + (if (resolved.any { it.byOrder }) listOf("Model podał nazwy i wartości osobno — sparowano kolejnością; sprawdź każdy wiersz.") else emptyList()) + problems).distinct()
        )
    }
}
