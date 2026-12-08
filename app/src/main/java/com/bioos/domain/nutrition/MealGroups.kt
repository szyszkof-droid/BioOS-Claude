package com.bioos.domain.nutrition

import com.bioos.domain.dishes.MealType

/** Grupa wpisów dziennika jednego posiłku (Dieta, nowy interfejs): [type] = null → wpisy bez typu posiłku. */
data class MealGroup<T>(val type: MealType?, val label: String, val kcal: Int, val items: List<T>) { val isEmpty: Boolean get() = items.isEmpty() }

/**
 * Śniadanie, drugie śniadanie, obiad i kolacja są zawsze widoczne. Pusta przekąska może przyjąć wczorajszy zestaw.
 * Tylko prezentacja — sumy to zwykłe sumy kcal wpisów (żadnych nowych obliczeń).
 */
object MealGroups {
    const val UNTYPED_LABEL = "Bez typu posiłku"

    fun <T> group(items: List<T>, typeId: (T) -> String?, kcal: (T) -> Int, timestamp: (T) -> Long, includeEmptySnack: Boolean = false): List<MealGroup<T>> {
        val byType = items.groupBy { MealType.fromId(typeId(it)) }
        fun g(t: MealType?, label: String) = byType[t].orEmpty().sortedBy(timestamp).let { MealGroup(t, label, it.sumOf(kcal), it) }
        val out = ArrayList<MealGroup<T>>()
        for (t in listOf(MealType.BREAKFAST, MealType.SECOND_BREAKFAST, MealType.LUNCH, MealType.DINNER)) out += g(t, t.label.replaceFirstChar { it.uppercase() })
        g(MealType.SNACK, MealType.SNACK.label.replaceFirstChar { it.uppercase() }).takeIf { includeEmptySnack || !it.isEmpty }?.let { out += it }
        g(null, UNTYPED_LABEL).takeIf { !it.isEmpty }?.let { out += it }
        return out
    }
}
