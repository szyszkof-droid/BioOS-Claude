package com.bioos.domain.nutrition

import com.bioos.domain.dishes.IngredientRef
import com.bioos.domain.dishes.MealType
import com.bioos.domain.kitchen.AmountInput
import com.bioos.domain.kitchen.AmountResult
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Wejście ekranu „Dziennik: edycja wpisu” (2e1): pole ilości z jednostkami na każdy składnik ([AmountInput], ten sam mechanizm co czat). Tylko tłumaczenie tekstu na gramy —
 * sumy liczy wyłącznie silnik dań w [com.bioos.data.dishes.LogEditService].
 */
object LogEditInputs {
    /** Gramy jako tekst do pola (całe = bez przecinka, inaczej jedna cyfra po przecinku). */
    fun fmt(g: Double): String = com.bioos.domain.format.PolishNumbers.trimmed(g)

    /** Wynik parsowania każdego pola (null = pole puste → nieważne). Brak gęstości/wagi sztuki = [AmountResult.Bad] z prośbą o gramy. */
    fun results(refs: List<IngredientRef>, texts: List<String>): List<AmountResult?> =
        refs.mapIndexed { i, r -> texts.getOrNull(i)?.takeIf { it.isNotBlank() }?.let { AmountInput.parse(it, null, r.name) } }

    /** Składniki z gramaturą z pól; null, gdy którekolwiek pole jest puste albo niepoprawne (wtedy nic nie przeliczamy ani nie zapisujemy). */
    fun effective(refs: List<IngredientRef>, texts: List<String>): List<IngredientRef>? {
        val res = results(refs, texts)
        if (refs.isEmpty() || res.any { it !is AmountResult.Ok }) return null
        return refs.mapIndexed { i, r -> r.copy(grams = (res[i] as AmountResult.Ok).grams) }
    }

    /** Czy jakieś pole różni się od zapisanej gramatury (do wskazania „zmienione”). */
    fun changed(original: List<IngredientRef>, effective: List<IngredientRef>?): Boolean =
        effective == null || effective.size != original.size || effective.indices.any { effective[it].grams != original[it].grams || effective[it].productId != original[it].productId }
}

/** Podtytuł nagłówka edycji: „śniadanie · 11:28 · dziś” (tylko odczyt — typ posiłku i godzina nie są tu edytowane). */
object LogEditHeader {
    fun subtitle(mealTypeId: String?, timestampMs: Long, dayKey: String, todayKey: String, zone: TimeZone = TimeZone.getDefault()): String {
        val fmt = SimpleDateFormat("HH:mm", Locale.US).apply { timeZone = zone }
        val meal = MealType.fromId(mealTypeId)?.label ?: "bez typu posiłku"
        return "$meal · ${fmt.format(Date(timestampMs))} · " + if (dayKey == todayKey) "dziś" else com.bioos.domain.format.PolishDates.formatDayKey(dayKey)
    }
}
