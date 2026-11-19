package com.bioos.data.kitchen

import com.bioos.data.products.LookupResult
import com.bioos.domain.kitchen.DefaultKitchenToolExecutor
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.voice.VoiceTerms
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Transkrypt z mikrofonu z niepewnym słowem NIE idzie do asystenta po cichu: najpierw pytanie „Czy chodziło o: …?”, poprawka jednym stuknięciem albo ręcznie, dopiero „Wyślij”. */
class VoiceReviewTest {
    private class Fixture {
        val store = FakeKitchenStore(); val catalog = Kit.FakeCatalog(Kit.catalogProducts()); val writer = Kit.FakeWriter(); val diary = Kit.FakeDiary(); val llm = FakeLlm()
        private var clock = 1_000L
        val scope = CoroutineScope(Job() + Dispatchers.Unconfined)
        val terms = VoiceTerms(brands = listOf("Piątnica", "Deco Morreno"), names = listOf("Serek wiejski naturalny", "Jajka", "Ryż", "Kakao ciemne"))
        fun repo() = KitchenRepository(store) { clock++ }
        fun brain(): KitchenBrain {
            val repo = repo()
            return KitchenBrain(llm, repo, { id ->
                val drafts = RepoDraftStore(repo, id)
                KitchenSession(id, DefaultKitchenToolExecutor(catalog, drafts, writer, diary) { emptyList() }, drafts, catalog)
            }, { emptyList() })
        }
        suspend fun controller(): KitchenChatController { val id = repo().newConversation(); return KitchenChatController(id, brain(), repo(), { emptyList() }, { LookupResult.Failed("atrapa") }, scope, voiceTerms = { terms }) }
    }

    private val ok = """{"reply":"ok","actions":[],"ignored":[]}"""

    @Test fun `niepewne slowo zatrzymuje wysylke - zadnego wywolania AI ani wiadomosci, tylko pytanie`() = runBlocking {
        val f = Fixture(); val c = f.controller()
        val r = c.sendForVoice("dodaj 200 gramów serka tętnica")
        assertTrue(r.spoken.contains("Sprawdź transkrypt")); assertNull(r.error)
        assertTrue("AI nie dostało niczego", f.llm.calls.isEmpty()); assertTrue(c.state.value.messages.isEmpty())
        val review = c.state.value.voiceReview!!
        assertEquals(listOf("tętnica"), review.review.uncertainWords); assertEquals("Piątnica", review.review.suggestions.single().to)
        assertEquals("tekst nie został podmieniony", "dodaj 200 gramów serka tętnica", review.text)
    }

    @Test fun `Tak - zamienia tylko to slowo, a wyslanie idzie do asystenta z poprawionym tekstem`() = runBlocking {
        val f = Fixture(); val c = f.controller()
        c.sendForVoice("dodaj 200 gramów serka tętnica")
        c.applyVoiceSuggestion(c.state.value.voiceReview!!.review.suggestions.single())
        assertEquals("dodaj 200 gramów serka Piątnica", c.state.value.voiceReview!!.text)
        assertTrue("po poprawce nie ma już niepewnych słów", !c.state.value.voiceReview!!.review.needsReview)
        f.llm.reply(ok)
        c.sendVoiceReview(); c.join()
        assertNull(c.state.value.voiceReview)
        assertEquals("dodaj 200 gramów serka Piątnica", c.state.value.messages.first().text)
    }

    @Test fun `Wyslij bez poprawki wysyla oryginal - uzytkownik decyduje, nic nie jest podmieniane`() = runBlocking {
        val f = Fixture(); val c = f.controller()
        c.sendForVoice("dodaj tętnica")
        f.llm.reply(ok)
        c.sendVoiceReview(); c.join()
        assertEquals("dodaj tętnica", c.state.value.messages.first().text)
    }

    @Test fun `reczna poprawka tekstu przelicza niepewne slowa, odrzucenie czysci karte`() = runBlocking {
        val f = Fixture(); val c = f.controller()
        c.sendForVoice("dodaj brak prawa tylko")
        assertTrue(c.state.value.voiceReview!!.review.suggestions.isEmpty()); assertTrue(c.state.value.voiceReview!!.review.needsReview)
        c.editVoiceReview("dodaj 100 gramów ryżu")
        assertTrue(!c.state.value.voiceReview!!.review.needsReview)
        c.dismissVoiceReview(); assertNull(c.state.value.voiceReview); assertTrue(f.llm.calls.isEmpty())
    }

    @Test fun `tekst ze znanymi slowami idzie do asystenta od razu, bez karty`() = runBlocking {
        val f = Fixture(); val c = f.controller()
        f.llm.reply("""{"reply":"Dodaję.","actions":[{"tool":"dodaj_skladnik","args":{"produkt":"ryż","gramy":100}}],"ignored":[]}""")
        f.llm.reply("Dodane.")
        val r = c.sendForVoice("dodaj 100 gramów ryżu")
        assertNull(c.state.value.voiceReview); assertNotNull(r.spoken); assertEquals(1, c.state.value.evaluation!!.lines.size)
    }
}
