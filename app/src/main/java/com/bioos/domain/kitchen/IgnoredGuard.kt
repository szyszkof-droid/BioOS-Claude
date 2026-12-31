package com.bioos.domain.kitchen

import com.bioos.domain.dishes.QuantityParser

/** Wynik kontroli listy „zignorowane” od modelu: fragmenty, które wyglądają na składnik z ilością, wracają jako polecenia; reszta zostaje z powodem. */
data class IgnoredSplit(val recovered: List<ToolCall.AddIngredient>, val ignored: List<String>)

/**
 * ZASADA: żaden element wypowiedzi nie jest ignorowany bez widocznego powodu. „Zignorowane” mogą być tylko fragmenty, które nie są składnikiem z ilością
 * (rozmowa, komentarz). Fragment z liczbą/jednostką i nazwą („szklanka coli”, „jajka M 2 szt”) wraca jako polecenie dodania — resztę (gęstość, waga sztuki, brak danych → „do uzupełnienia”) robi wykonawca.
 */
object IgnoredGuard {
    private val DietVerb = Regex("""(?i)^(?:we[źz]|dodaj|dorzu[ćc]|podaj|przynie[śs]|przygotuj|zabierz|ustaw)\s+""")
    private val QUESTION = Regex("""\?\s*$""")

    /**
     * Fragment „zignorowany” przez model, który kod UKOCHAŁ do szkicu (np. samo „Toxic Waste” → pozycja BEZ ILOŚCI), nie jest już pominięty: znika z listy i z komunikatu.
     * Pokryty = wszystkie słowa fragmentu są w nazwie którejś dodanej pozycji ([addedNames] = tylko pozycje faktycznie dodane do szkicu).
     */
    fun dropCovered(ignored: List<String>, addedNames: List<String>): List<String> {
        if (ignored.isEmpty() || addedNames.isEmpty()) return ignored
        val sets = addedNames.map { n -> com.bioos.domain.products.PolishText.tokens(n).map(com.bioos.domain.products.PolishText::fold).toSet() }
        return ignored.filterNot { f ->
            val t = com.bioos.domain.products.PolishText.tokens(f).map(com.bioos.domain.products.PolishText::fold)
            t.isNotEmpty() && sets.any { it.containsAll(t) }
        }
    }

    fun reclassify(ignored: List<String>): IgnoredSplit {
        val recovered = ArrayList<ToolCall.AddIngredient>(); val kept = ArrayList<String>()
        for (f in ignored) {
            val text = f.trim()
            if (text.isEmpty()) continue
            val body = DietVerb.replaceFirst(text, "").trim()
            if (body.isEmpty()) { kept += text; continue }
            val s = ProductPhrase.split(body)
            val q = QuantityParser.parse(body)
            // składnik = jest nazwa ORAZ ilość (liczba+jednostka, sztuki) albo sama jednostka miary; pytania i zdania z dużą liczbą słów to rozmowa
            // Nie odzyskuj z rozmowy samych liczb. Musi istnieć oddzielona od
            // nazwy miara lub jawna jednostka, niezależnie od wyniku gramatyki liczb.
            val detached = s.measure?.any(Char::isLetter) == true || s.unitOnly != null ||
                (s.name != body && (q.grams != null || q.ml != null || q.house != null))
            val looksLikeIngredient = detached && s.name.any(Char::isLetter) && !IngredientDictation.isAmountOnly(body) &&
                !IngredientDictation.invalidExpression(text) && !QUESTION.containsMatchIn(text) && s.name.split(' ').size <= 5
            if (!looksLikeIngredient) { kept += text; continue }
            val quantity = when {
                q.grams != null -> Quantity(grams = q.grams, eggSize = s.eggSize)
                q.pieces != null && q.house == null && q.ml == null -> Quantity(pieces = q.pieces, eggSize = s.eggSize)
                s.measure != null -> Quantity(measure = s.measure, eggSize = s.eggSize)
                else -> Quantity(eggSize = s.eggSize, unitOnly = s.unitOnly)
            }
            recovered += ToolCall.AddIngredient(s.name, quantity)
        }
        return IgnoredSplit(recovered, kept)
    }
}
