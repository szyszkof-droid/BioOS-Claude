package com.bioos.domain.kitchen

import com.bioos.domain.products.PolishText

/**
 * Narzędzie `ustaw_szkic` wolno wywołać z NAZWĄ tylko przy jawnym poleceniu nazwania („nazwij szkic”, „nazwa dania”, „szkic: …”).
 * Inaczej nazwa jest odrzucana w kodzie, a fraza traktowana jak składnik bez ilości („Pieczone jajko” → pozycja „BEZ ILOŚCI”, nie nazwa szkicu).
 * Liczba porcji i waga gotowego dania z tego samego wywołania zostają.
 */
object DraftNameGate {
    private val NAME_COMMAND = Regex("(nazwij|nazwa\\s+(dania|szkicu|przepisu)|nazwe\\s+(dania|szkicu|przepisu)|ustaw\\s+nazwe|zmien\\s+nazwe|nazwij|szkic\\s*:|danie\\s*:|przepis\\s*:|call\\s+(it|the)|name\\s+(it|the))")

    fun hasNameCommand(userText: String): Boolean = NAME_COMMAND.containsMatchIn(PolishText.fold(userText))

    fun filter(calls: List<ParsedCall>, userText: String): List<ParsedCall> {
        if (hasNameCommand(userText)) return calls
        return calls.flatMap { pc ->
            val c = (pc as? ParsedCall.Ok)?.call as? ToolCall.SetDraft
            val name = c?.name?.trim().orEmpty()
            if (c == null || name.isEmpty()) listOf(pc)
            else {
                val rest = c.copy(name = null)
                val keep = if (rest.cookedWeightG != null || rest.portions != null) listOf<ParsedCall>(ParsedCall.Ok(rest)) else emptyList()
                keep + ParsedCall.Ok(ToolCall.AddIngredient(name, Quantity()))
            }
        }
    }
}
