package com.bioos.reminder

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import com.bioos.core.log.BioLog

/** Otwieranie ustawień systemowych potrzebnych przypomnieniu. Każde otwarcie zwraca wynik — UI pokazuje komunikat, gdy się nie uda. */
object ReminderIntents {

    fun batteryUnrestricted(context: Context): Boolean =
        (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isIgnoringBatteryOptimizations(context.packageName) == true

    /** Próbuje kolejno podane intenty; true, jeśli któryś się otworzył. Błąd każdej próby jest logowany. */
    private fun openFirst(context: Context, intents: List<Intent>): Boolean {
        for (i in intents) {
            try {
                context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return true
            } catch (e: Exception) {
                BioLog.e("Nie można otworzyć ustawień: ${i.action ?: i.component}", e)
            }
        }
        return false
    }

    private fun appDetails(context: Context) =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))

    /** Android 12+: ekran „Alarmy i przypomnienia” dla tej aplikacji (zgoda na alarmy dokładne). */
    fun openExactAlarmSettings(context: Context): Boolean {
        val list = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}")))
            add(appDetails(context))
        }
        return openFirst(context, list)
    }

    fun openNotificationSettings(context: Context): Boolean = openFirst(
        context,
        listOf(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
            appDetails(context)
        )
    )

    /** Lista aplikacji z wyłączoną optymalizacją baterii; awaryjnie szczegóły aplikacji. */
    fun openBatterySettings(context: Context): Boolean = openFirst(
        context, listOf(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS), appDetails(context))
    )

    /** Autostart na vivo/iQOO (Funtouch/OriginOS): nazwy ekranów różnią się między wersjami, więc próbujemy kilku. */
    fun openVivoAutostart(context: Context): Boolean = openFirst(
        context,
        listOf(
            Intent().setComponent(ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity")),
            Intent().setComponent(ComponentName("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager")),
            Intent().setComponent(ComponentName("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity")),
            appDetails(context)
        )
    )

    fun isVivo(): Boolean = Build.MANUFACTURER.equals("vivo", true) || Build.BRAND.equals("vivo", true) || Build.BRAND.equals("iqoo", true)
}
