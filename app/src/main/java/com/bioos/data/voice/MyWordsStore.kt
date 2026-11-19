package com.bioos.data.voice

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** „Moje słowa” (marki, dania): lista edytowalna w Ustawieniach → Głos, trzymana lokalnie; dodatkowa podpowiedź dla rozpoznawania mowy i cele dopasowania fonetycznego. */
class MyWordsStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("voice_my_words", Context.MODE_PRIVATE)
    private val _words = MutableStateFlow(decode(prefs.getString("words", "")))
    val words: StateFlow<List<String>> = _words.asStateFlow()

    /** @return komunikat błędu albo null po dodaniu. */
    fun add(raw: String): String? {
        val w = clean(raw)
        if (w.length < 2) return "Wpisz markę albo nazwę (min. 2 znaki)."
        if (w.length > MAX_LENGTH) return "Za długie (maks. $MAX_LENGTH znaków)."
        if (_words.value.any { it.equals(w, ignoreCase = true) }) return "To słowo już jest na liście."
        if (_words.value.size >= MAX_WORDS) return "Lista jest pełna (maks. $MAX_WORDS słów)."
        save(_words.value + w); return null
    }

    fun remove(word: String) = save(_words.value.filterNot { it == word })

    private fun save(list: List<String>) { _words.value = list; prefs.edit().putString("words", list.joinToString(SEP)).apply() }

    companion object {
        const val MAX_WORDS = 200
        const val MAX_LENGTH = 40
        private const val SEP = "\n"
        fun clean(raw: String) = raw.trim().replace(Regex("\\s+"), " ")
        fun decode(raw: String?): List<String> = raw.orEmpty().split(SEP).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    }
}
