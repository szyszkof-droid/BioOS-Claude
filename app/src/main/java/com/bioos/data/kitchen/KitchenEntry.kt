package com.bioos.data.kitchen

import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Wejście do Kuchni z FAB-ów „Dodaj głosem” (Dziś, Dieta): zakłada NOWĄ rozmowę i zgłasza jej otwarcie ekranowi Kuchni ([request] to `BioOsApp.kitchenOpenRequest`, czytany przez `KitchenLiveScreen`).
 * Niczego nie nagrywa i nie startuje sesji — panel trybu kuchennego z „Start” pokazuje sam ekran rozmowy; pusta rozmowa znika po wyjściu (`purgeEmptyKitchenConversations`).
 */
/** Produkt ze skanera do dodania do szkicu NOWEJ rozmowy: [grams] = null → pozycja „bez ilości” (pole ilości w Kuchni). Konsumuje ekran Kuchni po otwarciu rozmowy [conversationId]. */
data class PendingKitchenAdd(val conversationId: Long, val productName: String, val productId: Long, val grams: Double?)

object KitchenEntry {
    /**
     * „Użyj w Kuchni” (plansza skanera poza rozmową): zakłada NOWĄ rozmowę, zgłasza jej otwarcie i zostawia produkt do wstawienia do szkicu ([pending]). Niczego nie zapisuje w dzienniku —
     * szkic trafia do dziennika dopiero z przeglądu („Zapisz”).
     */
    suspend fun openNewWithProduct(
        repo: KitchenRepository, request: MutableStateFlow<Long?>, pending: MutableStateFlow<PendingKitchenAdd?>, productName: String, productId: Long, grams: Double?
    ): Long {
        val id = repo.newConversation()
        pending.value = PendingKitchenAdd(id, productName, productId, grams)
        request.value = id
        return id
    }

    suspend fun openNew(repo: KitchenRepository, request: MutableStateFlow<Long?>): Long {
        val id = repo.newConversation()
        request.value = id
        return id
    }
}
