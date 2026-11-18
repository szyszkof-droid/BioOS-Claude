package com.bioos.data.kitchen

import com.bioos.domain.kitchen.AddOrigin
import com.bioos.domain.kitchen.AiEstimateOutcome
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.kitchen.OnlineLookup
import com.bioos.domain.kitchen.Quantity
import com.bioos.domain.kitchen.ToolCall
import com.bioos.domain.kitchen.ToolResult
import com.bioos.domain.products.Nutrients100
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Kwalifikator zapytania (stan produktu) niespełniony w źródle: drabina idzie dalej, pytanie o wersję zbliżoną dopiero na końcu. */
class QualifiedLadderTest {
    private val n = Nutrients100(155.0, 13.0, 11.0, 1.1)
    private fun addTo(env: Kit.Env, name: String) = runBlocking { env.executor.execute(ToolCall.AddIngredient(name, Quantity(grams = 100.0))) }
    private fun envWithRawEgg(): Kit.Env {
        val env = Kit.Env()
        env.catalog.products += Kit.product(50, "Jajko kurze, całe, surowe", n = n, aliases = listOf("jajko", "Egg, whole, raw, fresh"))
        return env
    }

    @Test fun `jajko kurze ugotowane - lokalnie tylko surowe wiec idzie dalej do szacunku AI, nie bierze surowego`() {
        val env = envWithRawEgg()
        env.catalog.aiResults["jajko kurze ugotowane"] = AiEstimateOutcome.Estimated(Kit.product(0, "Jajko kurze ugotowane", n = n, confirmed = false))
        val r = addTo(env, "jajko kurze ugotowane")
        assertTrue(r.toString(), r is ToolResult.Ok)
        assertEquals(AddOrigin.AI_ESTIMATE, (r as ToolResult.Ok).origin)
        assertEquals(listOf("jajko kurze ugotowane"), env.catalog.communitySearched)   // baza PL też sprawdzona przed AI
    }

    @Test fun `baza PL z wersja ugotowana wygrywa przed szacunkiem AI`() {
        val env = envWithRawEgg()
        env.catalog.communityResults["jajko kurze ugotowane"] = listOf(Kit.product(0, "Jajka ugotowane na twardo", n = n, confirmed = false))
        env.catalog.aiResults["jajko kurze ugotowane"] = AiEstimateOutcome.Estimated(Kit.product(0, "AI", n = n, confirmed = false))
        assertEquals(AddOrigin.COMMUNITY, (addTo(env, "jajko kurze ugotowane") as ToolResult.Ok).origin)
        assertTrue(env.catalog.aiAsked.isEmpty())
    }

    @Test fun `internet zwraca tylko surowe - kwalifikator niespelniony, drabina idzie do AI`() {
        val env = envWithRawEgg(); env.catalog.online = true
        env.catalog.webResults["jajko kurze ugotowane"] = OnlineLookup.Hits(listOf(Kit.product(0, "Jajko surowe", n = n, confirmed = false)), "OFF")
        env.catalog.aiResults["jajko kurze ugotowane"] = AiEstimateOutcome.Estimated(Kit.product(0, "Jajko ugotowane AI", n = n, confirmed = false))
        assertEquals(AddOrigin.AI_ESTIMATE, (addTo(env, "jajko kurze ugotowane") as ToolResult.Ok).origin)
    }

    @Test fun `nigdzie nie ma wersji ugotowanej - pytanie o surowa (wartosci przyblizone), nic nie dodano`() {
        val env = envWithRawEgg()
        val r = addTo(env, "jajko kurze ugotowane")
        assertTrue(r.toString(), r is ToolResult.Ambiguous)
        assertTrue(r.message, r.message.contains("Nie mam wersji ugotowanej"))
        assertTrue(r.message, r.message.contains("wartości przybliżone"))
        assertEquals("Jajko kurze, całe, surowe", (r as ToolResult.Ambiguous).candidates.single().name)
        assertTrue(runBlocking { env.drafts.load() }.ingredients.isEmpty())
    }

    @Test fun `zapytanie bez kwalifikatora dziala jak dawniej`() {
        val env = envWithRawEgg()
        assertTrue(addTo(env, "jajko") is ToolResult.Ok)
    }
}
