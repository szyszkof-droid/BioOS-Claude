package com.bioos.data.kitchen

import com.bioos.domain.kitchen.ConversationTitle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** FAB „Dodaj głosem” (Dziś, Dieta): trasa zakłada NOWĄ, pustą rozmowę i zgłasza jej otwarcie ekranowi Kuchni; niczego nie nagrywa. */
class KitchenEntryTest {
    @Test fun zakladaNowaPustaRozmoweIZglaszaJejOtwarcie() = runBlocking {
        val store = FakeKitchenStore(); val repo = KitchenRepository(store); val request = MutableStateFlow<Long?>(null)
        val id = KitchenEntry.openNew(repo, request)
        assertEquals(id, request.value)
        val conv = repo.observeConversations().first().single { it.id == id }
        assertEquals(ConversationTitle.DEFAULT, conv.title); assertNull(conv.recipeId)
        assertTrue("rozmowa jest pusta (bez wiadomości)", repo.observeMessages(id).first().isEmpty())
    }

    @Test fun kazdeWejscieToNowaRozmowa() = runBlocking {
        val repo = KitchenRepository(FakeKitchenStore()); val request = MutableStateFlow<Long?>(null)
        val a = KitchenEntry.openNew(repo, request); val b = KitchenEntry.openNew(repo, request)
        assertTrue(a != b); assertEquals(b, request.value); assertNotNull(repo.observeConversations().first().firstOrNull { it.id == a })
    }
}
