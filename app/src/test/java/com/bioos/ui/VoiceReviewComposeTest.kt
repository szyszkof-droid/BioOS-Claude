package com.bioos.ui

import com.bioos.data.kitchen.*

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.bioos.data.products.LookupResult
import com.bioos.domain.kitchen.DefaultKitchenToolExecutor
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.voice.VoiceTerms
import com.bioos.ui.kitchen.VoiceReviewCard
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class VoiceReviewComposeTest {
    private val rule = createComposeRule()

    @get:Rule val rules: org.junit.rules.RuleChain = org.junit.rules.RuleChain.outerRule(
        object : org.junit.rules.ExternalResource() {
            override fun before() {
                val app = org.robolectric.RuntimeEnvironment.getApplication()
                org.robolectric.Shadows.shadowOf(app.packageManager)
                    .addActivityIfNotPresent(android.content.ComponentName(app, androidx.activity.ComponentActivity::class.java))
            }
        }
    ).around(rule)

    @Test fun delayedClickFromDismissedCardCannotSendNextCard() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val repo = KitchenRepository(FakeKitchenStore())
            val id = repo.newConversation()
            val llm = FakeLlm()
            val catalog = Kit.FakeCatalog()
            val brain = KitchenBrain(llm, repo, { n ->
                val drafts = RepoDraftStore(repo, n)
                val tools = DefaultKitchenToolExecutor(catalog, drafts, Kit.FakeWriter(), Kit.FakeDiary()) { emptyList() }
                KitchenSession(n, tools, drafts, catalog)
            }, { emptyList() })
            val ui = KitchenChatController(id, brain, repo, { emptyList() }, { LookupResult.Failed("test") },
                scope, voiceTerms = { VoiceTerms() })
            ui.join()
            ui.sendForVoice("2 jajka", askAi = false)
            ui.sendForVoice("75 g majonezu", askAi = false)
            rule.setContent {
                val state = ui.state.collectAsState().value
                MaterialTheme { state.voiceReview?.let { VoiceReviewCard(it, ui, scope) } }
            }
            val sendFirst = rule.onNodeWithText("Wyślij").fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
            rule.onNodeWithText("Odrzuć").performClick()
            rule.waitForIdle()
            assertEquals("75 g majonezu", ui.state.value.voiceReview?.text)
            rule.runOnIdle { sendFirst() }
            ui.join()
            assertEquals("75 g majonezu", ui.state.value.voiceReview?.text)
            assertTrue(repo.draft(id).ingredients.isEmpty())
            rule.onNodeWithText("Wyślij").performClick()
            ui.join()
            assertEquals(listOf(75.0), repo.draft(id).ingredients.map { it.grams })
            assertTrue(llm.calls.isEmpty())
        } finally { scope.cancel() }
    }
}
