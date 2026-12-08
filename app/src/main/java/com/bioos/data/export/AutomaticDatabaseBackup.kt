package com.bioos.data.export

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.bioos.BioOsApp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.TimeUnit

internal object AutomaticDatabaseBackup {
    const val PREFS = "auto_database_backup"
    const val FLAGS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    internal fun nextDate(now: Instant, zone: ZoneId): LocalDate {
        val local = now.atZone(zone)
        return if (local.toLocalTime() <= java.time.LocalTime.of(4, 0)) local.toLocalDate() else local.toLocalDate().plusDays(1)
    }

    /** Settings changes and exports run on IO and share this lock, including rotation. */
    @Synchronized fun configure(c: Context, folder: Uri?, enabled: Boolean, requestGrant: Boolean = false) {
        val p = prefs(c)
        val oldFolder = p.getString("folder", null)
        val oldJob = p.getString("generation", null)
        if (folder != null && requestGrant) c.contentResolver.takePersistableUriPermission(folder, FLAGS)
        if (enabled) require(c.contentResolver.persistedUriPermissions.any { it.uri == folder && it.isReadPermission && it.isWritePermission })
        require(!enabled || folder != null)
        val generation = if (enabled) UUID.randomUUID().toString() else null
        val date = nextDate(Instant.now(), ZoneId.systemDefault())
        val edit = p.edit().putString("folder", folder?.toString()).putString("generation", generation)
            .putString("due", date.toString()).remove("error")
        if (requestGrant && folder != null) {
            val root = android.provider.DocumentsContract.buildDocumentUriUsingTree(folder, android.provider.DocumentsContract.getTreeDocumentId(folder))
            val title = c.contentResolver.query(root, arrayOf(android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
            edit.putString("label", title ?: android.provider.DocumentsContract.getTreeDocumentId(folder))
        }
        if (oldFolder != folder?.toString()) edit.remove("last")
        check(edit.commit())
        if (generation != null) enqueue(c, generation, date)
        if (oldJob != null) WorkManager.getInstance(c).cancelAllWorkByTag(oldJob)
        if (oldFolder != null && oldFolder != folder?.toString()) {
            runCatching { c.contentResolver.releasePersistableUriPermission(Uri.parse(oldFolder), FLAGS) }
        }
    }

    private fun enqueue(c: Context, generation: String, date: LocalDate) {
        val due = date.atTime(4, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val data = Data.Builder().putString("generation", generation).putString("due", date.toString()).build()
        val constraints = Constraints.Builder().setRequiresCharging(true).setRequiresDeviceIdle(true).build()
        val job = OneTimeWorkRequest.Builder(AutomaticDatabaseBackupWorker::class.java)
            .setInputData(data).setConstraints(constraints).addTag(generation)
            .setInitialDelay((due - System.currentTimeMillis()).coerceAtLeast(0), TimeUnit.MILLISECONDS).build()
        WorkManager.getInstance(c).enqueueUniqueWork("auto-db-$generation-$date", ExistingWorkPolicy.KEEP, job).result.get()
    }

    @Synchronized fun resume(c: Context) {
        val p = prefs(c)
        val generation = p.getString("generation", null) ?: return
        enqueue(c, generation, LocalDate.parse(p.getString("due", null)))
    }

    @Synchronized fun run(app: BioOsApp, generation: String?, due: String?, now: Instant = Instant.now(), stopped: () -> Boolean): Boolean {
        val p = prefs(app)
        if (generation == null || p.getString("generation", null) != generation) return true
        if (due != p.getString("due", null)) { resume(app); return true }
        val zone = ZoneId.systemDefault()
        val today = now.atZone(zone).toLocalDate()
        val earliest = LocalDate.parse(due).atTime(4, 0).atZone(zone).toInstant()
        if (now < earliest || now.atZone(zone).hour < 4) return false
        try {
            val folder = Uri.parse(requireNotNull(p.getString("folder", null)))
            val copies = RotatingDatabaseCopies(app, folder)
            copies.recover()
            val last = copies.newestStamp()
            if (last == 0L || Instant.ofEpochMilli(last).atZone(zone).toLocalDate() < today) {
                copies.write(now.toEpochMilli(), stopped)
            }
            copies.rotate()
            val next = today.plusDays(1)
            // Queue tomorrow before acknowledging today, so process death cannot break the chain.
            enqueue(app, generation, next)
            check(p.edit().putString("due", next.toString()).putLong("last", copies.newestStamp()).remove("error").commit())
            return true
        } catch (e: Exception) {
            if (!stopped()) p.edit().putString("error", if (e is SecurityException)
                "Utracono dostęp do folderu. Wybierz go ponownie." else
                "Nie ukończono kopii lub rotacji. Sprawdź folder i wolne miejsce. Próba zostanie ponowiona.").apply()
            return false
        }
    }
}

class AutomaticDatabaseBackupWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val ok = AutomaticDatabaseBackup.run(applicationContext as BioOsApp, inputData.getString("generation"),
            inputData.getString("due")) { isStopped }
        return if (ok) Result.success() else Result.retry()
    }
}
