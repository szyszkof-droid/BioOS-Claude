package com.bioos.domain.kitchen

/** Korekta z mowy przechodzi przez tego samego wykonawcę narzędzi co czat. */
object SpeechEditRunner {
    sealed interface Outcome {
        data class Done(val result: ToolResult) : Outcome
        data class Empty(val message: String) : Outcome
    }

    private fun splitReplacement(phrase: String, hasQuantity: Boolean): Pair<String, Quantity> {
        if (!hasQuantity) return IngredientDictation.lookupName(phrase) to Quantity()
        IngredientDictation.parse(phrase, allowBareNames = false).ingredients.singleOrNull()?.let {
            return IngredientDictation.lookupName(it.product) to it.quantity
        }
        val q = com.bioos.domain.dishes.QuantityParser.parse(phrase)
        val qty = when {
            q.grams != null -> Quantity(grams = q.grams)
            q.ml != null -> Quantity(measure = "${if (q.ml == q.ml.toLong().toDouble()) q.ml.toLong() else q.ml} ml")
            q.house != null -> Quantity(measure = phrase)
            q.pieces != null -> Quantity(pieces = q.pieces)
            else -> Quantity()
        }
        val name = if (qty.isGiven) com.bioos.domain.dishes.IngredientLine.nameOf(phrase).ifBlank { phrase } else phrase
        return IngredientDictation.lookupName(name) to qty
    }

    internal const val COOKING_PARAMETER_HINT =
        "Czas ani temperatura nie mogą zastąpić składnika. Podaj produkt i ilość. Szkic pozostał bez zmian."

    internal fun replacesWithCookingParameter(edit: SpeechEdit): Boolean = when (edit) {
        is SpeechEdit.Replace -> IngredientDictation.containsCookingParameter(edit.replacement)
        is SpeechEdit.ReplaceLast -> IngredientDictation.containsCookingParameter(edit.phrase)
        else -> false
    }

    private fun separateTargets(edit: SpeechEdit.Replace, lines: List<DraftLine>): Boolean {
        fun find(query: String) = lines.singleOrNull { line ->
            line.product?.let { com.bioos.domain.products.ProductSearch.identifies(query, it) } == true
        }
        val keep = edit.preserve ?: return true
        val protected = find(keep) ?: return false
        val target = find(edit.target) ?: return false
        return protected.index != target.index
    }

    /** [portions] = liczba porcji szkicu (do „zwiększ porcje ×2”); null = szkic jej nie ma. */
    suspend fun run(edit: SpeechEdit, executor: KitchenToolExecutor, lines: List<DraftLine>, portions: Int? = null): Outcome = when (edit) {
        is SpeechEdit.Remove -> Outcome.Done(executor.execute(ToolCall.RemoveIngredient(edit.target), localOnly = true))
        is SpeechEdit.Replace -> {
            if (lines.isEmpty()) Outcome.Empty("Szkic jest pusty — nie ma czego zamienić.")
            else if (replacesWithCookingParameter(edit)) Outcome.Empty(COOKING_PARAMETER_HINT)
            else if (!separateTargets(edit, lines)) Outcome.Empty("Nie wiem, który składnik zachować. Szkic pozostał bez zmian.")
            else {
                val (newProduct, qty) = splitReplacement(edit.replacement, edit.hasQuantity)
                Outcome.Done(executor.execute(ToolCall.ReplaceIngredient(edit.target, newProduct, qty, apply = true), localOnly = true))
            }
        }
        is SpeechEdit.ReplaceLast -> {
            val last = lines.lastOrNull()
            val parsed = IngredientDictation.parse(edit.phrase)
            val specified = parsed.ingredients.singleOrNull()
            val name = if (edit.hasQuantity) specified?.product else edit.phrase
            val quantity = if (edit.hasQuantity) specified?.quantity else last?.let { Quantity(grams = it.grams) }
            when {
                last == null -> Outcome.Empty("Szkic jest pusty — nie ma czego poprawiać.")
                replacesWithCookingParameter(edit) -> Outcome.Empty(COOKING_PARAMETER_HINT)
                name.isNullOrBlank() || quantity == null || !quantity.isGiven ||
                    (edit.hasQuantity && (parsed.unrecognized.isNotEmpty() || parsed.leadingFix != null)) ||
                    (!edit.hasQuantity && last.needsAmount) ->
                    Outcome.Empty("Nie rozumiem poprawki. Podaj składnik i ilość. Szkic pozostał bez zmian.")
                else -> Outcome.Done(executor.execute(ToolCall.ReplaceIngredient(
                    last.index.toString(), IngredientDictation.lookupName(name), quantity,
                    apply = true, requireResolved = true
                ), localOnly = true))
            }
        }
        is SpeechEdit.ScalePortions -> {
            val target = edit.portions ?: portions?.let { p -> Math.round(p * (edit.factor ?: 1.0)).toInt() }
            when {
                lines.isEmpty() -> Outcome.Empty("Szkic jest pusty — nie ma czego przeliczyć.")
                target == null -> Outcome.Empty("Szkic nie ma liczby porcji — ustaw ją (np. w szkicu albo „przelicz na 4 porcje” po jej ustawieniu), wtedy przeliczę gramatury.")
                else -> Outcome.Done(executor.execute(ToolCall.ScalePortions(target.coerceAtLeast(1)), localOnly = true))
            }
        }
    }
}
