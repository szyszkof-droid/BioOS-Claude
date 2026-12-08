package com.bioos.core.config

/**
 * Lista nazw modeli AI wpisywana przez użytkownika (osobna dla każdego dostawcy). Aplikacja NICZEGO nie zakłada o nazwach modeli —
 * nie ma wbudowanych podpowiedzi; sprawdzenie, czy nazwa działa, to „Testuj połączenie”.
 */
object AiModelList {
    const val MAX_LENGTH = 120
    private const val SEPARATOR = "||"

    sealed interface AddResult {
        data class Added(val list: List<String>, val name: String) : AddResult
        /** Nazwa już jest na liście — [name] to istniejący wpis (do zaznaczenia). */
        data class Duplicate(val list: List<String>, val name: String) : AddResult
        data class Invalid(val message: String) : AddResult
    }

    /** Dodaje nazwę (przycięta). Spacje w środku, pusty tekst i nazwy dłuższe niż [MAX_LENGTH] to błąd z komunikatem. */
    fun add(list: List<String>, raw: String): AddResult {
        val name = raw.trim()
        if (name.isEmpty()) return AddResult.Invalid("Wpisz nazwę modelu dokładnie tak, jak podaje ją dostawca.")
        if (name.any { it.isWhitespace() }) return AddResult.Invalid("Nazwa modelu nie może zawierać spacji — sprawdź, czy nie wklejono czegoś więcej.")
        if (name.length > MAX_LENGTH) return AddResult.Invalid("Nazwa modelu jest za długa (maks. $MAX_LENGTH znaków).")
        val existing = list.firstOrNull { it.equals(name, ignoreCase = true) }
        if (existing != null) return AddResult.Duplicate(list, existing)
        return AddResult.Added(list + name, name)
    }

    fun remove(list: List<String>, name: String): List<String> = list.filterNot { it == name }

    /** Wybrany model musi być na liście; w przeciwnym razie wybór jest pusty (zamiast „zgadywania” innego modelu). */
    fun normalizeSelection(selected: String, list: List<String>): String = if (selected in list) selected else ""

    /**
     * Rozdziela zapisane wcześniej nazwy na tekstowe i głosowe (live/realtime/audio). [storedVoice] == null = listy głosowej jeszcze nie ma
     * (pierwsze uruchomienie po zmianie): modele głosowe z listy tekstowej przechodzą na głosową, nic nie ginie.
     * Wybrany model tekstowy, który okazał się głosowy, jest czyszczony (zamiast zgadywania innego).
     */
    data class Split(val text: List<String>, val voice: List<String>, val selectedText: String)

    fun split(text: List<String>, selectedText: String, storedVoice: List<String>?): Split {
        val (chat, voiceFromText) = com.bioos.core.ai.VoiceModels.split(text)
        val voice = ((storedVoice ?: emptyList()) + voiceFromText).distinct()
        val sel = if (selectedText in chat) selectedText else ""
        return Split(chat, voice, sel)
    }

    fun encode(list: List<String>): String = list.joinToString(SEPARATOR)

    fun decode(raw: String?): List<String> =
        raw.orEmpty().split(SEPARATOR).map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    /**
     * Migracja z poprzedniej wersji (jeden zapisany model na dostawcę): jeśli listy jeszcze nie ma, a model był zapisany,
     * trafia on na listę — użytkownik niczego nie traci i może go usunąć. Bez zapisanego modelu lista jest pusta.
     */
    fun migrate(storedList: String?, legacySelected: String?): List<String> =
        if (storedList != null) decode(storedList) else decode(legacySelected?.trim())
}
