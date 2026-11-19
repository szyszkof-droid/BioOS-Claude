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
import com.bioos.domain.cycle.CycleReminderPlanner
import com.bioos.domain.nutrition.DayKeys
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/**
 * Przypomnienie o spodziewanym początku (opcja, włączana ręcznie). Ta sama infrastruktura co niedzielne przypomnienie: alarm dokładny
 * (setExactAndAllowWhileIdle, gdy jest zgoda „Alarmy i przypomnienia”) + zapas WorkManager + odtwarzanie po restarcie ([ReminderBootReceiver]).
 * Powiadomienie jest NEUTRALNE: tytuł „Przypomnienie z BioOS”, bez treści i bez szczegółów zdrowotnych, `VISIBILITY_SECRET` (nic na ekranie blokady).
 * Terminu i decyzji pilnuje [CycleReminderPlanner]; do logów nie trafiają żadne daty cyklu.
 */
object CycleReminder {
    private const val PREFS = "cycle_reminder_state"
    private const val K_LAST_FOR = "lastNotifiedFor"
    const val CHANNEL_ID = "cycle_reminder"
    private const val NOTIF_ID = 2201
    private const val REQ_ALARM = 2202
    private const val WORK_TAG = "cycle_reminder_work"
    private const val REQ_TEST = 2203
    private const val K_TEST_AT = "testAtMs"
    private const val K_TEST_FIRED = "testFiredAtMs"
    const val ACTION_TEST = "com.bioos.action.CYCLE_REMINDER_TEST"

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Przelicza przypomnienie z aktualnych danych (po zapisie wpisu/ustawień, restarcie, zmianie czasu i po odpaleniu). */
    fun rescheduleAsync(context: Context, done: () -> Unit = {}) {
        val app = context.applicationContext as? BioOsApp ?: return done()
        CoroutineScope(Dispatchers.IO).launch {
            try { reschedule(app) } catch (e: Exception) { BioLog.e("Przeliczenie przypomnienia (cykl) nie powiodło się: ${e::class.java.simpleName}") } finally { done() }
        }
    }

    private suspend fun reschedule(app: BioOsApp) {
        val repo = app.cycleRepository
        val now = System.currentTimeMillis()
        val at = CycleReminderPlanner.nextFireMs(repo.assessment(), repo.effectiveSettings(), now)
        cancel(app)
        if (at != null) schedule(app, at)
    }

    private fun alarmIntent(c: Context) = PendingIntent.getBroadcast(
        c, REQ_ALARM, Intent(c, CycleReminderReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun cancel(c: Context) {
        (c.getSystemService(Context.ALARM_SERVICE) as? AlarmManager)?.cancel(alarmIntent(c))
        runCatching { WorkManager.getInstance(c).cancelAllWorkByTag(WORK_TAG) }
    }

    private fun schedule(c: Context, atMs: Long) {
        val am = c.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pi = alarmIntent(c)
        try {
            if (CheckInReminder.canScheduleExact(c)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi) // bez zgody na dokładne: alarm niedokładny (możliwe opóźnienie)
        } catch (e: SecurityException) {
            runCatching { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi) }
        } catch (e: Exception) {
            BioLog.e("Ustawienie alarmu (cykl) nie powiodło się: ${e::class.java.simpleName}")
        }
        runCatching {
            val work = OneTimeWorkRequest.Builder(CycleReminderWorker::class.java)
                .setInitialDelay((atMs - System.currentTimeMillis()).coerceAtLeast(0), TimeUnit.MILLISECONDS).addTag(WORK_TAG).build()
            WorkManager.getInstance(c).enqueueUniqueWork("${WORK_TAG}_$atMs", ExistingWorkPolicy.REPLACE, work)
        }
    }

    /** Stan testu: kiedy zaplanowano, kiedy przyszło (0 = jeszcze nie). Bez dat cyklu — to tylko czasy testu. */
    data class TestState(val scheduledAtMs: Long?, val firedAtMs: Long?)
    fun testState(c: Context): TestState = prefs(c).let { p -> TestState(p.getLong(K_TEST_AT, 0L).takeIf { it > 0 }, p.getLong(K_TEST_FIRED, 0L).takeIf { it > 0 }) }

    /** „Przypomnienie testowe za 2 minuty”: prawdziwy alarm AlarmManager (tak samo jak właściwe przypomnienie, ten sam kanał i neutralne powiadomienie), do sprawdzenia na vivo. @return czas odpalenia albo null przy błędzie. */
    fun scheduleTest(c: Context, nowMs: Long = System.currentTimeMillis()): Long? {
        val am = c.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return null
        val at = nowMs + TimeUnit.MINUTES.toMillis(2)
        val pi = PendingIntent.getBroadcast(c, REQ_TEST, Intent(c, CycleReminderReceiver::class.java).setAction(ACTION_TEST), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return try {
            if (CheckInReminder.canScheduleExact(c)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi) else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            prefs(c).edit().putLong(K_TEST_AT, at).putLong(K_TEST_FIRED, 0L).apply()
            at
        } catch (e: Exception) { BioLog.e("Test przypomnienia (cykl): ${e::class.java.simpleName}"); null }
    }

    /** Odpalenie testu: neutralne powiadomienie (jeśli zgoda na powiadomienia jest) i zapis czasu — bez żadnych danych cyklu. */
    fun onTestFire(c: Context) {
        if (CheckInReminder.notificationsAllowed(c)) post(c)
        prefs(c).edit().putLong(K_TEST_FIRED, System.currentTimeMillis()).apply()
    }

    /** Odpalenie (alarm albo zapas): decyzja z aktualnych danych — status bez prognozy = brak powiadomienia. */
    suspend fun onFire(app: BioOsApp) {
        val repo = app.cycleRepository
        val today = DayKeys.of(System.currentTimeMillis())
        val a = repo.assessment(today)
        val p = prefs(app)
        val d = CycleReminderPlanner.decide(a, repo.effectiveSettings(), p.getString(K_LAST_FOR, null), today, CheckInReminder.notificationsAllowed(app))
        if (d == CycleReminderPlanner.FireDecision.POST && post(app)) p.edit().putString(K_LAST_FOR, a.forecast!!.expectedStartDayKey).apply()
        reschedule(app)
    }

    private fun post(c: Context): Boolean = try {
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Przypomnienia BioOS", NotificationManager.IMPORTANCE_DEFAULT).apply { lockscreenVisibility = Notification.VISIBILITY_SECRET }
        )
        val open = PendingIntent.getActivity(
            c, 0, Intent(c, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(c, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(CycleReminderPlanner.NOTIFICATION_TITLE) // bez treści i bez szczegółów zdrowotnych
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setContentIntent(open).setAutoCancel(true).build()
        nm.notify(NOTIF_ID, n)
        true
    } catch (e: Exception) {
        BioLog.e("Nie udało się pokazać powiadomienia (cykl): ${e::class.java.simpleName}")
        false
    }
}

class CycleReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == CycleReminder.ACTION_TEST) { CycleReminder.onTestFire(context.applicationContext); return }
        val app = context.applicationContext as? BioOsApp ?: return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch { try { CycleReminder.onFire(app) } finally { pending.finish() } }
    }
}

/** Zapasowa ścieżka (WorkManager). */
class CycleReminderWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val app = applicationContext as? BioOsApp ?: return Result.success()
        kotlinx.coroutines.runBlocking { CycleReminder.onFire(app) }
        return Result.success()
    }
}
