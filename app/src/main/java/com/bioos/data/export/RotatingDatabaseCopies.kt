package com.bioos.data.export

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME
import android.util.Base64
import com.bioos.BioOsApp
import com.bioos.data.db.DatabaseSnapshot
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

/** Per-folder ledger. A file is eligible for rotation only while its name and contents still match. */
internal class RotatingDatabaseCopies(private val app: BioOsApp, private val folder: Uri) {
    companion object { const val KEEP = 14 }

    private val resolver = app.contentResolver
    private val ledger = app.getSharedPreferences("auto_backup_files", Context.MODE_PRIVATE)
    private val key = folder.toString()
    private val parent = DocumentsContract.buildDocumentUriUsingTree(folder, DocumentsContract.getTreeDocumentId(folder))

    private fun name(uri: Uri): String? =
        (resolver.query(uri, arrayOf(COLUMN_DISPLAY_NAME), null, null, null) ?: throw IOException("Brak dostępu do dokumentu")).use {
            if (it.moveToFirst()) it.getString(0) else null
        }

    private fun digest(stream: InputStream): String {
        val md = MessageDigest.getInstance("SHA-256")
        stream.use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                md.update(buffer, 0, n)
            }
        }
        return Base64.encodeToString(md.digest(), Base64.NO_WRAP)
    }

    private fun readDigest(uri: Uri) = digest(resolver.openInputStream(uri) ?: throw IOException("Brak odczytu kopii"))
    private fun entries() = JSONArray(ledger.getString(key, "[]"))
    private val pendingKey = "pending:$key"

    fun recover() {
        val value = ledger.getString(pendingKey, null) ?: return
        val item = JSONObject(value)
        val uri = Uri.parse(item.getString("uri"))
        val complete = try { name(uri) == item.getString("name") && readDigest(uri) == item.getString("sha256") }
            catch (_: java.io.FileNotFoundException) { false }
        val edit = ledger.edit().remove(pendingKey)
        if (complete) edit.putString(key, entries().put(item).toString())
        check(edit.commit())
    }

    fun newestStamp(): Long = entries().let { if (it.length() == 0) 0 else it.getJSONObject(it.length() - 1).getLong("at") }

    fun write(at: Long, stopped: () -> Boolean) {
        val stamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(at))
        val filename = "GPT-BioOS-auto-$stamp-${UUID.randomUUID()}.sqlite"
        val local = File.createTempFile("auto-copy-", ".sqlite", app.cacheDir)
        try {
            DatabaseSnapshot.create(app.database, local, app.cycleRepository.settings.value.includeInBackup)
            check(!stopped())
            val fingerprint = digest(local.inputStream())
            val uri = DocumentsContract.createDocument(resolver, parent, DatabaseFormat.SQLITE.mime, filename)
                ?: throw IOException("Brak zapisu w folderze")
            val item = JSONObject().put("uri", uri.toString()).put("name", name(uri) ?: filename).put("at", at).put("sha256", fingerprint)
            try {
                check(ledger.edit().putString(pendingKey, item.toString()).commit())
                val sink = resolver.openOutputStream(uri, "wt") ?: throw IOException("Brak zapisu kopii")
                sink.use { out -> local.inputStream().use { check(it.copyTo(out) == local.length()) } }
                check(readDigest(uri) == fingerprint && !stopped())
                check(ledger.edit().putString(key, entries().put(item).toString()).remove(pendingKey).commit())
            } catch (e: Exception) {
                if (runCatching { removeIfUnchanged(item, verifyContents = false) }.isSuccess) ledger.edit().remove(pendingKey).commit()
                throw e
            }
        } finally { local.delete() }
    }

    fun rotate() {
        val files = entries()
        while (files.length() > KEEP) {
            removeIfUnchanged(files.getJSONObject(0), verifyContents = true)
            files.remove(0)
            check(ledger.edit().putString(key, files.toString()).commit())
        }
    }

    private fun removeIfUnchanged(item: JSONObject, verifyContents: Boolean) {
        val uri = Uri.parse(item.getString("uri"))
        try {
            if (name(uri) != item.getString("name")) return
            if (verifyContents && readDigest(uri) != item.getString("sha256")) return
            check(DocumentsContract.deleteDocument(resolver, uri))
        } catch (_: java.io.FileNotFoundException) {
            // The user already removed or moved this file.
        }
    }
}
