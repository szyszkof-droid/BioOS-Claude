package com.bioos.domain.cooking

/** The UI checks notification permission first. The same controller owns both calls. */
internal class CookingTimerActions(
    val controller: CookingController,
    private val schedule: (CookingTimer) -> Boolean,
    private val cancelAlarm: (Int) -> Unit
) {
    class Start(val event: CookingEvent, val timer: CookingTimer?, val scheduled: Boolean)

    fun start(minutes: Double): Start {
        val event = controller.handle(CookingCommand.StartTimer(minutes))
        val timer = if (event.ok) controller.timers.lastOrNull() else null
        return Start(event, timer, timer != null && schedule(timer))
    }

    /** null means the user must select a timer on screen. Never choose another target. */
    fun cancel(delivery: CookingVoiceSession.Delivery): CookingEvent? {
        val target = delivery.cancellationTarget(controller) ?: return null
        cancelAlarm(target.id)
        return controller.handle(CookingCommand.CancelTimer(target.id))
    }
}
