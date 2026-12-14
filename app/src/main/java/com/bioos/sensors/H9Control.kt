package com.bioos.sensors

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.bioos.ui.permissions.Perms

/** Jedyne miejsce, które uruchamia i zatrzymuje obsługę pasa H9 (przez serwis pierwszoplanowy typu connectedDevice). */
object H9Control {
    private const val PREFS = "polar_h9"
    private const val K_WANTED = "wanted"

    /** Czy użytkownik chce połączenia z pasem (po zabiciu procesu serwis wznowi się tylko wtedy). */
    fun wanted(context: Context): Boolean = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(K_WANTED, false)

    private fun setWanted(context: Context, value: Boolean) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(K_WANTED, value).apply()

    /**
     * Uruchamia serwis pasa. false = brak zgody Bluetooth (serwis typu connectedDevice nie wolno uruchomić bez niej) — wywołujący
     * pokazuje komunikat, najlepiej przez [com.bioos.ui.permissions.rememberPermissionGate].
     */
    fun start(context: Context): Boolean {
        if (!Perms.granted(context, Perms.ble())) return false
        setWanted(context, true)
        ContextCompat.startForegroundService(
            context, Intent(context, BioForegroundService::class.java).setAction(BioForegroundService.ACTION_START_BLE)
        )
        return true
    }

    internal fun clearWanted(context: Context) = setWanted(context, false)

    fun stop(context: Context) {
        setWanted(context, false)
        // zwykły startService wystarczy: serwis działa, a przy zatrzymaniu nie wchodzi w tryb pierwszoplanowy
        context.startService(Intent(context, BioForegroundService::class.java).setAction(BioForegroundService.ACTION_STOP_BLE))
    }
}

/** Data ostatniej wymiany baterii CR2025 w H9 (przypomnienie co ~12 miesięcy; patrz [com.bioos.domain.hrv.BatteryReminder]). */
object H9Battery {
    private const val PREFS = "polar_h9"
    private const val K_CHANGED = "batteryChangedAtMs"

    fun changedAtMs(context: Context): Long? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(K_CHANGED, 0L).takeIf { it > 0 }

    fun markChanged(context: Context, nowMs: Long = System.currentTimeMillis()) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong(K_CHANGED, nowMs).apply()
    }
}
