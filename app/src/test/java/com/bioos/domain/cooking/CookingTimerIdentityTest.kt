package com.bioos.domain.cooking

import com.bioos.domain.dishes.RecipeSnapshot
import org.junit.Assert.*
import org.junit.Test

class CookingTimerIdentityTest {
    private var now = 100L
    private val controller = CookingController(RecipeSnapshot("Próba", 2, emptyList(), List(18) { "$it" })) { now }
    private fun start(minutes: Double): CookingTimer {
        assertTrue(controller.handle(CookingCommand.StartTimer(minutes)).ok)
        return controller.timers.last()
    }

    @Test fun cancellationPreservesOlderDeadlineAndId() {
        val first = start(12.0)
        now += 1_000
        val last = start(3.0)
        now += 40_000
        assertNull(controller.cancellationTarget(first.id))
        val id = controller.cancellationTarget(last.id)!!.id
        assertTrue(controller.handle(CookingCommand.CancelTimer(id)).ok)
        assertEquals(first, controller.timers.single())
        assertEquals(679_000L, controller.timers.single().remainingMs(now))
        assertNull(controller.cancellationTarget(id))
        assertTrue(controller.collectFinished().isEmpty())
    }

    @Test fun expiryDoesNotCancelAnotherTimer() {
        val first = start(12.0)
        val short = start(0.5)
        now += 30_000
        assertNull(controller.cancellationTarget(short.id))
        assertEquals(listOf(short), controller.collectFinished())
        assertNull(controller.cancellationTarget(short.id))
        assertEquals(first, controller.timers.single())
        assertTrue(controller.collectFinished().isEmpty())
    }

    @Test fun newTimerDoesNotInheritAnOlderRequest() {
        val before = start(3.0)
        assertTrue(controller.handle(CookingCommand.CancelTimer(before.id)).ok)
        val after = start(3.0)
        assertNotEquals(before.id, after.id)
        assertNull(controller.cancellationTarget(before.id))
        assertNull(controller.cancellationTarget(null))
        assertEquals(after, controller.cancellationTarget(after.id))
    }
}
