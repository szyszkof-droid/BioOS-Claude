package com.bioos.audit

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.database.DatabaseUtils
import android.database.sqlite.SQLiteDatabase
import com.bioos.data.db.BIO_DB_NAME
import com.bioos.data.db.BIO_DB_VERSION
import com.bioos.data.db.DatabaseRestore
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Model the disk states on either side of the final atomic rename. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class RestoreJournalTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val name = "jr-" + UUID.randomUUID().toString().take(6)
    private val root by lazy { File(app.cacheDir, name).also { check(it.mkdir()) } }
    private val dir by lazy { File(root, "bioos_restore").also { check(it.mkdir()) } }
    private val prefs by lazy { app.getSharedPreferences(name, Context.MODE_PRIVATE) }
    private val reject = AtomicBoolean(false)
    private val context = object : ContextWrapper(app) {
        override fun getDatabasePath(name: String): File = File(root, name)
        override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences {
            require(name == "bioos_restore")
            return object : SharedPreferences by prefs {
                override fun edit(): SharedPreferences.Editor {
                    val writer = prefs.edit()
                    return object : SharedPreferences.Editor by writer {
                        override fun putString(k: String?, v: String?) = apply { writer.putString(k,v) }
                        override fun putBoolean(k: String?, v: Boolean) = apply { writer.putBoolean(k,v) }
                        override fun remove(k: String?) = apply { writer.remove(k) }
                        override fun commit(): Boolean = writer.commit() && !reject.getAndSet(false)
                    }
                }
            }
        }
    }
    private val live by lazy { context.getDatabasePath(BIO_DB_NAME) }
    private val incoming by lazy { File(dir,"src-" + UUID.randomUUID().toString().take(6)) }
    private val safety get() = File(dir,requireNotNull(prefs.getString("safety",null)))

    private fun make(file: File, id: Int) {
        SQLiteDatabase.openOrCreateDatabase(file,null).use {
            it.disableWriteAheadLogging()
            it.version = BIO_DB_VERSION
            it.execSQL("CREATE TABLE sample (n INTEGER PRIMARY KEY)")
            it.execSQL("INSERT INTO sample VALUES (?)", arrayOf(id))
        }
    }
    private fun value(file: File) = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use {
        DatabaseUtils.longForQuery(it,"SELECT n FROM sample",null)
    }

    @Before fun init() {
        make(live,41)
        make(incoming,97)
    }
    @After fun close() {
        app.deleteSharedPreferences(name)
        check(root.canonicalFile.parentFile == app.cacheDir.canonicalFile && root.name == name)
        root.deleteRecursively()
    }
    private fun afterSwap() {
        DatabaseRestore.queue(context, incoming)
        live.copyTo(safety)
        check(incoming.renameTo(live))
        assertEquals(97L,value(live))
    }
    @Test fun resumeAfterSwap() {
        afterSwap()
        val point = safety
        repeat(2) { DatabaseRestore.applyAtStartup(context) }
        assertEquals("restored", DatabaseRestore.result(context))
        assertEquals(97L,value(live))
        assertTrue(DatabaseRestore.hasUndo(context))
        assertEquals(41L,value(point))
        assertEquals(point.name,prefs.getString("undo",null))
        assertFalse(prefs.contains("source"))
    }
    @Test fun undoIsNotReplayed() {
        afterSwap()
        DatabaseRestore.applyAtStartup(context)
        val point = File(dir,requireNotNull(prefs.getString("undo",null)))
        DatabaseRestore.queue(context)
        live.copyTo(safety)
        check(point.renameTo(live))
        repeat(2) { DatabaseRestore.applyAtStartup(context) }
        assertEquals("undone", DatabaseRestore.result(context))
        assertEquals(41L,value(live))
        assertFalse(DatabaseRestore.hasUndo(context))
        assertFalse(prefs.contains("source"))
    }
    @Test fun discardPreview() {
        DatabaseRestore.applyAtStartup(context)
        assertFalse(incoming.exists())
        assertNull(DatabaseRestore.result(context))
        assertFalse(DatabaseRestore.hasUndo(context))
        assertEquals(41L,value(live))
    }
    @Test fun refuseSecondQueue() {
        DatabaseRestore.queue(context,incoming)
        val f = File(dir,"src-" + UUID.randomUUID().toString().take(6))
        make(f,101)
        val before = prefs.all.toMap()
        assertTrue(runCatching { DatabaseRestore.queue(context,f) }.isFailure)
        assertEquals(before,prefs.all)
        assertEquals(41L,value(live))
        assertEquals(97L,value(incoming))
    }
    @Test fun failureLeavesNoPointer() {
        reject.set(true)
        assertTrue(runCatching { DatabaseRestore.queue(context,incoming) }.isFailure)
        assertFalse(reject.get())
        assertFalse(prefs.contains("source"))
        assertFalse(prefs.contains("safety"))
        assertFalse(prefs.contains("reverting"))
        assertEquals(41L,value(live))
    }
    @Test fun failedUndoKeepsSnapshot() {
        afterSwap()
        DatabaseRestore.applyAtStartup(context)
        val old = prefs.all.toMap()
        reject.set(true)
        assertTrue(runCatching { DatabaseRestore.queue(context) }.isFailure)
        assertFalse(reject.get())
        assertEquals(old,prefs.all)
        assertTrue(DatabaseRestore.hasUndo(context))
        assertEquals(97L,value(live))
    }
}
