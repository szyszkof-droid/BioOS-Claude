package com.bioos.sensors

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import com.bioos.core.bus.BioEventBus
import com.bioos.core.bus.StepSnapshot
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class StepCounterManager(
    context: Context,
    private val bus: BioEventBus
) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val stepSensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
    private val prefs = context.getSharedPreferences("biogem_steps", Context.MODE_PRIVATE)

    fun start() {
        if (stepSensor != null) {
            sensorManager?.registerListener(this, stepSensor, SensorManager.SENSOR_DELAY_NORMAL)
        }
    }

    fun stop() {
        sensorManager?.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent?) {
        val totalSinceBoot = event?.values?.firstOrNull()?.toInt() ?: return
        val todayKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val savedDay = prefs.getString("step_day", "")
        var baseSteps = prefs.getInt("step_base", totalSinceBoot)

        if (savedDay != todayKey || totalSinceBoot < baseSteps) {
            baseSteps = totalSinceBoot
            prefs.edit()
                .putString("step_day", todayKey)
                .putInt("step_base", baseSteps)
                .apply()
        }

        val todaySteps = (totalSinceBoot - baseSteps).coerceAtLeast(0)
        val meters = todaySteps * 0.76
        bus.updateSteps(StepSnapshot(stepsToday = todaySteps, estimatedMetersToday = meters))
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}