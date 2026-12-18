package com.bioos.reminder

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.bioos.MainActivity
import com.bioos.core.log.BioLog
import com.bioos.domain.nutrition.DayKeys
import com.bioos.domain.reminder.ReminderPlanner
import java.util.concurrent.TimeUnit

/**
 * Przypomnienie „Czas na pomiary — 3 minuty” w niedzielę o 08:00.
 *
 * Dwie niezależne ścieżki, bo producenci (vivo/Funtouch) agresywnie ubijają zadania w tle:
 *  1. AlarmManager — alarm dokładny (setExactAndAllowWhileIdle), gdy użytkownik dał zgodę „Alarmy i przypomnienia”;
 *     bez zgody — alarm niedokładny (setAndAllowWhileIdle), który system może opóźnić;
 *  2. WorkManager — zadanie zapasowe z opóźnieniem do tego samego terminu (przeżywa restart, gdy alarm zginie).
 * Odpalenie którejkolwiek ścieżki pokazuje powiadomienie RAZ (dedup po dniu) i planuje kolejną niedzielę.
 */
object CheckInReminder {
    private const val PREFS = "checkin_reminder"
    private const val K_ENABLED = "enabled"
    private const val K_LAST_NOTIFIED_DAY = "lastNotifiedDay"
    private const val K_NEXT_AT = "nextAtMs"
    private const val K_MODE = "mode"
    private const val K_LAST_STATUS = "lastStatus"
    private const val K_TEST_AT = "testAtMs"
    private const val K_TEST_FIRED = "testFiredAtMs"
    private const val K_TEST_MODE = "testMode"
    private const val REQ_TEST = 2103
    const val ACTION_TEST = "com.bioos.action.REMINDER_TEST_ALARM"

    const val CHANNEL_ID = "checkin_reminder"
    private const val NOTIF_ID = 2101
    private const val REQ_ALARM = 2102
    private const val WORK_TAG = "checkin_reminder_work"

    enum class Mode { EXACT, INEXACT, NONE }

    data class Status(val enabled: Boolean, val nextAtMs: Long?, val mode: Mode, val lastStatus: String?)

    sealed interface ScheduleResult {
        data class Scheduled(val atMs: Long, val mode: Mode, val warning: String?) : ScheduleResult
        data class Failed(val message: String) : ScheduleResult
    }

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Powiadamia o każdej zmianie zapisanego stanu (np. odpaleniu alarmu przez odbiornik). Zwraca funkcję wyrejestrowania. */
    fun observe(context: Context, onChange: () -> Unit): () -> Unit {
        val p = prefs(context)
        val l = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> onChange() }
        p.registerOnSharedPreferenceChangeListener(l)
        return { p.unregisterOnSharedPreferenceChangeListener(l) }
    }

    fun status(context: Context): Status {
        val p = prefs(context)
        return Status(
            enabled = p.getBoolean(K_ENABLED, false),
            nextAtMs = p.getLong(K_NEXT_AT, 0L).takeIf { it > 0 },
            mode = runCatching { Mode.valueOf(p.getString(K_MODE, Mode.NONE.name)!!) }.getOrDefault(Mode.NONE),
            lastStatus = p.getString(K_LAST_STATUS, null)
        )
    }

    // ---------- testowy alarm (prawdziwy AlarmManager, bez WorkManagera) ----------

    fun testState(context: Context, nowMs: Long = System.currentTimeMillis()): ReminderPlanner.TestState {
        val p = prefs(context)
        return ReminderPlanner.testState(
            p.getLong(K_TEST_AT, 0L).takeIf { it > 0 }, p.getLong(K_TEST_FIRED, 0L).takeIf { it > 0 }, nowMs
        )
    }

    /** Tryb alarmu użyty w ostatnim teście (dokładny/niedokładny) — tak samo jak w prawdziwym przypomnieniu. */
    fun testMode(context: Context): Mode = runCatching { Mode.valueOf(prefs(context).getString(K_TEST_MODE, Mode.NONE.name)!!) }.getOrDefault(Mode.NONE)

    private fun testIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context, REQ_TEST, Intent(context, CheckInReminderReceiver::class.java).setAction(ACTION_TEST),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    /** Ustawia alarm za 2 minuty. Wynik (czy i kiedy przyszedł) trafia do „Ostatniego zdarzenia”. */
    fun scheduleTest(context: Context, nowMs: Long = System.currentTimeMillis()): ScheduleResult {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return ScheduleResult.Failed("Brak usługi alarmów w systemie.")
        val at = ReminderPlanner.testAlarmAt(nowMs)
        val pi = testIntent(context)
        var mode = Mode.EXACT
        var warning: String? = null
        try {
            if (canScheduleExact(context)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
                mode = Mode.INEXACT
                warning = "Brak zgody na dokładne alarmy — test używa alarmu niedokładnego (może przyjść z opóźnieniem)."
            }
        } catch (e: Exception) {
            BioLog.e("Ustawienie testowego alarmu nie powiodło się", e)
            return ScheduleResult.Failed("Nie udało się ustawić alarmu testowego: ${e.message ?: e::class.java.simpleName}")
        }
        prefs(context).edit().putLong(K_TEST_AT, at).remove(K_TEST_FIRED).putString(K_TEST_MODE, mode.name).apply()
        val atLocal = java.time.Instant.ofEpochMilli(at).atZone(java.time.ZoneId.systemDefault()).toLocalTime().withNano(0)
        setStatus(context, "Test alarmu ustawiony na $atLocal (${if (mode == Mode.EXACT) "alarm dokładny" else "alarm niedokładny"}) — czekam.")
        return ScheduleResult.Scheduled(at, mode, warning)
    }

    /** Odpalenie testu: zapisuje chwilę, opóźnienie i wynik pokazania powiadomienia. */
    fun onTestFire(context: Context, nowMs: Long = System.currentTimeMillis()) {
        val p = prefs(context)
        val at = p.getLong(K_TEST_AT, 0L)
        p.edit().putLong(K_TEST_FIRED, nowMs).apply()
        val delaySec = if (at > 0) ((nowMs - at) / 1000L).coerceAtLeast(0) else 0
        val shown = notificationsAllowed(context) && postNotification(context)
        val time = java.time.LocalTime.now().withNano(0)
        setStatus(
            context,
            "Test alarmu zadziałał o $time" + (if (delaySec > 0) " (opóźnienie $delaySec s)" else " (punktualnie)") + ". " +
                if (shown) "Powiadomienie pokazane." else "Powiadomienie NIE zostało pokazane — sprawdź zgodę na powiadomienia."
        )
    }

    // ---------- uprawnienia ----------

    fun notificationsAllowed(context: Context): Boolean {
        val runtimeOk = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        return runtimeOk && NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun canScheduleExact(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
        return am.canScheduleExactAlarms()
    }

    // ---------- planowanie ----------

    /** Włącza i planuje najbliższą niedzielę 08:00. Zwraca jawny wynik (tryb alarmu i ewentualne ostrzeżenie). */
    fun enable(context: Context, nowMs: Long = System.currentTimeMillis()): ScheduleResult {
        prefs(context).edit().putBoolean(K_ENABLED, true).apply()
        return scheduleNext(context, ReminderPlanner.nextFireMs(nowMs))
    }

    fun disable(context: Context) {
        cancelAlarm(context)
        runCatching { WorkManager.getInstance(context).cancelAllWorkByTag(WORK_TAG) }
            .onFailure { BioLog.e("Anulowanie zadania przypomnienia nie powiodło się", it) }
        prefs(context).edit().putBoolean(K_ENABLED, false).remove(K_NEXT_AT).putString(K_MODE, Mode.NONE.name).apply()
    }

    /** Po restarcie telefonu, aktualizacji aplikacji, zmianie strefy/czasu lub zgody na alarmy dokładne. */
    fun rescheduleIfEnabled(context: Context, nowMs: Long = System.currentTimeMillis()) {
        if (!prefs(context).getBoolean(K_ENABLED, false)) return
        val r = scheduleNext(context, ReminderPlanner.nextFireMs(nowMs))
        if (r is ScheduleResult.Failed) setStatus(context, "Nie udało się ponownie ustawić przypomnienia: ${r.message}")
    }

    private fun alarmIntent(context: Context): PendingIntent =
        PendingIntent.getBroadcast(
            context, REQ_ALARM, Intent(context, CheckInReminderReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun cancelAlarm(context: Context) {
        (context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager)?.cancel(alarmIntent(context))
    }

    private fun scheduleNext(context: Context, atMs: Long): ScheduleResult {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            ?: return ScheduleResult.Failed("Brak usługi alarmów w systemie.")
        val pi = alarmIntent(context)
        var warning: String? = null
        var mode = Mode.EXACT
        try {
            if (canScheduleExact(context)) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi)
                mode = Mode.INEXACT
                warning = "Brak zgody na dokładne alarmy — przypomnienie może przyjść z opóźnieniem. Zezwól w ustawieniach „Alarmy i przypomnienia”."
            }
        } catch (e: SecurityException) {
            // zgoda cofnięta między sprawdzeniem a ustawieniem — nie wolno tego połknąć
            BioLog.e("Alarm dokładny odrzucony przez system", e)
            try {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi)
                mode = Mode.INEXACT
                warning = "System odrzucił alarm dokładny — ustawiono niedokładny (możliwe opóźnienie)."
            } catch (e2: Exception) {
                BioLog.e("Alarm niedokładny też odrzucony", e2)
                return ScheduleResult.Failed("System odrzucił alarm: ${e2.message ?: e2::class.java.simpleName}")
            }
        } catch (e: Exception) {
            BioLog.e("Ustawienie alarmu nie powiodło się", e)
            return ScheduleResult.Failed("Nie udało się ustawić alarmu: ${e.message ?: e::class.java.simpleName}")
        }

        // zapas: WorkManager (osobna ścieżka, przeżywa ubicie alarmu przez producenta)
        try {
            val work = OneTimeWorkRequest.Builder(ReminderWorker::class.java)
                .setInitialDelay((atMs - System.currentTimeMillis()).coerceAtLeast(0), TimeUnit.MILLISECONDS)
                .addTag(WORK_TAG).build()
            WorkManager.getInstance(context).enqueueUniqueWork("${WORK_TAG}_$atMs", ExistingWorkPolicy.REPLACE, work)
        } catch (e: Exception) {
            BioLog.e("Zadanie zapasowe WorkManager nie zostało ustawione", e)
            warning = (warning?.plus(" ") ?: "") + "Zadanie zapasowe nie zostało ustawione (${e.message ?: e::class.java.simpleName})."
        }

        prefs(context).edit().putLong(K_NEXT_AT, atMs).putString(K_MODE, mode.name).apply()
        return ScheduleResult.Scheduled(atMs, mode, warning)
    }

    private fun setStatus(context: Context, text: String) = prefs(context).edit().putString(K_LAST_STATUS, text).apply()

    // ---------- odpalenie ----------

    /** Wywoływane przez alarm i zadanie zapasowe. Powiadomienie jest jedno; kolejna niedziela zawsze zaplanowana. */
    fun onFire(context: Context, source: String, nowMs: Long = System.currentTimeMillis()) {
        val p = prefs(context)
        val today = DayKeys.of(nowMs)
        val decision = ReminderPlanner.decide(p.getBoolean(K_ENABLED, false), p.getString(K_LAST_NOTIFIED_DAY, null), today, notificationsAllowed(context))
        when (decision) {
            ReminderPlanner.FireDecision.SKIP_DISABLED -> return
            ReminderPlanner.FireDecision.SKIP_DUPLICATE -> {}
            ReminderPlanner.FireDecision.BLOCKED_NO_NOTIFICATIONS ->
                setStatus(context, "$today: przypomnienie zadziałało ($source), ale powiadomienia dla BioOS są wyłączone w systemie.")
            ReminderPlanner.FireDecision.POST -> {
                if (postNotification(context)) {
                    p.edit().putString(K_LAST_NOTIFIED_DAY, today).apply()
                    setStatus(context, "$today ${java.time.LocalTime.now().withNano(0)}: powiadomienie pokazane ($source).")
                } else setStatus(context, "$today: nie udało się pokazać powiadomienia ($source).")
            }
        }
        val r = scheduleNext(context, ReminderPlanner.nextAfterFire(nowMs))
        if (r is ScheduleResult.Failed) setStatus(context, "Nie udało się zaplanować kolejnego przypomnienia: ${r.message}")
    }

    /** Pokazuje powiadomienie; false = nie udało się (np. brak zgody) — wywołujący zapisuje powód. */
    fun postNotification(context: Context): Boolean {
        return try {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Przypomnienie o pomiarach", NotificationManager.IMPORTANCE_HIGH))
            val open = PendingIntent.getActivity(
                context, 0,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra(MorningReminder.EXTRA_ROUTE, com.bioos.ui.nav.AppRoute.BODY.id)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val n = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_popup_reminder)
                .setContentTitle("Czas na pomiary — 3 minuty")
                .setContentText("Zmierz obwody i zrób zdjęcia (Ciało), potem otwórz Check-in tygodniowy.")
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(open).setAutoCancel(true).build()
            nm.notify(NOTIF_ID, n)
            true
        } catch (e: Exception) {
            BioLog.e("Nie udało się pokazać powiadomienia", e)
            false
        }
    }
}

class CheckInReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == CheckInReminder.ACTION_TEST) CheckInReminder.onTestFire(context)
        else CheckInReminder.onFire(context, "alarm")
    }
}

/** Zapasowa ścieżka przypomnienia (WorkManager). */
class ReminderWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        CheckInReminder.onFire(applicationContext, "zadanie zapasowe")
        return Result.success()
    }
}

/** Alarmy znikają po restarcie i aktualizacji — odtwarzamy je, jeśli przypomnienie jest włączone. */
class ReminderBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        CheckInReminder.rescheduleIfEnabled(context)
        WorkoutReminder.reconcile(context)
        CycleReminder.rescheduleAsync(context) // przypomnienie o spodziewanym początku (tylko gdy włączone i jest prognoza)
        MorningReminder.rescheduleIfEnabled(context) // przypomnienie poranne (tylko gdy włączone; po restarcie, zmianie czasu i strefy)
        com.bioos.sensors.StepAnchorScheduler.ensureScheduled(context)
    }
}
