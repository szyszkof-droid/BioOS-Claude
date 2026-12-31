package com.bioos.core.ai

import com.bioos.domain.kitchen.ExclusionFilter
import com.bioos.domain.kitchen.FoodExclusion
import com.bioos.domain.kitchen.ProfileExclusions
import com.bioos.domain.nutrition.AiMenuIngredients
import com.bioos.domain.profile.UserProfile

/** Odrzucona treść nie trafia do interfejsu ani do pamięci propozycji. */
sealed interface MealProposal<out T> {
    val accepted: T? get() = null
    data class Accepted<T>(override val accepted: T) : MealProposal<T>
    data object Filtered : MealProposal<Nothing>
    data object Unavailable : MealProposal<Nothing>
}

/** Lista ograniczeń zostaje lokalnie. Sam limit czasu wolno wysłać tylko po wyborze w UI. */
class MealPolicy private constructor(
    val restrictions: List<FoodExclusion>,
    val minutes: Int?,
    private val shareTime: Boolean
) {
    companion object {
        fun from(profile: UserProfile?, shareTime: Boolean = false) =
            MealPolicy(ProfileExclusions.forSuggestions(profile), profile?.maxCookMinutes, shareTime)
        private val duration = Regex("""(?i)\b(\d{1,4})\s*(min(?:ut\w*)?|godz\w*|h)\b""")
    }

    val sharedMinutes: Int? get() = minutes?.takeIf { shareTime && it > 0 }

    fun accepts(title: String, ingredients: String): Boolean {
        if (!ExclusionFilter.canSuggest(title, ingredients, restrictions)) return false
        val limit = minutes ?: return true
        return duration.findAll("$title $ingredients").none {
            val value = it.groupValues[1].toInt()
            (if (it.groupValues[2].startsWith("m", true)) value else value * 60) > limit
        }
    }

    fun reviewMenu(menu: GeneratedFullDayMenu?): MealProposal<GeneratedFullDayMenu> = when {
        menu == null || menu.meals.isEmpty() -> MealProposal.Unavailable
        accepts(menu) -> MealProposal.Accepted(menu)
        else -> MealProposal.Filtered
    }

    fun reviewSuggestion(text: String?): MealProposal<String> = when {
        text.isNullOrBlank() -> MealProposal.Unavailable
        accepts(text) -> MealProposal.Accepted(text)
        else -> MealProposal.Filtered
    }

    fun accepts(menu: GeneratedFullDayMenu): Boolean =
        menu.meals.isNotEmpty() && menu.meals.all { accepts(it.title, it.ingredients) } &&
            ExclusionFilter.matchName(menu.shoppingList, restrictions) == null

    fun accepts(raw: String): Boolean {
        if (raw.isBlank() || ExclusionFilter.matchName(raw, restrictions) != null) return false
        val options = AiMenuIngredients.parseSuggestedMeals(raw)
        if (options.isEmpty()) return restrictions.isEmpty() && accepts("", raw)
        return options.all { accepts(it.title, it.ingredientsText) && accepts(it.title, it.details) }
    }
}
