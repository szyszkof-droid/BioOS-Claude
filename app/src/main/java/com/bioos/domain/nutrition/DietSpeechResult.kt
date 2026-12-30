package com.bioos.domain.nutrition

/** The recognizer orders the hypotheses. A missing first result never promotes a later one. */
internal sealed interface DietSpeechResult {
    data object Empty : DietSpeechResult
    data class Single(val text: String) : DietSpeechResult
    data class Review(val alternatives: List<String>) : DietSpeechResult

    companion object {
        private val exclusions = Regex("""(?iu)(?<!\p{L})(?:bez|nie|zamiast|minus|oprócz|poza)(?!\p{L})|[-−](?=\s*\d)""")

        private fun signature(text: String): Pair<List<String>, List<EditableMenuIngredient>> {
            val lower = text.lowercase().trimEnd('.', '!', '?')
            val qualifiers = exclusions.findAll(lower).map { it.value }.toList()
            return qualifiers to DietaVoiceMatcher.parseSpeechResult(lower)
        }

        fun from(results: List<String>): DietSpeechResult {
            val first = results.firstOrNull()?.trim().orEmpty()
            val choices = results.map(String::trim).filter(String::isNotEmpty).distinct()
            if (choices.isEmpty()) return Empty
            if (first.isEmpty()) return Review(choices)
            if (choices.size == 1) return Single(first)
            // Collapse only equivalent parses. No product search or quantity estimation here.
            val same = runCatching {
                val reference = signature(first)
                reference.second.isNotEmpty() && choices.drop(1).all { signature(it) == reference }
            }.getOrDefault(false)
            return if (same) Single(first) else Review(choices)
        }
    }
}
