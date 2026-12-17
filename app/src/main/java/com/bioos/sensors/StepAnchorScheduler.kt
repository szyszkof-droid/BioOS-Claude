package com.bioos.sensors

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequest
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.bioos.core.log.BioLog
import com.bioos.ui.permissions.Perms
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

/**
 * Lekkie, okresowe kotwiczenie licznika kroków w tle (bez serwisu pierwszoplanowego i bez powiadomienia):
 *  - WorkManager co 2 godziny (utrzymuje świeży znacznik czasu w ciągu dnia),
 *  - alarm okienkowy przed północą (23:57) — zamyka dzień tuż przed zmianą daty, żeby kroki wczorajsze nie przelewały się na dziś.
 */
object StepAnchorScheduler {
    private const val PERIODIC_WORK_NAME = "bioos_step_anchor_2h"
    private const val ALARM_REQ_CODE = 44_2357

    fun ensureScheduled(context: Context) {
        val appCtx = context.applicationContext
        if (!Perms.granted(appCtx, Perms.activity())) return
        runCatching {
            val periodic = PeriodicWorkRequest.Builder(StepAnchorWorker::class.java, 2, TimeUnit.HOURS).build()
            WorkManager.getInstance(appCtx).enqueueUniquePeriodicWork(PERIODIC_WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, periodic)
        }
        scheduleNextMidnightAnchor(appCtx)
    }

    internal fun nextMidnightAnchorMs(nowMs: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): Long {
        val now = ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(nowMs), zone)
        var target = now.toLocalDate().atTime(23, 57).atZone(zone)
        if (!target.isAfter(now.plusMinutes(1))) {
            target = target.plusDays(1)
        }
        return target.toInstant().toEpochMilli()
    }

    internal fun scheduleNextMidnightAnchor(context: Context) {
        runCatching {
            val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val pi = PendingIntent.getBroadcast(
                context,
                ALARM_REQ_CODE,
                Intent(context, StepAnchorReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextMidnightAnchorMs(), pi)
        }.onFailure { BioLog.e("Nie udało się zaplanować nocnej kotwicy kroków", it) }
    }
}

class StepAnchorWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        StepCounterManager.captureOneShot(applicationContext)
        StepAnchorScheduler.scheduleNextMidnightAnchor(applicationContext)
        return Result.success()
    }
}

class StepAnchorReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val appCtx = context.applicationContext
        val pending = goAsync()
        Thread({
            try {
                StepCounterManager.captureOneShot(appCtx)
                StepAnchorScheduler.scheduleNextMidnightAnchor(appCtx)
            } finally {
                pending.finish()
            }
        }, "bioos-step-anchor-rx").start()
    }
}
