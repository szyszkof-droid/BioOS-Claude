package com.bioos.domain.kitchen

/** Brak klucza albo modelu w Ustawieniach — UI pokazuje komunikat z przejściem do Ustawień (nie „błąd sieci”). */
class AiConfigException(message: String) : Exception(message)

object AiConfigCheck {
    /**
     * Sprawdza ustawienia AI przed wywołaniem. Zwraca komunikat po polsku albo null, gdy można wołać.
     * Model jest wymagany, gdy używamy głównego klucza; sama nazwa modelu zapasowego Groq jest sprawdzana przez dostawcę.
     */
    fun problem(hasPrimaryKey: Boolean, hasBackupKey: Boolean, modelName: String, providerName: String = "AI"): String? = when {
        !hasPrimaryKey && !hasBackupKey -> "Brak klucza do rozmowy z $providerName. Wybierz dostawcę z zapisanym kluczem w ustawieniach AI."
        hasPrimaryKey && modelName.isBlank() && !hasBackupKey -> "Klucz $providerName jest zapisany. Brakuje modelu tekstowego. Wybierz go w ustawieniach AI."
        hasPrimaryKey && com.bioos.core.ai.VoiceModels.looksVoice(modelName) && !hasBackupKey ->
            "Wybrany model „$modelName” działa tylko w trybie głosowym (live/realtime/audio). Czat Kuchni potrzebuje modelu tekstowego — wybierz go w Ustawieniach."
        else -> null
    }
}
