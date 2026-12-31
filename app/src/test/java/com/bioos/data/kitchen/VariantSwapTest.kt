package com.bioos.data.kitchen

import com.bioos.domain.kitchen.DefaultKitchenToolExecutor
import com.bioos.domain.kitchen.FoodExclusion
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.kitchen.Quantity
import com.bioos.domain.kitchen.ToolCall
import com.bioos.domain.kitchen.ToolResult
import com.bioos.domain.products.Nutrients100
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Wymiana wariantu jednym stuknięciem: pełna nazwa wybranego wariantu w szkicu, lista pozostałych z kcal/100 g, gramatura zostaje. */
class VariantSwapTest {
    private class Fixture(var exclusions: List<FoodExclusion> = emptyList()) {
        val store = FakeKitchenStore(); val catalog = Kit.FakeCatalog(); val writer = Kit.FakeWriter(); val diary = Kit.FakeDiary(); val llm = FakeLlm()
        private var clock = 1_000L
        val scope = CoroutineScope(Job() + Dispatchers.Unconfined)
        fun repo() = KitchenRepository(store) { clock++ }
        fun brain(): KitchenBrain {
            val repo = repo()
            return KitchenBrain(llm, repo, { id ->
                val drafts = RepoDraftStore(repo, id)
                KitchenSession(id, DefaultKitchenToolExecutor(catalog, drafts, writer, diary) { exclusions }, drafts, catalog)
            }, { exclusions })
        }
        suspend fun conversation() = repo().newConversation()
        fun controller(id: Long) = KitchenChatController(id, brain(), repo(), { exclusions }, { com.bioos.data.products.LookupResult.Failed("atrapa") }, scope)
    }

    private fun json(vararg a: String) = "{\"reply\":\"Dodaję.\",\"actions\":[${a.joinToString(",")}],\"ignored\":[]}"
    private fun add(name: String, g: Int) = "{\"tool\":\"dodaj_skladnik\",\"args\":{\"produkt\":\"$name\",\"gramy\":$g}}"

    @Test fun `wybor typowego wariantu bez pytania, w szkicu pelna nazwa z marka`() = runBlocking {
        val f = Fixture(); val c = f.controller(f.conversation())
        f.llm.reply(json(add("serek wiejski", 200))); c.send("x", askAi = true); c.join()
        val s = c.state.value
        assertTrue(s.questions.isEmpty())
        assertEquals(4L, s.draft.ingredients.single().productId)                 // „Serek wiejski naturalny”, nie „light”
        assertEquals("Serek wiejski naturalny (Piątnica)", s.evaluation!!.lines.single().product!!.displayName)
    }

    @Test fun `wpisany dopisek light wygrywa`() = runBlocking {
        val f = Fixture(); val c = f.controller(f.conversation())
        f.llm.reply(json(add("serek wiejski light", 200))); c.send("x", askAi = true); c.join()
        assertEquals(5L, c.state.value.draft.ingredients.single().productId)
    }

    @Test fun `lista innych wariantow z kcal i wymiana jednym stukniem zachowuje gramature`() = runBlocking {
        val f = Fixture(); val c = f.controller(f.conversation())
        f.llm.reply(json(add("serek wiejski", 200))); c.send("x", askAi = true); c.join()
        c.openVariants(1)
        val panel = c.state.value.variants!!
        assertEquals(listOf("Serek wiejski light"), panel.items.map { it.name })
        assertTrue(panel.items.single().nutrients.kcal > 0)
        c.swapVariant(panel.items.single())
        val s = c.state.value
        assertNull(s.variants)
        assertEquals(5L to 200.0, s.draft.ingredients.single().let { it.productId to it.grams })
        assertTrue(s.notices.any { "Zamieniono wariant" in it.text })
        // po wymianie lista pokazuje poprzedni wariant (można wrócić)
        c.openVariants(1)
        assertEquals(listOf("Serek wiejski naturalny"), c.state.value.variants!!.items.map { it.name })
    }

    @Test fun `wariant z bazy PL jest zapisywany jako do potwierdzenia przy wymianie`() = runBlocking {
        val f = Fixture(); val c = f.controller(f.conversation())
        f.llm.reply(json(add("serek wiejski", 100))); c.send("x", askAi = true); c.join()
        f.catalog.communityResults["serek wiejski piatnica"] = listOf(Kit.product(0, "Serek wiejski ze szczypiorkiem", "Piątnica", Nutrients100(97.0, 11.0, 4.0, 3.0), confirmed = false))
        c.openVariants(1)
        val v = c.state.value.variants!!.items.first { it.name.contains("szczypiorkiem") }
        assertEquals(0L, v.id)
        c.swapVariant(v)
        val line = c.state.value.evaluation!!.lines.single()
        assertEquals("Serek wiejski ze szczypiorkiem", line.product!!.name); assertFalse(line.product!!.confirmed)
        assertEquals(100.0, line.grams, 0.0)
    }

    @Test fun `brak innych wariantow - pusta lista, nic nie jest zmieniane`() = runBlocking {
        val f = Fixture(); val c = f.controller(f.conversation())
        f.llm.reply(json(add("ryż", 100))); c.send("x", askAi = true); c.join()
        c.openVariants(1)
        assertTrue(c.state.value.variants!!.items.isEmpty())
        c.closeVariants(); assertNull(c.state.value.variants)
    }

    @Test fun `wykonawca - wymiana odrzuca nieaktualny szkic, nieznany produkt i wykluczenia`() = runBlocking {
        val env = Kit.Env(exclusions = listOf(FoodExclusion("nie jem", "light")))
        env.executor.execute(ToolCall.AddIngredient("serek wiejski", Quantity(grams = 100.0)))
        assertTrue(env.executor.execute(ToolCall.SwapVariant(1, 5L, "inna nazwa")) is ToolResult.Rejected)
        assertTrue(env.executor.execute(ToolCall.SwapVariant(1, 999L, "Serek wiejski naturalny")) is ToolResult.Rejected)
        assertTrue(env.executor.execute(ToolCall.SwapVariant(3, 5L, "Serek wiejski naturalny")) is ToolResult.Rejected)
        assertTrue(env.executor.execute(ToolCall.SwapVariant(1, 5L, "Serek wiejski naturalny")) is ToolResult.Excluded) // wariant z listy wykluczeń
        assertEquals(4L, env.drafts.draft.ingredients.single().productId)
    }
}
