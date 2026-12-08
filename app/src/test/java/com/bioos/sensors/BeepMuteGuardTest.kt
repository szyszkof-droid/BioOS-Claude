package com.bioos.sensors

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BeepMuteGuardTest {

    private class FakeAudio(val muted: MutableSet<Int> = mutableSetOf(), var refuse: Set<Int> = emptySet()) : MuteableStreams {
        override val streams = listOf(1, 2, 3)
        override fun isMuted(stream: Int) = stream in muted
        override fun setMuted(stream: Int, muted: Boolean): Boolean {
            if (stream in refuse) return false
            if (muted) this.muted.add(stream) else this.muted.remove(stream)
            return true
        }
    }

    private class FakeStore(var data: Set<Int> = emptySet()) : MuteLedgerStore {
        override fun load() = data
        override fun save(streams: Set<Int>) { data = streams }
    }

    @Test fun muteThenRestoreReturnsSound() {
        val audio = FakeAudio(); val store = FakeStore()
        val g = BeepMuteGuard(audio, store)
        g.mute()
        assertEquals(setOf(1, 2, 3), audio.muted)
        assertEquals(setOf(1, 2, 3), store.data)
        g.restore()
        assertTrue(audio.muted.isEmpty())
        assertTrue(store.data.isEmpty())
    }

    @Test fun restoreAfterProcessDeathUsesPersistedLedger() {
        val audio = FakeAudio(); val store = FakeStore()
        BeepMuteGuard(audio, store).mute()
        // „zabicie procesu”: nowy obiekt, ten sam zapis i ten sam (wyciszony) telefon
        BeepMuteGuard(audio, store).restore()
        assertTrue(audio.muted.isEmpty())
    }

    @Test fun streamMutedByUserIsNotTouched() {
        val audio = FakeAudio(muted = mutableSetOf(2)); val store = FakeStore()
        val g = BeepMuteGuard(audio, store)
        g.mute()
        assertEquals(setOf(1, 3), store.data)
        g.restore()
        assertEquals(setOf(2), audio.muted) // wyciszenie użytkownika zostaje
    }

    @Test fun restoreWithEmptyLedgerChangesNothing() {
        val audio = FakeAudio(muted = mutableSetOf(1)); val store = FakeStore()
        BeepMuteGuard(audio, store).restore()
        assertEquals(setOf(1), audio.muted)
    }

    @Test fun muteIsIdempotent() {
        val audio = FakeAudio(); val store = FakeStore()
        val g = BeepMuteGuard(audio, store)
        g.mute(); g.mute()
        assertEquals(setOf(1, 2, 3), store.data)
        g.restore()
        assertTrue(audio.muted.isEmpty())
    }

    @Test fun refusedMuteIsNotRecorded() {
        val audio = FakeAudio(refuse = setOf(2)); val store = FakeStore()
        BeepMuteGuard(audio, store).mute()
        assertEquals(setOf(1, 3), store.data)
        assertFalse(2 in audio.muted)
    }

    @Test fun failedRestoreStaysInLedgerForNextAttempt() {
        val audio = FakeAudio(); val store = FakeStore()
        val g = BeepMuteGuard(audio, store)
        g.mute()
        audio.refuse = setOf(3)
        g.restore()
        assertEquals(setOf(3), store.data)
        audio.refuse = emptySet()
        g.restore()
        assertTrue(store.data.isEmpty() && audio.muted.isEmpty())
    }
}
