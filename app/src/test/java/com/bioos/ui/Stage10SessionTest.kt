package com.bioos.ui

import androidx.activity.ComponentActivity
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.data.voice.ClipQueueFiles
import com.bioos.domain.voice.*
import com.bioos.ui.kitchen.sessionState
import com.bioos.ui.kitchen.speechControls
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class Stage10SessionTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    @get:Rule val temp = TemporaryFolder()

    private class Capture : MicCapture {
        lateinit var emit: (CaptureEvent) -> Unit
        override fun start(vad: VadParams, source: CaptureSource, continuous: Boolean, onEvent: (CaptureEvent) -> Unit) =
            startSegments(vad, source, onEvent)
        override fun startSegments(vad: VadParams, source: CaptureSource, onEvent: (CaptureEvent) -> Unit): AudioLossReason? {
            emit = onEvent
            return null
        }
        override fun stop() = Unit
        override fun takeClip(): AudioClip? = null
        override fun stopAndTake(): AudioClip? = null
        fun segment() = emit(CaptureEvent.Segment(VoiceEngineTest.loud(1200)))
    }

    private val drafts = mutableMapOf(1L to mutableListOf("gruszka"), 2L to mutableListOf("gruszka"))
    private val capture = Capture()
    private var calls = 0
    private var response: SttResult = SttResult.Ok("dodaj gruszkę")
    private fun session(scope: CoroutineScope, store: ClipQueueStore? = null) =
        KitchenSession(scope, capture, { calls++; response }, object : VoiceBrainPort {
            override val conversationId = 1L
            override suspend fun handle(transcript: String) = BrainReply("OK", added = listOf(AddedRef("gruszka", 100.0)))
            override suspend fun undo(refs: List<AddedRef>): Int {
                assertEquals(drafts.getValue(conversationId).single(), refs.single().name)
                drafts.getValue(conversationId).clear()
                return 1
            }
        }, object : Haptics { override fun tick() = Unit }, { VadParams() to CaptureSource.MIC },
            { SessionConfig() }, { 1L }, store = store)

    @Test fun stoppedSessionDoesNotOfferUndoForIdenticalDraftAndStaleActionCannotMutateEither() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val a = session(scope)
            a.start()
            capture.segment()
            a.stop()
            val source = MutableStateFlow<KitchenSession?>(a)
            val shown = mutableLongStateOf(1)
            lateinit var stale: () -> Unit
            rule.setContent {
                val controls = speechControls(source, shown.longValue)
                if (controls.sessionState().items.any { it.added.isNotEmpty() }) {
                    stale = controls::undo
                    Button(onClick = controls::undo) { Text("Cofnij dodanie") }
                }
            }
            rule.onNodeWithText("Cofnij dodanie").assertExists()
            rule.runOnIdle { shown.longValue = 2L }
            rule.onNodeWithText("Cofnij dodanie").assertDoesNotExist()
            rule.runOnIdle { stale(); a.undoLast(2L) }
            assertEquals(listOf("gruszka"), drafts[1L])
            assertEquals(drafts[1L], drafts[2L])
            rule.runOnIdle { shown.longValue = 1L }
            rule.onNodeWithText("Cofnij dodanie").performClick()
            rule.waitForIdle()
            assertTrue(drafts.getValue(1L).isEmpty())
            assertEquals(listOf("gruszka"), drafts[2L])
        } finally { scope.cancel() }
    }

    @Test fun freshFileStoreAfterDiscardCannotRecoverFailedWork() {
        val dir = temp.newFolder()
        val files = ClipQueueFiles(dir)
        files.save(1, VoiceEngineTest.loud(1200), 2)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val a = session(scope, files)
            response = SttResult.Failed(SttFailure.NETWORK, "offline")
            a.start()
            repeat(2) { capture.segment() }
            assertEquals(4, calls)
            assertEquals(3, files.loadAll().size)
            a.discard()
        } finally { scope.cancel() }
        val fresh = ClipQueueFiles(dir)
        assertEquals(listOf(2L), fresh.loadAll().map { it.conversationId })
        val next = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            response = SttResult.Ok("usuń gruszkę")
            session(next, fresh).start()
            assertEquals(4, calls)
        } finally { next.cancel() }
    }
}
