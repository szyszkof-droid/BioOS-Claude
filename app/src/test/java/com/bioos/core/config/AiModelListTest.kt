package com.bioos.core.config

import com.bioos.core.config.AiModelList.AddResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AiModelListTest {

    @Test fun `dodanie nazwy - przycieta, dopisana na koniec i wybrana`() {
        val r = AiModelList.add(listOf("a"), "  model-x/1.2:beta ") as AddResult.Added
        assertEquals(listOf("a", "model-x/1.2:beta"), r.list); assertEquals("model-x/1.2:beta", r.name)
    }

    @Test fun `puste, ze spacja w srodku i za dlugie nazwy to bledy z komunikatem`() {
        assertTrue((AiModelList.add(emptyList(), "   ") as AddResult.Invalid).message.contains("Wpisz nazwę"))
        assertTrue((AiModelList.add(emptyList(), "dwa slowa") as AddResult.Invalid).message.contains("spacji"))
        assertTrue((AiModelList.add(emptyList(), "x".repeat(AiModelList.MAX_LENGTH + 1)) as AddResult.Invalid).message.contains("za długa"))
        assertTrue(AiModelList.add(emptyList(), "x".repeat(AiModelList.MAX_LENGTH)) is AddResult.Added) // granica włącznie
    }

    @Test fun `duplikat bez wzgledu na wielkosc liter wskazuje istniejacy wpis zamiast dublowac`() {
        val r = AiModelList.add(listOf("Model-A"), "model-a") as AddResult.Duplicate
        assertEquals("Model-A", r.name); assertEquals(listOf("Model-A"), r.list)
    }

    @Test fun `usuwanie i wybor - wybrany model musi byc na liscie, inaczej pusty (bez zgadywania)`() {
        assertEquals(listOf("b"), AiModelList.remove(listOf("a", "b"), "a"))
        assertEquals(listOf("a"), AiModelList.remove(listOf("a"), "nie ma"))
        assertEquals("a", AiModelList.normalizeSelection("a", listOf("a", "b")))
        assertEquals("", AiModelList.normalizeSelection("c", listOf("a", "b")))
        assertEquals("", AiModelList.normalizeSelection("a", emptyList()))
    }

    @Test fun `zapis i odczyt listy, puste wpisy i duplikaty sa odrzucane`() {
        val list = listOf("meta-llama/x", "gpt:1")
        assertEquals(list, AiModelList.decode(AiModelList.encode(list)))
        assertEquals(emptyList<String>(), AiModelList.decode(AiModelList.encode(emptyList())))
        assertEquals(emptyList<String>(), AiModelList.decode(null))
        assertEquals(listOf("a", "b"), AiModelList.decode("a|| ||b||a"))
    }

    @Test fun `migracja - brak listy i zapisany model trafia na liste, brak obu to pusta lista, istniejaca lista wygrywa`() {
        assertEquals(listOf("stary-model"), AiModelList.migrate(null, " stary-model "))
        assertEquals(emptyList<String>(), AiModelList.migrate(null, null))
        assertEquals(emptyList<String>(), AiModelList.migrate(null, "   "))
        assertEquals(listOf("a"), AiModelList.migrate("a", "inny"))
        assertEquals(emptyList<String>(), AiModelList.migrate("", "inny")) // użytkownik świadomie usunął wszystko
    }

    @Test fun `konfiguracja - domyslnie brak wybranego modelu i brak list, modelFor i withModel dzialaja per dostawca`() {
        val c = UserProfileConfig()
        assertEquals("", c.activeModelName()); assertEquals(emptyList<String>(), c.modelsFor(AiProvider.GEMINI))
        val c2 = c.withModel(AiProvider.OPENAI, "m1").copy(aiProvider = AiProvider.OPENAI)
        assertEquals("m1", c2.activeModelName()); assertEquals("", c2.modelFor(AiProvider.GROQ))
    }
}
