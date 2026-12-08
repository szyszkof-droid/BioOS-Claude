package com.bioos.data.kitchen

import android.app.Application
import com.bioos.data.products.LookupResult
import com.bioos.data.products.SqliteCommunityStore
import com.bioos.domain.kitchen.DefaultKitchenToolExecutor
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.products.CommunitySearch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class TypedKitchenTest {
    @Test fun bareProductThenAmountUsesPolishCatalogWithoutKeyOrNetwork() = runBlocking {
        val catalog = Kit.FakeCatalog(mutableListOf())
        val store = SqliteCommunityStore(RuntimeEnvironment.getApplication())
        catalog.communityFn = { text -> CommunitySearch.search(store, text) }
        catalog.online = true
        val llm = FakeLlm()
        val repo = KitchenRepository(FakeKitchenStore())
        val id = repo.newConversation()
        val writer = Kit.FakeWriter()
        val brain = KitchenBrain(llm, repo, { conv ->
            val drafts = RepoDraftStore(repo, conv)
            KitchenSession(conv, DefaultKitchenToolExecutor(catalog, drafts, writer, Kit.FakeDiary()) { emptyList() }, drafts, catalog)
        }, { emptyList() })
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val c = KitchenChatController(id, brain, repo, { emptyList() }, { LookupResult.Failed("unused") }, scope)
            c.send("serek wiejski")
            c.join()
            val line = c.state.value.evaluation!!.lines.single()
            assertTrue(line.name, line.name.contains("serek wiejski", ignoreCase = true))
            assertNotNull(line.product?.barcode)
            assertTrue(line.needsAmount)
            c.send("200 g")
            c.join()
            assertEquals(200.0, c.state.value.draft.ingredients.single().grams, 0.0)
            assertNotNull(c.state.value.evaluation!!.calculation)
            c.send("100 g xyzqprtt")
            c.join()
            assertEquals(2, c.state.value.draft.ingredients.size)
            c.send("toxic waste greensower candy")
            c.join()
            val candy = c.state.value.pending.single { it.name == "toxic waste greensower candy" }
            val candidate = candy.options.single { it.barcode == "5060045050311" }
            c.resolvePending(candy.id, candidate)
            assertEquals(candidate.barcode, c.state.value.evaluation!!.lines.last().product?.barcode)
            c.send("masło łaciate")
            c.join()
            assertEquals("5900820000257", c.state.value.evaluation!!.lines.last().product?.barcode)
            assertNull(c.state.value.error)
            assertTrue(llm.calls.isEmpty() && catalog.aiAsked.isEmpty() && catalog.searched.isEmpty() && catalog.pieceAsked.isEmpty())
            assertTrue(writer.meals.isEmpty())
        } finally {
            scope.cancel()
        }
    }
}
