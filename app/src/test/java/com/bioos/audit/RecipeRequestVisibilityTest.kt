package com.bioos.audit

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.bioos.data.kitchen.*
import com.bioos.data.products.LookupResult
import com.bioos.domain.kitchen.DefaultKitchenToolExecutor
import com.bioos.domain.kitchen.Kit
import com.bioos.ui.newui.LastAssistantLine
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class RecipeRequestVisibilityTest {
    private val ui = createComposeRule()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(object : ExternalResource() {
        override fun before() {
            val app = RuntimeEnvironment.getApplication()
            shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
        }
    }).around(ui)

    private fun checkTurn(text: String, expected: Map<Long, Double>, recipe: Boolean, speech: Boolean) = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val repo = KitchenRepository(FakeKitchenStore())
            val id = repo.newConversation()
            val catalog = Kit.FakeCatalog()
            catalog.setPieceWeight(1L, 55.0).getOrThrow()
            val writer = Kit.FakeWriter()
            val llm = FakeLlm()
            val brain = KitchenBrain(llm, repo, { n ->
                val drafts = RepoDraftStore(repo, n)
                val tools = DefaultKitchenToolExecutor(catalog, drafts, writer, Kit.FakeDiary()) { emptyList() }
                KitchenSession(n, tools, drafts, catalog)
            }, { emptyList() }, bgScope = scope)
            val controller = KitchenChatController(id, brain, repo, { emptyList() }, { LookupResult.Failed("offline") }, scope)
            controller.join()
            if (speech) controller.submitDictation(text) else controller.send(text, askAi = false)
            controller.join()
            val state = controller.state.value
            assertNull(state.error)
            assertEquals(0, llm.calls.size)
            assertTrue(writer.meals.isEmpty())
            assertTrue(writer.dishes.isEmpty())
            val items = repo.draft(id).ingredients
            assertEquals(items.toString(), expected.size, items.size)
            items.forEach { assertEquals(expected.getValue(requireNotNull(it.productId)), it.grams, 0.001) }
            ui.setContent { MaterialTheme { LastAssistantLine(state, controller, false, {}, {}) } }
            ui.onNodeWithText("Pokaż rozmowę").assertIsDisplayed()
            val action = hasText("Zapytaj AI", substring = true, ignoreCase = true)
            if (recipe) {
                ui.onNode(action).assertIsDisplayed()
            } else {
                ui.onNode(action).assertDoesNotExist()
            }
            Unit
        } finally {
            scope.cancel()
        }
    }

    @Test fun spokenRequestAfterTwoItems() =
        checkTurn("125 g ryżu i 3 jajka podaj przepis", mapOf(2L to 125.0, 1L to 165.0), true, true)

    @Test fun typedRequestAfterSingleItem() =
        checkTurn("60 g ryżu, poproszę przepis", mapOf(2L to 60.0), true, false)

    @Test fun spokenRequestAfterSingleItem() =
        checkTurn("90 g majonezu i daj mi przepis", mapOf(3L to 90.0), true, true)

    @Test fun typedRequestAfterTwoItems() =
        checkTurn("45 g ryżu i 15 g majonezu. Zaproponuj przepis", mapOf(2L to 45.0, 3L to 15.0), true, false)

    @Test fun ordinaryListNeedsNoRecipeHint() =
        checkTurn("125 g ryżu i 3 jajka", mapOf(2L to 125.0, 1L to 165.0), false, true)

    @Test fun pureRequestMustRemainVisible() =
        checkTurn("zaproponuj przepis na kolację", emptyMap(), true, false)
}
