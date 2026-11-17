package com.bioos.domain.kitchen

/** Plan okna kontekstu: do modelu idzie streszczenie starszych wiadomości + ostatnie [WINDOW] wiadomości. */
data class ContextPlan(
    val summaryText: String?,
    val recent: List<ChatMessage>,
    /** Starsze wiadomości, których nie obejmuje jeszcze streszczenie — do zrolowania w nowe streszczenie. */
    val toSummarize: List<ChatMessage>
) {
    val needsSummary: Boolean get() = toSummarize.isNotEmpty()
}

object ContextWindow {
    const val WINDOW = 12

    fun plan(messages: List<ChatMessage>, summary: KitchenSummary?, window: Int = WINDOW): ContextPlan {
        val sorted = messages.sortedBy { it.id }
        val recent = sorted.takeLast(window)
        val older = sorted.dropLast(recent.size)
        val covered = summary?.coversUpToMessageId ?: 0L
        return ContextPlan(summary?.text?.takeIf { it.isNotBlank() }, recent, older.filter { it.id > covered })
    }
}
