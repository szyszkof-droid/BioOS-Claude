package com.bioos.data.db

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.sql.SQLException

/** Migracja 12→13 (plan siłowy): schemat identyczny z `13.json`, dane nietknięte, kaskadowe usuwanie planu. */
class Migration12To13Test {

    private val schemaDir = File("schemas/com.bioos.data.db.BioDatabase")
    private lateinit var conn: Connection

    @Before
    fun setUp() {
        conn = DriverManager.getConnection("jdbc:sqlite::memory:")
        conn.createStatement().use { it.execute("PRAGMA foreign_keys = ON") }
    }

    @After
    fun tearDown() = conn.close()

    private fun createSchema(c: Connection, version: Int) {
        val entities = JSONObject(File(schemaDir, "$version.json").readText())
            .getJSONObject("database").getJSONArray("entities")
        for (i in 0 until entities.length()) {
            val e = entities.getJSONObject(i)
            val table = e.getString("tableName")
            c.createStatement().use { it.execute(e.getString("createSql").replace("\${TABLE_NAME}", table)) }
            val indices = e.optJSONArray("indices") ?: continue
            for (j in 0 until indices.length()) {
                c.createStatement().use { it.execute(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table)) }
            }
        }
    }

    private fun exec(sql: String) = conn.createStatement().use { it.execute(sql) }

    private fun <T> query(sql: String, map: (java.sql.ResultSet) -> T): List<T> =
        conn.createStatement().use { st -> st.executeQuery(sql).use { rs -> buildList { while (rs.next()) add(map(rs)) } } }

    private fun fingerprint(c: Connection): Map<String, List<String>> {
        fun rows(sql: String, fmt: (java.sql.ResultSet) -> String): List<String> =
            c.createStatement().use { st -> st.executeQuery(sql).use { rs -> buildList { while (rs.next()) add(fmt(rs)) } } }

        val tables = rows("SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' ORDER BY name") { it.getString(1) }
        return tables.associateWith { t ->
            val cols = rows("PRAGMA table_info(`$t`)") { "col ${it.getString("name")} ${it.getString("type")} notnull=${it.getInt("notnull")} pk=${it.getInt("pk")} dflt=${it.getString("dflt_value")}" }
            val fks = rows("PRAGMA foreign_key_list(`$t`)") { "fk ${it.getString("from")}->${it.getString("table")}.${it.getString("to")} del=${it.getString("on_delete")}" }
            val idxNames = rows("PRAGMA index_list(`$t`)") { it.getString("name") + "|" + it.getString("origin") }
                .filter { it.endsWith("|c") }.map { it.substringBefore('|') }.sorted()
            val idx = idxNames.map { n -> "idx $n(" + rows("PRAGMA index_info(`$n`)") { it.getString("name") }.joinToString(",") + ")" }
            cols + fks + idx
        }
    }

    private fun migrate() = MigrationSql.V12_TO_V13.forEach { exec(it) }

    @Test
    fun `schemat po migracji jest identyczny ze schematem 13`() {
        createSchema(conn, 12)
        migrate()
        val expected = DriverManager.getConnection("jdbc:sqlite::memory:").use { c ->
            createSchema(c, 13)
            fingerprint(c)
        }
        assertEquals(expected, fingerprint(conn))
    }

    @Test
    fun `istniejace dane zostaja, nowe tabele sa puste`() {
        createSchema(conn, 12)
        exec("INSERT INTO workout_sessions (id,type,startedAtMs,endedAtMs,totalDistanceMeters,notes) VALUES (1,'STRENGTH',1000,2000,0.0,'a')")
        exec("INSERT INTO strength_sets (id,sessionId,exerciseName,weightKg,reps,rir,restSecondsBeforeSet,peakBpm,startBpm,hrr60DropBpm,timestampMs,exerciseId) VALUES (1,1,'Przysiad ze sztangą',100.0,5,2,120,150,90,NULL,1500,'squat_bb')")
        migrate()
        assertEquals(1, query("SELECT COUNT(*) FROM strength_sets") { it.getInt(1) }.single())
        assertEquals("squat_bb", query("SELECT exerciseId FROM strength_sets") { it.getString(1) }.single())
        for (t in listOf("training_plan", "plan_day", "plan_item", "training_block")) {
            assertEquals(t, 0, query("SELECT COUNT(*) FROM $t") { it.getInt(1) }.single())
        }
    }

    @Test
    fun `usuniecie planu kaskadowo usuwa dni i pozycje, a klucz obcy pilnuje spojnosci`() {
        createSchema(conn, 12)
        migrate()
        exec("INSERT INTO training_plan (id,createdAtMs,splitType,nextDayIndex,signature) VALUES (1,1,'FULL_BODY',0,'3|GYM||')")
        exec("INSERT INTO plan_day (id,planId,dayIndex,name) VALUES (1,1,0,'Full Body A')")
        exec("INSERT INTO plan_item (dayId,position,exerciseId,groupName) VALUES (1,0,'squat_bb','QUADS')")
        exec("INSERT INTO plan_item (dayId,position,exerciseId,groupName) VALUES (1,1,'bench_bb','CHEST')")
        assertEquals(2, query("SELECT COUNT(*) FROM plan_item") { it.getInt(1) }.single())

        val orphan = runCatching { exec("INSERT INTO plan_item (dayId,position,exerciseId,groupName) VALUES (99,0,'x','CHEST')") }
        assertTrue(orphan.exceptionOrNull() is SQLException) // pozycja bez dnia jest odrzucana

        exec("DELETE FROM training_plan")
        assertEquals(0, query("SELECT COUNT(*) FROM plan_day") { it.getInt(1) }.single())
        assertEquals(0, query("SELECT COUNT(*) FROM plan_item") { it.getInt(1) }.single())
    }

    @Test
    fun `blok treningowy - jeden wiersz, nadpisywany`() {
        createSchema(conn, 12)
        migrate()
        exec("INSERT OR REPLACE INTO training_block (id,startDayKey,accumulationWeeks,deloadStartDayKey) VALUES (1,'2026-03-02',5,NULL)")
        exec("INSERT OR REPLACE INTO training_block (id,startDayKey,accumulationWeeks,deloadStartDayKey) VALUES (1,'2026-03-02',5,'2026-04-06')")
        assertEquals(listOf("2026-04-06"), query("SELECT deloadStartDayKey FROM training_block") { it.getString(1) })
    }
}
