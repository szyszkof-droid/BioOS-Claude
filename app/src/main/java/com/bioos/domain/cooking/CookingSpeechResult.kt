package com.bioos.domain.cooking

/** Only a recognizer that actually returns alternatives needs this decision. */
internal sealed interface CookingSpeechResult {
    data object NoAction : CookingSpeechResult
    data object AskPrevious : CookingSpeechResult
    data class Command(val action: CookingVoiceAction) : CookingSpeechResult

    companion object {
        private val negativeOrClock = Regex("""(?i)\b(?:nie|bez|nigdy|zamiast)\b|\d\s*:\s*\d""")

        fun from(hypotheses: List<String>): CookingSpeechResult {
            if (hypotheses.firstOrNull().isNullOrBlank()) return NoAction
            val texts = hypotheses.map(String::trim).filter(String::isNotEmpty).distinct()
            if (texts.size > 1 && texts.any(negativeOrClock::containsMatchIn)) return NoAction
            val commands = texts.map(CookingVoiceCommands::parse)
            val only = commands.filterNotNull().distinct().singleOrNull() ?: return NoAction
            if (commands.first() == null) {
                return if (only == CookingVoiceAction.Previous) AskPrevious else NoAction
            }
            // Never silently pick a destructive or numeric command from conflicting readings.
            if (null in commands && only !in setOf(CookingVoiceAction.Previous, CookingVoiceAction.Next)) {
                return NoAction
            }
            return Command(only)
        }
    }
}
