package com.bioos.reminder

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.bioos.BioOsApp
import com.bioos.MainActivity
import com.bioos.core.log.BioLog
import com.bioos.domain.nutrition.DayKeys
import com.bioos.domain.nutrition.WeightEntry
import com.bioos.domain.readiness.MorningRecord
import com.bioos.domain.readiness.MorningStatus
import com.bioos.domain.reminder.MorningReminderPlanner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/**
 * Przypomnienie poranne (2g2): OPCJA, DOMYŚLNIE WYŁĄCZONA; godzina w Ustawieniach (podpowiedź 06:30). Ta sama infrastruktura co niedzielne przypomnienie (AlarmManager + zapas WorkManager,
 * dedup po dniu, odtwarzanie po restarcie i zmianie czasu/strefy przez [ReminderBootReceiver]), ale BEZ alarmów dokładnych i bez nowych uprawnień: alarm okienkowy
 * (`setWindow`, ±15 min wokół godziny). Powiadomienie NEUTRALNE „Poranek — 1 minuta”, `VISIBILITY_SECRET`, kanał bez wibracji; stuknięcie otwiera trasę `today:checkin`
 * (także gdy poranek nie jest zapisany, także z zabitej aplikacji i po odblokowaniu — [MainActivity] jest singleTask i odbiera trasę w `onCreate` i `onNewIntent`).
 * Gdy dzisiejszy poranek jest już zapisany (waga, sen albo gotowość), NIE przypominamy. Do logów nie trafiają żadne dane zdrowotne.
 */
object MorningReminder {
    private const val PREFS = "morning_reminder"
    private const val K_ENABLED = "enabled"
    private const val K_MINUTE = "minuteOfDay"
    private const val K_LAST_DAY = "lastNotifiedDay"
    private const val K_NEXT_AT = "nextAtMs"
    private const val K_STATUS = "lastStatus"
    /** Kanał v2: domyślny dźwięk powiadomień + lekka wibracja (Android nie pozwala zmienić dźwięku istniejącego kanału, stąd nowy identyfikator; stary jest usuwany). Użytkownik może wyciszyć kanał w ustawieniach systemu. */
    const val CHANNEL_ID = "morning_reminder_v2"
    const val LEGACY_CHANNEL_ID = "morning_reminder"
    private const val NOTIF_ID = 2301
    private const val REQ_ALARM = 2302
    private const val REQ_OPEN = 2303
    private const val WORK_TAG = "morning_reminder_work"
    /** Dodatek intentu z trasą do otwarcia po starcie ([MainActivity] → `BioOsApp.pendingRoute`). */
    const val EXTRA_ROUTE = "com.bioos.extra.ROUTE"

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    data class Settings(val enabled: Boolean, val minuteOfDay: Int, val nextAtMs: Long?, val lastStatus: String?)

    fun settings(c: Context): Settings = prefs(c).let { p ->
        Settings(p.getBoolean(K_ENABLED, false), p.getInt(K_MINUTE, MorningReminderPlanner.DEFAULT_MINUTE_OF_DAY), p.getLong(K_NEXT_AT, 0L).takeIf { it > 0 }, p.getString(K_STATUS, null))
    }

    private fun setStatus(c: Context, text: String) { prefs(c).edit().putString(K_STATUS, text).apply() }

    /** Włącza/wyłącza: włączenie planuje najbliższe okno, wyłączenie ANULUJE alarm i zadanie zapasowe. Zgodę na powiadomienia prosi UI przed wywołaniem. */
    fun setEnabled(c: Context, on: Boolean) {
        prefs(c).edit().putBoolean(K_ENABLED, on).apply()
        if (on) { reschedule(c); setStatus(c, enabledStatus(c)) } else { cancel(c); prefs(c).edit().remove(K_NEXT_AT).apply(); setStatus(c, "Wyłączone.") }
    }

    /** Zmiana godziny: przeplanowanie od razu (stary alarm anulowany). */
    fun setMinuteOfDay(c: Context, minuteOfDay: Int) {
        prefs(c).edit().putInt(K_MINUTE, minuteOfDay.coerceIn(0, 24 * 60 - 1)).apply()
        if (settings(c).enabled) { reschedule(c); setStatus(c, enabledStatus(c)) }
    }

    /** Aktualny stan po włączeniu / zmianie godziny (zamiast starego „Wyłączone.” albo wyniku sprzed wyłączenia). */
    private fun enabledStatus(c: Context): String {
        val s = settings(c)
        return "Włączone, następne około " + (s.nextAtMs?.let { com.bioos.domain.format.PolishDates.formatDayKey(DayKeys.of(it)) + " " } ?: "") + MorningReminderPlanner.format(s.minuteOfDay) + "."
    }

    /** Restart telefonu, zmiana czasu/strefy, aktualizacja aplikacji: odtwarza alarm, jeśli przypomnienie jest włączone ([ReminderBootReceiver]). */
    fun rescheduleIfEnabled(c: Context) { if (settings(c).enabled) reschedule(c) }

    private fun alarmIntent(c: Context) = PendingIntent.getBroadcast(c, REQ_ALARM, Intent(c, MorningReminderReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun cancel(c: Context) {
        (c.getSystemService(Context.ALARM_SERVICE) as? AlarmManager)?.cancel(alarmIntent(c))
        runCatching { WorkManager.getInstance(c).cancelAllWorkByTag(WORK_TAG) }
    }

    private fun reschedule(c: Context, fromMs: Long = System.currentTimeMillis()) {
        val s = settings(c)
        val at = MorningReminderPlanner.nextFireMs(fromMs, s.minuteOfDay)
        cancel(c); schedule(c, at)
        prefs(c).edit().putLong(K_NEXT_AT, at).apply()
    }

    private fun schedule(c: Context, targetMs: Long) {
        val am = c.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        if (am != null) {
            try {
                // okno ±15 min wokół godziny: alarm NIEDOKŁADNY (bez zgody „Alarmy i przypomnienia”, bez nowych uprawnień)
                am.setWindow(AlarmManager.RTC_WAKEUP, MorningReminderPlanner.windowStartMs(targetMs), MorningReminderPlanner.windowLengthMs, alarmIntent(c))
            } catch (e: Exception) { BioLog.e("Ustawienie alarmu (poranek) nie powiodło się: ${e::class.java.simpleName}") }
        }
        runCatching {
            val work = OneTimeWorkRequest.Builder(MorningReminderWorker::class.java)
                .setInitialDelay((targetMs - System.currentTimeMillis()).coerceAtLeast(0), TimeUnit.MILLISECONDS).addTag(WORK_TAG).build()
            WorkManager.getInstance(c).enqueueUniqueWork("${WORK_TAG}_$targetMs", ExistingWorkPolicy.REPLACE, work)   // zapas: przeżywa restart, gdy alarm zginie
        }
    }

    /** Dzisiejszy poranek zapisany? Czytamy bazę wprost (odpalenie może nastąpić w zimno uruchomionym procesie, zanim repozytoria się wczytają). */
    private suspend fun savedToday(app: BioOsApp, today: String): Boolean {
        val dao = app.database.bioDao()
        val rec = dao.getMorningReadiness(today)?.let { MorningRecord(it.dayKey, it.timestampMs, sleepHours = it.sleepHours, readiness = it.readiness) }
        val weights = dao.getWeights().map { WeightEntry(it.dayKey, it.weightKg) }
        return MorningStatus.of(today, rec, weights).saved
    }

    /** Odpalenie (alarm albo zapas): decyzja z aktualnych danych; zawsze planuje kolejny dzień. */
    suspend fun onFire(app: BioOsApp, source: String) {
        val c: Context = app
        val s = settings(c)
        val today = DayKeys.of(System.currentTimeMillis())
        val decision = MorningReminderPlanner.decide(s.enabled, CheckInReminder.notificationsAllowed(c), prefs(c).getString(K_LAST_DAY, null), today, if (s.enabled) savedToday(app, today) else false)
        when (decision) {
            MorningReminderPlanner.Decision.POST ->
                if (post(c)) { prefs(c).edit().putString(K_LAST_DAY, today).apply(); setStatus(c, "$today ${java.time.LocalTime.now().withNano(0)}: powiadomienie pokazane ($source).") }
                else setStatus(c, "$today: nie udało się pokazać powiadomienia ($source).")
            MorningReminderPlanner.Decision.SKIP_SAVED -> setStatus(c, "$today: poranek zapisany — bez przypomnienia.")
            MorningReminderPlanner.Decision.BLOCKED_NO_NOTIFICATIONS -> setStatus(c, "$today: brak zgody na powiadomienia.")
            MorningReminderPlanner.Decision.SKIP_DUPLICATE, MorningReminderPlanner.Decision.SKIP_DISABLED -> Unit
        }
        if (s.enabled) reschedule(c, fromMs = System.currentTimeMillis() + 3_600_000L)
    }

    /** Neutralne powiadomienie: tytuł bez treści, `VISIBILITY_SECRET`, kanał bez wibracji; stuknięcie = trasa `today:checkin`. */
    fun post(c: Context): Boolean = try {
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.deleteNotificationChannel(LEGACY_CHANNEL_ID)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Przypomnienie poranne", NotificationManager.IMPORTANCE_DEFAULT).apply {
                lockscreenVisibility = Notification.VISIBILITY_SECRET; enableVibration(true); vibrationPattern = longArrayOf(0, 150, 100, 150)   // dźwięk domyślny systemu (bez setSound)
            }
        )
        val open = PendingIntent.getActivity(
            c, REQ_OPEN, openIntent(c), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(c, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(MorningReminderPlanner.NOTIFICATION_TITLE)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(open).setAutoCancel(true).build()
        nm.notify(NOTIF_ID, n)
        true
    } catch (e: Exception) {
        BioLog.e("Nie udało się pokazać powiadomienia (poranek): ${e::class.java.simpleName}")
        false
    }

    /** Intent stuknięcia: [MainActivity] z trasą; NEW_TASK + CLEAR_TOP (singleTask) — trasa dociera do `onNewIntent` albo `onCreate` (aplikacja zabita). */
    fun openIntent(c: Context): Intent = Intent(c, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        putExtra(EXTRA_ROUTE, MorningReminderPlanner.ROUTE_ID)
    }
}

class MorningReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val app = context.applicationContext as? BioOsApp ?: return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch { try { MorningReminder.onFire(app, "alarm") } finally { pending.finish() } }
    }
}

/** Zapasowa ścieżka (WorkManager). */
class MorningReminderWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val app = applicationContext as? BioOsApp ?: return Result.success()
        kotlinx.coroutines.runBlocking { MorningReminder.onFire(app, "zadanie zapasowe") }
        return Result.success()
    }
}
