package com.bioos.domain.ingredients

/** Zapamiętany wybór: fraza (znormalizowana) → odwołanie do produktu (`U<fdcId>` = USDA, `P<kod>` = baza PL) + nazwa do pokazania w Ustawieniach. */
data class RememberedChoice(val phraseKey: String, val productRef: String, val productName: String, val phrase: String)

/** Magazyn zapamiętanych wyborów (SharedPreferences w aplikacji, atrapa w testach). */
interface ChoiceStore {
    fun all(): List<RememberedChoice>
    fun put(choice: RememberedChoice)
    fun remove(phraseKey: String)
    fun clear()
    fun removeUnchanged(snapshot: List<RememberedChoice>): Int = synchronized(this) {
        val current = all().toSet()
        val matching = snapshot.distinct().filter { it in current }
        matching.forEach { remove(it.phraseKey) }
        matching.size
    }
}

/**
 * Pamięć wyborów składników: gdy użytkownik wybierze produkt dla frazy („mąka” → mąka pszenna), następnym razem ta sama fraza jest przypisywana automatycznie
 * (z widocznym oznaczeniem „zapamiętany wybór” i możliwością zmiany). Klucz = fraza po tej samej normalizacji co rozpoznawanie (lematy, bez przymiotników opisowych).
 * Pamięć jest lokalna, edytowalna i usuwalna w Ustawieniach; nie wysyłamy jej nigdzie.
 */
class ChoiceMemory(private val store: ChoiceStore, private val keyOf: (String) -> String) {
    fun lookup(phrase: String): RememberedChoice? = keyOf(phrase).takeIf { it.isNotEmpty() }?.let { k -> store.all().firstOrNull { it.phraseKey == k } }

    /**
     * Zapisuje domyślny produkt dla frazy. Składniki o dużym wpływie na kalorie (olej, masło, ser, mąka, cukier — [com.bioos.domain.quality.CorrectionRisk.highImpact]) tylko po JAWNEJ decyzji
     * ([explicit] = true: potwierdzone w Ustawieniach → Moje domyślne); inaczej wpis jest ignorowany. Zwraca true, gdy zapisano.
     */
    fun remember(phrase: String, productRef: String, productName: String, explicit: Boolean = false): Boolean {
        val k = keyOf(phrase); if (k.isEmpty() || productRef.isBlank()) return false
        if (!explicit && com.bioos.domain.quality.CorrectionRisk.highImpact(phrase)) return false
        store.put(RememberedChoice(k, productRef, productName, phrase.trim()))
        return true
    }

    fun forget(phraseKey: String) = store.remove(phraseKey)
    fun forgetConfirmed(snapshot: List<RememberedChoice>) = store.removeUnchanged(snapshot)
    fun clear() = store.clear()
    fun all(): List<RememberedChoice> = store.all().sortedBy { it.phrase.lowercase() }
}
