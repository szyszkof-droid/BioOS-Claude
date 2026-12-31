package com.bioos.domain.kitchen

import com.bioos.domain.dishes.QuantityParser
import com.bioos.domain.products.ProductData

/** Wynik wpisania ilości w polu tekstowym: gramy z opisem skąd (np. „200 ml = 206 g !”) albo komunikat, czego brakuje. */
sealed class AmountResult {
    /** [label] = tekst do pokazania pod polem; [assumed] = wynik opiera się na założeniu (gęstość z listy zakładanych, nie z danych produktu) — oznaczany „!”. */
    data class Ok(val grams: Double, val label: String, val assumed: Boolean) : AmountResult()
    data class Bad(val message: String) : AmountResult()
}

/**
 * Pole ilości przy pozycji szkicu (po wyborze produktu, „Więcej”, brak ilości, przegląd): liczba z jednostką — g, ml, łyżka, łyżeczka, szklanka, szt. — zamieniana na gramy
 * TYM SAMYM mechanizmem co czat ([MeasureResolver]: porcje i gęstość z danych produktu → znane gęstości płynów z założeniem „!”). Sama liczba = gramy.
 * Brak udokumentowanej gęstości albo wagi sztuki = prośba o gramy; nigdy domyślne 1 g/ml ani zgadywana waga sztuki.
 */
object AmountInput {
    const val MAX_GRAMS = 10_000.0
    const val PLACEHOLDER = "np. 200 ml, 1 łyżka, 150 g"
    private val PLAIN = Regex("""^\d+(?:[.,]\d+)?$""")
    private val GRAMS = Regex("""^(\d+(?:[.,]\d+)?)\s*(?:g|gr|gram|gramy|gramów|gramow)\.?$""", RegexOption.IGNORE_CASE)

    /** Zachowaj wejście, jeśli przelicznik może zależeć od karty wybranego produktu. */
    fun conversionInput(text: String): String? =
        text.trim().takeUnless { PLAIN.matches(it) || GRAMS.matches(it) }

    private val PIECES = Regex("""^(\d+(?:[.,]\d+)?)\s*(?:szt|sztuk|sztuki|sztuka|sz)\.?$""", RegexOption.IGNORE_CASE)
    private val SLICES = Regex("""^(\d+(?:[.,]\d+)?)\s*(kromk[aięe]|kromek|plaster(?:ek|ki|ków|kow)?|plastry|plastrów|plastrow)\.?$""", RegexOption.IGNORE_CASE)

    private fun fmt(v: Double) = if (Math.abs(v - Math.rint(v)) < 0.05) Math.round(v).toString() else "%.1f".format(java.util.Locale("pl", "PL"), v)

    /** [product] = produkt pozycji (null: jeszcze nieznany — wtedy tylko gramy albo płyny o znanej gęstości); [spokenName] = nazwa z wypowiedzi (dla gęstości płynów). */
    fun parse(text: String, product: ProductData?, spokenName: String = ""): AmountResult {
        val t = text.trim().replace(Regex("\\s+"), " ")
        if (t.isEmpty()) return AmountResult.Bad("Wpisz ilość, np. 200 ml, 1 łyżka, 150 g.")
        if (PLAIN.matches(t)) return grams(t.replace(',', '.').toDouble(), "")
        GRAMS.matchEntire(t)?.let { return grams(it.groupValues[1].replace(',', '.').toDouble(), "") }
        val name = product?.displayName ?: spokenName
        SLICES.matchEntire(t)?.let { m ->
            val count = m.groupValues[1].replace(',', '.').toDouble()
            val unitWord = m.groupValues[2]
            if (product != null) {
                AssumedCulinaryMeasures.sliceWeight(product, unitWord)?.let { hit ->
                    val g = hit.grams * count
                    return grams(g, "${fmt(count)} $unitWord × ${fmt(hit.grams)} g = ${fmt(g)} g ! — założenie: ${hit.what}", assumed = true)
                }
                return AmountResult.Bad("Nie znam wagi miary „$unitWord” dla „$name” — podaj gramy.")
            }
            return AmountResult.Bad("Podaj dokładną ilość w gramach, ml albo sztukach.")
        }
        val pieceCount = PIECES.matchEntire(t)?.groupValues?.get(1)?.replace(',', '.')?.toDouble()
        val q = QuantityParser.parse(t).let { if (pieceCount != null) it.copy(pieces = pieceCount) else it }
        if (!q.hasAmount && q.pieces == null) return AmountResult.Bad("Nie rozpoznano ilości. Wpisz np. 200 ml, 1 łyżka, 2 szt. albo 150 g.")
        if (q.smallAmount || q.range || (pieceCount == null && q.pieceUnit != null)) return AmountResult.Bad("Podaj dokładną ilość w gramach, ml albo sztukach.")
        q.pieces?.let { n ->
            if (q.grams != null || q.ml != null || q.house != null) return AmountResult.Bad("Wpisz jedną ilość, np. 200 ml albo 2 szt.")
            val knownEach = product?.pieceWeightG?.takeIf { it > 0 && !AssumedCulinaryMeasures.isImplausibleStoredPieceWeight(product) }
            if (knownEach != null) {
                val g = knownEach * n
                return grams(g, "${fmt(n)} szt. × ${fmt(knownEach)} g" + (if (product.pieceWeightAi) " (szacunek AI)" else if (product.pieceWeightDefault) " (waga z USDA)" else "") + " = ${fmt(g)} g", assumed = product.pieceWeightAi)
            }
            if (product != null) {
                AssumedCulinaryMeasures.pieceWeight(product)?.let { hit ->
                    val g = hit.grams * n
                    return grams(g, "${fmt(n)} szt. × ${fmt(hit.grams)} g = ${fmt(g)} g ! — założenie: ${hit.what}", assumed = true)
                }
            }
            return AmountResult.Bad("Nie znam wagi sztuki${name.takeIf { it.isNotBlank() }?.let { " „$it”" }.orEmpty()} — podaj gramy.")
        }
        val outcome = if (product != null) MeasureResolver.resolve(t, product, spokenName)
        else MeasureResolver.gramsWithoutProduct(t, spokenName)?.let { MeasureOutcome.Grams(it, "z listy znanych gęstości płynów", true) }
            ?: MeasureOutcome.Unresolved(
                if (q.ml != null) {
                    spokenName.trim().takeIf { it.isNotEmpty() }?.let { "Nie znam gęstości produktu „$it” do przeliczenia „$t” na gramy — podaj gramy." }
                        ?: "Nie znam gęstości produktu do przeliczenia „$t” na gramy — podaj gramy."
                } else {
                    spokenName.trim().takeIf { it.isNotEmpty() }?.let { "Nie znam wagi miary „$t” dla „$it” — podaj gramy albo ml." }
                        ?: "Nie znam wagi miary „$t” — podaj gramy albo ml."
                }
            )
        return when (outcome) {
            is MeasureOutcome.Unresolved -> AmountResult.Bad(outcome.question)
            is MeasureOutcome.Grams -> grams(outcome.grams, "$t = ${fmt(outcome.grams)} g" + (if (outcome.warn) " ! — ${assumption(outcome.note)}" else ""), assumed = outcome.warn)
        }
    }

    /** Opis założenia bez własnego „!” (jedno „!” stawia etykieta) i z przecinkiem dziesiętnym: „200 ml × 1,03 g/ml (założenie: mleko)”. */
    private fun assumption(note: String) = note.trim().trimEnd('!', ' ').replace(Regex("""(\d)\.(\d)"""), "$1,$2")

    private fun grams(g: Double, label: String, assumed: Boolean = false): AmountResult =
        if (!g.isFinite() || g <= 0.0) AmountResult.Bad("Ilość musi być większa od zera.")
        else if (g > MAX_GRAMS) AmountResult.Bad("Ilość ponad ${fmt(MAX_GRAMS)} g wygląda na pomyłkę — popraw.")
        else AmountResult.Ok(g, label.ifBlank { "${fmt(g)} g" }, assumed)
}
