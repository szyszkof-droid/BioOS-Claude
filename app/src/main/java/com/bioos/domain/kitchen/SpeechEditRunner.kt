package com.bioos.domain.kitchen

/**
 * Wykonanie poprawki/usunięcia z mowy ([SpeechEdit]) na szkicu przez ten sam wykonawca narzędzi co czat (jedno miejsce dla aplikacji i pomiaru).
 * [Done] = wynik gotowy (komunikat z wykonawcy, także odmowa); [Forward] = stara pozycja usunięta, a [Forward.text] idzie do zwykłego dodawania (poprawka z nową ilością); [Empty] = pusty szkic.
 */
object SpeechEditRunner {
    sealed interface Outcome {
        data class Done(val result: ToolResult) : Outcome
        data class Forward(val text: String) : Outcome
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

    /** [portions] = liczba porcji szkicu (do „zwiększ porcje ×2”); null = szkic jej nie ma. */
    suspend fun run(edit: SpeechEdit, executor: KitchenToolExecutor, lines: List<DraftLine>, portions: Int? = null): Outcome = when (edit) {
        is SpeechEdit.Remove -> Outcome.Done(executor.execute(ToolCall.RemoveIngredient(edit.target), localOnly = true))
        is SpeechEdit.Replace -> {
            if (lines.isEmpty()) Outcome.Empty("Szkic jest pusty — nie ma czego zamienić.")
            else {
                val (newProduct, qty) = splitReplacement(edit.replacement, edit.hasQuantity)
                Outcome.Done(executor.execute(ToolCall.ReplaceIngredient(edit.target, newProduct, qty, apply = true), localOnly = true))
            }
        }
        is SpeechEdit.ReplaceLast -> {
            val last = lines.lastOrNull()
            when {
                last == null -> Outcome.Empty("Szkic jest pusty — nie ma czego poprawiać.")
                !edit.hasQuantity && !last.needsAmount -> Outcome.Done(executor.execute(ToolCall.ReplaceIngredient(last.index.toString(), edit.phrase, Quantity(grams = last.grams), apply = true), localOnly = true))
                else -> { executor.execute(ToolCall.RemoveIngredient(last.index.toString())); Outcome.Forward(edit.phrase) }
            }
        }
        // skalowanie porcji lokalnie (istniejące narzędzie skaluj_porcje); bez liczby porcji w szkicu — czytelny komunikat, nigdy składnik „zwiększ porcje”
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
