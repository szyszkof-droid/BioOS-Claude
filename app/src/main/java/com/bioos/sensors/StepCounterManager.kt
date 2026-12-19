package com.bioos.sensors

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.provider.Settings
import com.bioos.BioOsApp
import com.bioos.core.bus.BioEventBus
import com.bioos.core.bus.StepSnapshot
import com.bioos.core.log.BioLog
import com.bioos.domain.nutrition.DayKeys
import com.bioos.domain.steps.StepState
import com.bioos.domain.steps.StepsTracker
import com.bioos.ui.permissions.Perms
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Kroki dziś z czujnika TYPE_STEP_COUNTER bez serwisu w tle: czujnik liczy sprzętowo także wtedy, gdy aplikacja nie działa,
 * a stan (baza, ostatni odczyt) jest zapisany w pamięci telefonu — liczy się RÓŻNICA odczytu, więc wynik nie zależy od życia procesu.
 * Logika (zmiana dnia, restart telefonu, ręczna korekta) jest w [StepsTracker] i ma testy.
 */
class StepCounterManager(
    context: Context,
    private val bus: BioEventBus,
    /** Dzień, który się zamknął (zmiana dnia wykryta przy odczycie albo na starcie) — jego kroki trafiają do historii. */
    private val onDayClosed: (com.bioos.domain.steps.ClosedDay) -> Unit = {},
    /** Wywoływane po ręcznej korekcie dzisiejszej liczby kroków — do natychmiastowej aktualizacji historii dnia. */
    private val onTodayCalibrated: (dayKey: String, steps: Int) -> Unit = { _, _ -> }
) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val stepSensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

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
     * Ręczna korekta dzisiejszych kroków (np. po przerwie przez północ — przepisanie liczby z aplikacji zdrowia telefonu).
     * Zwraca zapisaną (przyciętą do zakresu) liczbę kroków.
     */
    fun calibrateToday(exactSteps: Int): Int {
        val clamped = exactSteps.coerceIn(0, StepsTracker.MAX_CALIBRATION_STEPS)
        val now = System.currentTimeMillis()
        val todayKey = DayKeys.of(now)
        val bootTime = now - SystemClock.elapsedRealtime()
        val bootCount = readBootCount(appContext)
        val prev = load(prefs)
        if (prev != null) {
            val r = StepsTracker.calibrateToday(prev, clamped, todayKey, now, bootTime, bootCount)
            save(prefs, r.state)
            clearPendingCalibration(prefs)
            bus.updateSteps(StepSnapshot(stepsToday = r.stepsToday, estimatedMetersToday = r.stepsToday * 0.76, approximate = false, note = null))
        } else {
            prefs.edit().putString(KEY_PENDING_CALIB_DAY, todayKey).putInt(KEY_PENDING_CALIB_STEPS, clamped).apply()
            bus.updateSteps(StepSnapshot(stepsToday = clamped, estimatedMetersToday = clamped * 0.76, approximate = false, note = null))
        }
        onTodayCalibrated(todayKey, clamped)
        flush()
        BioLog.i("Kroki: ręczna korekta na $todayKey = $clamped")
        return clamped
    }

    /**
     * Czujnik krokomierza (vivo) zgłasza zdarzenia tylko przy zmianie, więc po starcie aplikacji UI pokazywało 0 aż do następnego kroku.
     * Publikujemy zapisany stan od razu (dzisiejszy dzień) albo zamykamy poprzedni dzień do historii (zmiana dnia).
     */
    private fun publishSavedState() {
        val now = System.currentTimeMillis()
        val r = StepsTracker.restore(load(prefs), DayKeys.of(now), now) ?: return
        bus.updateSteps(StepSnapshot(stepsToday = r.stepsToday, estimatedMetersToday = r.stepsToday * 0.76, approximate = r.approximate, note = r.note))
        r.closedDay?.let { onDayClosed(it) }
    }

    fun stop() {
        sensorManager?.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent?) {
        val total = event?.values?.firstOrNull()?.toLong() ?: return
        recordSensorTotal(total)
    }

    internal fun recordSensorTotal(total: Long) {
        val now = System.currentTimeMillis()
        val todayKey = DayKeys.of(now)
        val bootTime = now - SystemClock.elapsedRealtime()
        val bootCount = readBootCount(appContext)
        val pendingDay = prefs.getString(KEY_PENDING_CALIB_DAY, null)
        if (pendingDay == todayKey && prefs.contains(KEY_PENDING_CALIB_STEPS)) {
            val pendingSteps = prefs.getInt(KEY_PENDING_CALIB_STEPS, 0).coerceIn(0, StepsTracker.MAX_CALIBRATION_STEPS)
            val st = StepState(todayKey, base = total - pendingSteps, carried = 0L, lastTotal = total, lastTsMs = now, bootTimeMs = bootTime, bootCount = bootCount)
            save(prefs, st)
            clearPendingCalibration(prefs)
            bus.updateSteps(StepSnapshot(stepsToday = pendingSteps, estimatedMetersToday = pendingSteps * 0.76, approximate = false, note = null))
            return
        }
        val r = applyAndSave(prefs, total, now, todayKey, bootTime, bootCount)
        r.closedDay?.let { onDayClosed(it) }
        bus.updateSteps(StepSnapshot(stepsToday = r.stepsToday, estimatedMetersToday = r.stepsToday * 0.76, approximate = r.approximate, note = r.note))
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    companion object {
        internal const val PREFS_NAME = "biogem_steps_v2"
        private const val KEY_PENDING_CALIB_DAY = "pending_calib_day"
        private const val KEY_PENDING_CALIB_STEPS = "pending_calib_steps"
        private const val KEY_BOOT_COUNT = "boot_count"

        internal fun readBootCount(context: Context): Int? =
            runCatching {
                Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT)
            }.getOrNull()?.takeIf { it >= 0 }

        internal fun load(prefs: android.content.SharedPreferences): StepState? =
            if (!prefs.contains("day")) null
            else StepState(
                dayKey = prefs.getString("day", "") ?: "", base = prefs.getLong("base", 0), carried = prefs.getLong("carried", 0),
                lastTotal = prefs.getLong("last", 0), lastTsMs = prefs.getLong("ts", 0), bootTimeMs = prefs.getLong("boot", 0),
                bootCount = if (prefs.contains(KEY_BOOT_COUNT)) prefs.getInt(KEY_BOOT_COUNT, -1).takeIf { it >= 0 } else null
            )

        internal fun save(prefs: android.content.SharedPreferences, s: StepState) {
            val ed = prefs.edit().putString("day", s.dayKey).putLong("base", s.base).putLong("carried", s.carried)
                .putLong("last", s.lastTotal).putLong("ts", s.lastTsMs).putLong("boot", s.bootTimeMs)
            if (s.bootCount != null && s.bootCount >= 0) ed.putInt(KEY_BOOT_COUNT, s.bootCount) else ed.remove(KEY_BOOT_COUNT)
            ed.apply()
        }

        private fun clearPendingCalibration(prefs: android.content.SharedPreferences) {
            prefs.edit().remove(KEY_PENDING_CALIB_DAY).remove(KEY_PENDING_CALIB_STEPS).apply()
        }

        internal fun applyAndSave(
            prefs: android.content.SharedPreferences,
            total: Long,
            now: Long,
            todayKey: String,
            bootTime: Long,
            bootCount: Int? = null
        ): com.bioos.domain.steps.StepResult {
            val zone = ZoneId.systemDefault()
            val midnight = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()
            val r = StepsTracker.apply(load(prefs), total, now, todayKey, midnight, bootTime, bootCount)
            save(prefs, r.state)
            return r
        }

        /**
         * Jednorazowy, lekki odczyt kotwiczny licznika kroków w tle (WorkManager / alarm przed północą):
         * budzi czujnik na maksymalnie [timeoutMs], zapisuje stan w SharedPreferences i ewentualnie zamyka poprzedni dzień w bazie.
         * Dzięki temu przy przejściu przez północ nie dochodzi do wielogodzinnego rozdzielania kroków na dni.
         */
        fun captureOneShot(context: Context, timeoutMs: Long = 2_500L): Boolean {
            val appCtx = context.applicationContext
            if (!Perms.granted(appCtx, Perms.activity())) return false
            val sm = appCtx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return false
            val sensor = sm.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) ?: return false
            val latch = CountDownLatch(1)
            val reading = AtomicReference<Long?>(null)
            val ht = HandlerThread("bioos-step-anchor").apply { start() }
            val handler = Handler(ht.looper)
            val listener = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent?) {
                    val v = event?.values?.firstOrNull()?.toLong() ?: return
                    if (reading.compareAndSet(null, v)) latch.countDown()
                }
                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            }
            return try {
                val ok = sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_NORMAL, handler)
                if (!ok) return false
                runCatching { sm.flush(listener) }
                latch.await(timeoutMs, TimeUnit.MILLISECONDS)
                val total = reading.get() ?: return false
                val app = appCtx as? BioOsApp
                val activeMgr = app?.activeStepManager()
                if (activeMgr != null) {
                    activeMgr.recordSensorTotal(total)
                } else {
                    val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    val now = System.currentTimeMillis()
                    val todayKey = DayKeys.of(now)
                    val bootTime = now - SystemClock.elapsedRealtime()
                    val r = applyAndSave(prefs, total, now, todayKey, bootTime, readBootCount(appCtx))
                    if (app != null) {
                        r.closedDay?.let { c ->
                            runCatching {
                                kotlinx.coroutines.runBlocking {
                                    app.database.bioDao().upsertStepDay(c.dayKey, c.steps.toInt(), null, c.approximate, now)
                                }
                            }
                        }
                    }
                }
                BioLog.i("Kroki (kotwica w tle): zapisano odczyt licznika=$total")
                true
            } catch (e: Exception) {
                BioLog.e("Kroki (kotwica w tle): błąd odczytu", e)
                false
            } finally {
                runCatching { sm.unregisterListener(listener) }
                runCatching { ht.quitSafely() }
            }
        }
    }
}
