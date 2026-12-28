package com.bioos.domain.kitchen

import com.bioos.domain.dishes.MealType
import com.bioos.domain.products.PolishText

/** Najpierw wydziel intencję. Dopiero pozostały tekst wolno traktować jako nazwy bez ilości. */
internal data class LocalKitchenRequest(
    val ingredients: String = "",
    val command: ToolCall? = null,
    val hint: String? = null
) {
    companion object {
        private val rename = Regex("""(?i)^nazwij\s+(?:szkic|danie|przepis)\s+(.+)$""")
        private val search = Regex("""(?i)^(?:poka[żz]|znajd[źz]|wyszukaj)\s+(?:produkty?\s+)?(?:marki\s+)?(.+)$""")
        private val save = Regex("""(?i)(?:^|[,;]\s*|\s+(?:(?:i|oraz)\s+)?)zapisz(?:\s+(?:jako\s+)?(.+))?$""")
        private val meal = Regex("""(?i)\s+na\s+((?:drugie\s+)?[śs]niadanie|obiad|kolacj[ęea]|przek[ąa]sk[ęea])$""")
        private val nonIngredient = Regex(
            """(?:^|[,;\n]\s*|\s+(?:i|oraz)\s+)(?:prosze\s+)?(?:zapisz|nazwij|pokaz|znajdz|wyszukaj|""" +
                """zwieksz|zmniejsz|skaluj|przelicz|podwoj|zamien|podmien|usun|wyczysc|cofnij|ustaw|zmien|""" +
                """daj|podaj|zaproponuj|wymysl|chce|mam ochote|ile|jak|czy|co|ktory|dlaczego|kiedy|gdzie)\b"""
        )
        // Jednoznaczne polecenia obsługuje wcześniej SpeechEdits. Pytanie o zmianę
        // może przyjść z rozpoznawania mowy bez znaku zapytania.
        private val unclearEdit = Regex(
            """(?:^|[,;\n]\s*|\s+(?:i|oraz)\s+)(?:prosze\s+)?(?:czy\s+)?""" +
                """(?:(?:mozesz|moglbys|moglabys)\s+)?""" +
                """(?:(?:za|pod|z)mien(?:isz|ic)?|zastap(?:isz|ic)?|usun(?:iesz|ac)?|""" +
                """(?:zwiek|zmniej)sz(?:ysz|yc)?|przelicz(?:ysz|yc)?|podwo(?:j|isz|ic)|""" +
                """(?:skas|skal)uj(?:esz)?|(?:skas|skal)owac)\b"""
        )
        private const val EDIT_HINT = "Nie zmieniono szkicu. Powtórz polecenie, wskazując składnik lub liczbę porcji."

        private const val AI_HINT = "Aby poprosić o przepis lub zadać pytanie, włącz „Zapytaj AI” i wyślij prośbę ponownie."
        private const val SAVE_HINT = "Podaj rodzaj posiłku, np. „zapisz obiad”. Zapis wymaga potwierdzenia na ekranie."

        private fun mealType(label: String) = when (PolishText.fold(label)) {
            "sniadanie" -> MealType.BREAKFAST
            "drugie sniadanie" -> MealType.SECOND_BREAKFAST
            "obiad" -> MealType.LUNCH
            "kolacja", "kolacje" -> MealType.DINNER
            "przekaska", "przekaske" -> MealType.SNACK
            else -> null
        }

        fun parse(text: String): LocalKitchenRequest {
            val t = SpokenAmounts.meal(text.trim().trimEnd('.', '!').trim())
            if (unclearEdit.containsMatchIn(PolishText.fold(t))) return LocalKitchenRequest(hint = EDIT_HINT)
            // Pytanie po kropce może być komentarzem do poprawnej listy. Parser zachowa
            // składniki z poprzedniego zdania i zaraportuje pominięty fragment.
            if (t.endsWith('?')) {
                return if (nonIngredient.containsMatchIn(PolishText.fold(t))) LocalKitchenRequest(hint = AI_HINT)
                else LocalKitchenRequest(t)
            }
            rename.matchEntire(t)?.let { return LocalKitchenRequest(command = ToolCall.SetDraft(it.groupValues[1], null, null)) }
            search.matchEntire(t)?.let { return LocalKitchenRequest(command = ToolCall.SearchProduct(it.groupValues[1])) }
            val (items, wantsRecipe) = IngredientDictation.withoutRecipeRequest(t)
            if (RecipeIntent.detect(items)) return LocalKitchenRequest(hint = AI_HINT)
            val requested = save.find(items)
            val prefix = items.take(requested?.range?.first ?: items.length).trimEnd()
            val context = meal.find(prefix)
            val ingredients = prefix.take(context?.range?.first ?: prefix.length).trimEnd()
            if (nonIngredient.containsMatchIn(PolishText.fold(ingredients))) return LocalKitchenRequest(hint = AI_HINT)
            if (requested == null) return LocalKitchenRequest(ingredients, hint = if (wantsRecipe) AI_HINT else null)
            val label = requested.groupValues[1]
            val explicit = mealType(label)
            val implied = context?.let { mealType(it.groupValues[1]) }
            val target = explicit ?: implied
            if (target == null || (label.isNotBlank() && explicit == null) || (implied != null && target != implied)) {
                return LocalKitchenRequest(ingredients, hint = SAVE_HINT)
            }
            return LocalKitchenRequest(ingredients, ToolCall.SaveMeal(target, null, null))
        }
    }
}
