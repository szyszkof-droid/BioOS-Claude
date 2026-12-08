package com.bioos.ui.newui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Wspólny SZKIC poranka (waga, sen, gotowość, wynik ostatniego zapisu) dla karty „Poranek” na Dziś i pełnego ekranu „Dziś: check-in poranny” (2g1): oba widoki czytają i piszą te same pola,
 * więc wpisane wartości nie giną przy przejściu między nimi. Nie jest źródłem danych — zapisy idą wyłącznie istniejącymi mechanizmami (`MorningSaver`).
 */
class MorningDraft {
    var weight by mutableStateOf("")
    var sleep by mutableStateOf("")
    var readiness by mutableStateOf<Int?>(null)
    var message by mutableStateOf<String?>(null)
    var messageIsError by mutableStateOf(false)
    var saving by mutableStateOf(false)
    /** Dzień, dla którego pola zostały wypełnione z zapisu (po północy pola są wypełniane od nowa). */
    var seededDay by mutableStateOf<String?>(null)

    fun show(text: String, error: Boolean) { message = text; messageIsError = error }

    fun clear() {
        weight = ""
        sleep = ""
        readiness = null
        message = null
        messageIsError = false
        saving = false
        seededDay = null
    }
}
