package com.bioos.domain.kitchen

import com.bioos.domain.dishes.IngredientRef

enum class ChatRole { USER, ASSISTANT }

enum class ConversationStatus { ACTIVE, ARCHIVED }

/** [recipeId] != null = rozmowa powiązana z przepisem (zapisanym daniem z krokami) — „Otwórz w Kuchni”. */
data class Conversation(val id: Long, val title: String, val createdAtMs: Long, val updatedAtMs: Long, val status: ConversationStatus, val recipeId: Long? = null)

/** Wiadomość rozmowy — tylko tekst (transkrypt). [detailsJson]: wynik akcji (co dodano do szkicu, co zignorowano), pokazywany po wznowieniu. */
data class ChatMessage(val id: Long, val conversationId: Long, val role: ChatRole, val text: String, val timestampMs: Long, val detailsJson: String? = null)

/** Streszczenie kroczące starszych wiadomości; obejmuje wiadomości do [coversUpToMessageId] włącznie. */
data class KitchenSummary(val text: String, val coversUpToMessageId: Long)

/** Szkic dania rozmowy: składniki jako odwołania do produktów (wartości odżywcze liczy kod z bazy produktów). */
data class KitchenDraft(
    val name: String = "",
    val ingredients: List<IngredientRef> = emptyList(),
    val cookedWeightG: Double? = null,
    val portions: Int? = null,
    /** Kroki przepisu (rozmowa o przepisie); puste dla zwykłego szkicu dania. */
    val steps: List<String> = emptyList()
)

/** Tytuł rozmowy tworzony automatycznie z pierwszej wiadomości użytkownika. */
object ConversationTitle {
    const val DEFAULT = "Nowa rozmowa"
    private const val MAX = 40

    fun from(firstUserText: String): String {
        val clean = firstUserText.trim().replace(Regex("\\s+"), " ")
        if (clean.isEmpty()) return DEFAULT
        val sentence = clean.split(Regex("(?<=[.!?])\\s")).first().trimEnd('.', '!', '?', ',', ';', ':')
        val base = sentence.ifEmpty { clean }
        if (base.length <= MAX) return base.replaceFirstChar { it.uppercase() }
        val cut = base.take(MAX).substringBeforeLast(' ', base.take(MAX))
        return cut.trimEnd(',', ';', ':', '-').replaceFirstChar { it.uppercase() } + "…"
    }
}
