package com.bioos.domain.nutrition

import com.bioos.domain.dishes.IngredientRef
import com.bioos.domain.kitchen.AmountInput
import com.bioos.domain.kitchen.AmountResult
import com.bioos.domain.products.ProductData
import com.bioos.domain.quality.CorrectionRisk

/** Szkic NOWEGO składnika w edycji wpisu (2e3): produkt wybrany jawnie z paska wyboru + ilość wpisana w polu z jednostkami. Dopóki jedno z nich nie jest rozstrzygnięte, składnika nie da się dodać. */
data class NewIngredientDraft(val product: ProductData, val text: String = "")

/**
 * Reguły dodania składnika do istniejącego wpisu dziennika (2e3). Tylko tłumaczenie wejścia na [IngredientRef]; sumy liczy wyłącznie silnik dań w [com.bioos.data.dishes.LogEditService]
 * (jedno źródło prawdy, ten sam zapis co zmiana gramatury), „dzień niepełny” wynika z nowych sum dnia istniejącym mechanizmem (`DayStatusRecorder`).
 */
object LogAdd {
    /** Najwięcej składników w jednym wpisie (ochrona przed pomyłką; spójne z limitem w serwisie). */
    const val MAX_INGREDIENTS = 30

    /** Ilość z pola: g, ml, łyżka, szklanka, szt. — z danymi WYBRANEGO produktu (gęstość, waga sztuki). Brak danych = [AmountResult.Bad] z prośbą o gramy (nigdy domyślne 1 g/ml). Puste pole = null. */
    fun result(d: NewIngredientDraft): AmountResult? = d.text.takeIf { it.isNotBlank() }?.let { AmountInput.parse(it, d.product, d.product.name) }

    fun canAdd(d: NewIngredientDraft?, currentCount: Int): Boolean = d != null && result(d) is AmountResult.Ok && currentCount < MAX_INGREDIENTS

    fun atLimit(currentCount: Int): Boolean = currentCount >= MAX_INGREDIENTS

    /**
     * Składnik o dużym wpływie na kalorie (olej, oliwa, masło, ser, mąka, cukier — ta sama reguła co „Moje domyślne”, [CorrectionRisk.highImpact]): dodanie wymaga osobnego potwierdzenia.
     * Sprawdzamy nazwę produktu (i markę), nie wpisaną frazę.
     */
    fun needsExtraConfirmation(p: ProductData): Boolean = CorrectionRisk.highImpact(listOfNotNull(p.name, p.brand).joinToString(" "))

    /** Dopisuje składnik na koniec listy: gramy z pola, pole tekstowe nowej linii pokazuje gramy (jak przy zapisanych składnikach). null = szkic niegotowy albo limit. */
    fun apply(refs: List<IngredientRef>, texts: List<String>, d: NewIngredientDraft): Pair<List<IngredientRef>, List<String>>? {
        val ok = result(d) as? AmountResult.Ok ?: return null
        if (refs.size >= MAX_INGREDIENTS) return null
        return (refs + IngredientRef(d.product.id, d.product.name, ok.grams)) to (texts + LogEditInputs.fmt(ok.grams))
    }
}
