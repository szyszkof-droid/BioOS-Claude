package com.bioos.audit

import android.app.Application
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Recomposer
import kotlinx.coroutines.*
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.data.db.StrengthSetEntity
import com.bioos.domain.ingredients.ChoiceMemory
import com.bioos.domain.ingredients.ChoiceStore
import com.bioos.domain.ingredients.RememberedChoice
import com.bioos.ui.dishes.ChoiceMemorySettings
import com.bioos.ui.newui.EditLoggedSetDialog
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.time.Duration

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [34], shadows = [CookingTestHost::class],
    qualifiers = "w440dp-h1260dp-port-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(InternalComposeUiApi::class)
class DestructiveActionConsentTest {
    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val host get() = activity.get()
    private val frames = BroadcastFrameClock()
    private val loop = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + frames)
    private val composer = Recomposer(loop.coroutineContext).also { active ->
        loop.launch { active.runRecomposeAndApplyChanges() }
    }
    private var frame = 0L
    @After fun finish() {
        activity.pause().stop().destroy()
        composer.cancel()
        loop.cancel()
    }

    // Okno edycji ma odrębny korzeń Compose. Wykonujemy akcje dostępności
    // w widocznym oknie i kontrolujemy stan po kolejnych klatkach.
    private fun draw() {
        repeat(3) {
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            frame += 16_666_667L
            frames.sendFrame(frame)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            val view = ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }?.window?.decorView
                ?: host.window.decorView
            if (view.width > 0 && view.height > 0) {
                val width = View.MeasureSpec.makeMeasureSpec(view.width, View.MeasureSpec.EXACTLY)
                val height = View.MeasureSpec.makeMeasureSpec(view.height, View.MeasureSpec.EXACTLY)
                view.measure(width, height)
                view.layout(0, 0, view.measuredWidth, view.measuredHeight)
            }
        }
    }
    private fun nodes(): List<SemanticsNode> {
        draw()
        val dialog = ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }
        val root = (dialog?.window ?: host.window).decorView
        fun roots(view: View): List<ViewRootForTest> = when (view) {
            is ViewRootForTest -> listOf(view)
            is ViewGroup -> (0 until view.childCount).flatMap { roots(view.getChildAt(it)) }
            else -> emptyList()
        }
        fun tree(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::tree)
        val all = roots(root).flatMap { tree(it.semanticsOwner.rootSemanticsNode) }
        assertTrue("Oczekiwano widocznego okna Compose", all.size > 1)
        return all
    }
    private fun matching(text: String) = nodes().filter { node ->
        node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == text } == true
    }
    private fun shows(text: String) = matching(text).isNotEmpty()
    private fun clickLabel(text: String) {
        val actions = matching(text).mapNotNull { it.config.getOrNull(SemanticsActions.OnClick)?.action }
        assertEquals(text, 1, actions.size)
        assertTrue(actions.single().invoke())
        draw()
    }

    private val first = StrengthSetEntity(
        id = 4, sessionId = 7, exerciseName = "Wiosłowanie", exerciseId = "row_bb",
        weightKg = 35f, reps = 8, rir = 2, restSecondsBeforeSet = 90,
        peakBpm = null, startBpm = null, timestampMs = 100
    )
    private val current = mutableStateOf(first)
    private val deleted = mutableListOf<Long>()
    private val saved = mutableListOf<Triple<Float, Int, Int>>()
    private var dismissed = false
    private fun edit(allowDelete: Boolean = true) {
        host.setContent(composer) {
            val item = current.value
            EditLoggedSetDialog(item, { dismissed = true }, { w, r, rir -> saved += Triple(w, r, rir) },
                if (allowDelete) ({ deleted.add(item.id); Unit }) else null)
        }
    }

    private fun requestDelete() {
        clickLabel("Usuń serię")
        draw()
        assertTrue("Przed potwierdzeniem seria nadal istnieje", deleted.isEmpty())
        assertTrue(saved.isEmpty())
    }

    @Test fun cancelDeletionLeavesSeriesAndFollowingEditUntouched() {
        edit()
        requestDelete()
        clickLabel("Anuluj")
        draw()
        assertTrue(deleted.isEmpty())
        assertTrue(saved.isEmpty())
    }

    @Test fun confirmedSeriesDeletedOnce() {
        edit()
        requestDelete()
        clickLabel("Usuń")
        draw()
        assertEquals(listOf(4L), deleted)
        assertTrue(saved.isEmpty())
    }

    @Test fun differentSetCannotInheritApproval() {
        edit()
        requestDelete()
        run { current.value = first.copy(id = 5, reps = 10) }
        assertFalse(shows("Usuń"))
        assertTrue(shows("Usuń serię"))
        assertTrue(deleted.isEmpty())
    }

    @Test fun sameIdNewWeightRequiresNewReview() {
        edit()
        requestDelete()
        run { current.value = first.copy(weightKg = 40f) }
        assertFalse(shows("Usuń"))
        assertTrue(deleted.isEmpty())
    }

    @Test fun withoutDeleteCallbackNoRemovalAction() {
        edit(false)
        assertFalse(shows("Usuń serię"))
        clickLabel("Anuluj")
        draw()
        assertTrue(dismissed)
        assertTrue(deleted.isEmpty())
    }

    @Test fun editingRepsHasNoDeleteSideEffect() {
        edit()
        fun repsField() = nodes().single { it.config.getOrNull(SemanticsProperties.TestTag) == "edit_set_reps" }
        assertTrue(repsField().config[SemanticsActions.RequestFocus].action!!.invoke())
        val field = repsField()
        assertTrue(field.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString("9")))
        draw()
        val reps = nodes().single { it.config.getOrNull(SemanticsProperties.TestTag) == "edit_set_reps" }
        assertEquals("9", reps.config[SemanticsProperties.EditableText].text)
        clickLabel("Zapisz")
        draw()
        assertEquals(listOf(Triple(35f, 9, 2)), saved)
        assertTrue(deleted.isEmpty())
    }

    private val data = linkedMapOf<String, RememberedChoice>()
    private val memory = ChoiceMemory(object : ChoiceStore {
        override fun all() = data.values.toList()
        override fun put(choice: RememberedChoice) { data[choice.phraseKey] = choice }
        override fun remove(phraseKey: String) { data.remove(phraseKey) }
        override fun clear() { data.clear() }
    }) { it.lowercase() }
    private var changes = 0

    private fun choices(compact: Boolean = false) {
        memory.remember("Kasza", "P10", "Gryczana", explicit = true)
        memory.remember("Sok", "P11", "Pomarańczowy", explicit = true)
        host.setContent(composer) { ChoiceMemorySettings(memory, compact = compact, onChanged = { changes++ }) }
    }

    private fun requestClear() {
        clickLabel("Usuń wszystkie wybory")
        draw()
        assertEquals(setOf("kasza", "sok"), data.keys)
        assertEquals(0, changes)
    }

    @Test fun cancelBulkRemovalInCompactView() {
        choices(true)
        requestClear()
        clickLabel("Anuluj")
        draw()
        assertEquals(setOf("kasza", "sok"), data.keys)
        assertEquals(0, changes)
    }

    @Test fun bulkRemovalOneNotificationAfterConfirmation() {
        choices()
        requestClear()
        clickLabel("Usuń wszystkie")
        draw()
        assertTrue(data.isEmpty())
        assertEquals(1, changes)
    }

    @Test fun newDecisionDuringConfirmationMustSurvive() {
        choices()
        requestClear()
        run { memory.remember("Sok", "P19", "Jabłkowy", explicit = true) }
        clickLabel("Usuń wszystkie")
        draw()
        assertEquals("P19", memory.lookup("sok")?.productRef)
    }

    @Test fun emptyListCannotBeCleared() {
        host.setContent(composer) { ChoiceMemorySettings(memory) }
        assertFalse(shows("Usuń wszystkie wybory"))
        assertTrue(memory.all().isEmpty())
    }
}
