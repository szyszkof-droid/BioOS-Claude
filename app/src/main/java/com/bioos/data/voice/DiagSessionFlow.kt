package com.bioos.data.voice

import com.bioos.domain.voice.DiagItem
import com.bioos.domain.voice.DiagPlan
import com.bioos.domain.voice.DiagSession
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class SessionUi(
    /** Indeks bieżącej pozycji w [DiagPlan.items]; == liczba pozycji = koniec sesji. */
    val index: Int,
    val skipped: Set<String>,
    /** Indeks pozycji nagranej jako ostatnia (do „Powtórz poprzednie”) albo -1. */
    val previousIndex: Int = -1,
    /** Ostatni komunikat po zapisie (np. „nie wykryto mowy — powtórz”). */
    val notice: String? = null
)

/**
 * Przebieg sesji nagrań (logika bez UI, testowana): bieżąca pozycja, automatyczne przejście do następnej po zapisie, „Pomiń”, „Powtórz poprzednie”, wznowienie po przerwie
 * (pierwsza pozycja bez nagrania i bez „Pomiń”; nagrane pozycje wynikają z plików, pominięte z magazynu postępu) i podsumowanie „Gotowe: N z 29”.
 */
class DiagSessionFlow(private val saved: () -> Set<String>, private val progress: DiagProgressStore, private val items: List<DiagItem> = DiagPlan.items) {
    private val _ui = MutableStateFlow(initial())
    val ui: StateFlow<SessionUi> = _ui.asStateFlow()

    private fun initial(): SessionUi { val sk = progress.skipped(); return SessionUi(DiagSession.firstPending(saved(), sk, items), sk) }

    val total: Int get() = items.size
    fun current(): DiagItem? = items.getOrNull(_ui.value.index)
    fun summary(): String = DiagSession.summary(saved(), _ui.value.skipped, items)
    fun finished(): Boolean = _ui.value.index >= items.size

    /** Po powrocie na ekran (np. po przerwie) ustawia pierwszą niezałatwioną pozycję. */
    fun resume() { val sk = progress.skipped(); _ui.value = SessionUi(DiagSession.firstPending(saved(), sk, items), sk) }

    /**
     * Po zapisie: gdy pozycja miała tekst do powiedzenia, a mowy nie wykryto — zostajemy na niej z komunikatem; inaczej przechodzimy do następnej niezałatwionej.
     */
    fun onSaved(item: DiagItem, speechDetected: Boolean) {
        val i = items.indexOfFirst { it.name == item.name }; if (i < 0) return
        if (item.say != null && !speechDetected) { _ui.update { it.copy(index = i, notice = "Nie wykryto mowy w ${item.name} — dotknij „Nagraj ponownie”.") }; return }
        val sk = _ui.value.skipped - item.name; progress.setSkipped(sk)
        _ui.value = SessionUi(nextFrom(i + 1, sk), sk, previousIndex = i, notice = null)
    }

    private fun nextFrom(start: Int, skipped: Set<String>): Int {
        val done = saved()
        for (k in start until items.size) if (items[k].name !in done && items[k].name !in skipped) return k
        return items.size
    }

    fun skip() {
        val cur = current() ?: return; val i = _ui.value.index
        val sk = _ui.value.skipped + cur.name; progress.setSkipped(sk)
        _ui.value = SessionUi(nextFrom(i + 1, sk), sk, previousIndex = _ui.value.previousIndex, notice = null)
    }

    /** „Powtórz poprzednie”: wraca do ostatnio nagranej pozycji. */
    fun repeatPrevious(): Boolean {
        val p = _ui.value.previousIndex; if (p !in items.indices) return false
        _ui.update { it.copy(index = p, notice = null) }; return true
    }

    /** Wraca do pierwszej pominiętej pozycji (z ekranu końcowego). */
    fun revisitSkipped(): Boolean {
        val sk = _ui.value.skipped; val done = saved()
        val k = items.indexOfFirst { it.name in sk && it.name !in done }; if (k < 0) return false
        _ui.update { it.copy(index = k, notice = null) }; return true
    }

    fun skippedPending(): List<String> = items.map { it.name }.filter { it in _ui.value.skipped && it !in saved() }
}
