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

    suspend fun run(edit: SpeechEdit, executor: KitchenToolExecutor, lines: List<DraftLine>): Outcome = when (edit) {
        is SpeechEdit.Remove -> Outcome.Done(executor.execute(ToolCall.RemoveIngredient(edit.target)))
        is SpeechEdit.ReplaceLast -> {
            val last = lines.lastOrNull()
            when {
                last == null -> Outcome.Empty("Szkic jest pusty — nie ma czego poprawiać.")
                !edit.hasQuantity && !last.needsAmount -> Outcome.Done(executor.execute(ToolCall.ReplaceIngredient(last.index.toString(), edit.phrase, Quantity(grams = last.grams), apply = true)))
                else -> { executor.execute(ToolCall.RemoveIngredient(last.index.toString())); Outcome.Forward(edit.phrase) }
            }
        }
    }
}
