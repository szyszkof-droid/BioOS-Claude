package com.bioos.sensors

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import com.bioos.core.bus.BioEventBus
import com.bioos.core.bus.StepSnapshot
import com.bioos.core.log.BioLog
import com.bioos.domain.nutrition.DayKeys
import com.bioos.domain.steps.StepState
import com.bioos.domain.steps.StepsTracker
import java.time.Instant
import java.time.ZoneId

/**
 * Kroki dziś z czujnika TYPE_STEP_COUNTER bez serwisu w tle: czujnik liczy sprzętowo także wtedy, gdy aplikacja nie działa,
 * a stan (baza, ostatni odczyt) jest zapisany w pamięci telefonu — liczy się RÓŻNICA odczytu, więc wynik nie zależy od życia procesu.
 * Logika (zmiana dnia, restart telefonu) jest w [StepsTracker] i ma testy.
 */
class StepCounterManager(
    context: Context,
    private val bus: BioEventBus,
    /** Dzień, który się zamknął (zmiana dnia wykryta przy odczycie albo na starcie) — jego kroki trafiają do historii. */
    private val onDayClosed: (com.bioos.domain.steps.ClosedDay) -> Unit = {}
) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val stepSensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
    private val prefs = context.getSharedPreferences("biogem_steps_v2", Context.MODE_PRIVATE)

    fun start() {
        if (stepSensor == null) {
            BioLog.e("Brak czujnika kroków (TYPE_STEP_COUNTER) w tym telefonie")
            return
        }
        sensorManager?.registerListener(this, stepSensor, SensorManager.SENSOR_DELAY_NORMAL)
        publishSavedState()
        flush()
        BioLog.i("Kroki: zarejestrowano czujnik TYPE_STEP_COUNTER")
    }

    /** Wymusza opróżnienie bufora FIFO czujnika kroków (szczególnie po powrocie do aplikacji). */
    fun flush() {
        if (stepSensor != null) runCatching { sensorManager?.flush(this) }
    }

    /**
     * Czujnik krokomierza (vivo) zgłasza zdarzenia tylko przy zmianie, więc po starcie aplikacji UI pokazywało 0 aż do następnego kroku.
     * Publikujemy zapisany stan od razu (dzisiejszy dzień) albo zamykamy poprzedni dzień do historii (zmiana dnia).
     */
    private fun publishSavedState() {
        val now = System.currentTimeMillis()
        val r = StepsTracker.restore(load(), DayKeys.of(now), now) ?: return
        bus.updateSteps(StepSnapshot(stepsToday = r.stepsToday, estimatedMetersToday = r.stepsToday * 0.76, approximate = r.approximate, note = r.note))
        r.closedDay?.let { onDayClosed(it) }
    }

    fun stop() {
        sensorManager?.unregisterListener(this)
    }

    private fun load(): StepState? =
        if (!prefs.contains("day")) null
        else StepState(
            dayKey = prefs.getString("day", "") ?: "", base = prefs.getLong("base", 0), carried = prefs.getLong("carried", 0),
            lastTotal = prefs.getLong("last", 0), lastTsMs = prefs.getLong("ts", 0), bootTimeMs = prefs.getLong("boot", 0)
        )

    private fun save(s: StepState) {
        prefs.edit().putString("day", s.dayKey).putLong("base", s.base).putLong("carried", s.carried)
            .putLong("last", s.lastTotal).putLong("ts", s.lastTsMs).putLong("boot", s.bootTimeMs).apply()
    }

    override fun onSensorChanged(event: SensorEvent?) {
        val total = event?.values?.firstOrNull()?.toLong() ?: return
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val midnight = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()
        val bootTime = now - SystemClock.elapsedRealtime()
        val r = StepsTracker.apply(load(), total, now, DayKeys.of(now), midnight, bootTime)
        save(r.state)
        r.closedDay?.let { onDayClosed(it) }
        bus.updateSteps(StepSnapshot(stepsToday = r.stepsToday, estimatedMetersToday = r.stepsToday * 0.76, approximate = r.approximate, note = r.note))
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
