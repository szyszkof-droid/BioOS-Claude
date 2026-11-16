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

/** Migracja 15→16 (H9/HRV, Dziś): schemat = `16.json`, istniejące dane nietknięte, surowe R-R bezstratnie, jeden zapis poranny na dzień. */
class Migration15To16Test {

    private val schemaDir = File("schemas/com.bioos.data.db.BioDatabase")
    private lateinit var conn: Connection

    @Before fun setUp() { conn = DriverManager.getConnection("jdbc:sqlite::memory:") }
    @After fun tearDown() = conn.close()

    private fun createSchema(c: Connection, version: Int) {
        val entities = JSONObject(File(schemaDir, "$version.json").readText()).getJSONObject("database").getJSONArray("entities")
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
            val idxNames = rows("PRAGMA index_list(`$t`)") { it.getString("name") + "|" + it.getString("origin") + "|" + it.getInt("unique") }
                .filter { it.contains("|c|") }.map { it.substringBefore('|') }.sorted()
            val idx = idxNames.map { n -> "idx $n(" + rows("PRAGMA index_info(`$n`)") { it.getString("name") }.joinToString(",") + ")" }
            cols + idx
        }
    }

    private fun migrate() = MigrationSql.V15_TO_V16.forEach { exec(it) }

    @Test fun `schemat po migracji jest identyczny ze schematem 16`() {
        createSchema(conn, 15)
        migrate()
        val expected = DriverManager.getConnection("jdbc:sqlite::memory:").use { c -> createSchema(c, 16); fingerprint(c) }
        assertEquals(expected, fingerprint(conn))
    }

    @Test fun `istniejace dane przetrwaja migracje, nowe tabele sa puste`() {
        createSchema(conn, 15)
        exec("INSERT INTO body_measurements (dayKey,timestampMs,waistA) VALUES ('2026-03-01',1,84.0)")
        exec("INSERT INTO volume_adjustment (groupName,extraSets,moveFirst,sinceDayKey) VALUES ('BICEPS',2,1,'2026-03-22')")
        migrate()
        assertEquals(listOf(84.0), query("SELECT waistA FROM body_measurements") { it.getDouble(1) })
        assertEquals(listOf("BICEPS"), query("SELECT groupName FROM volume_adjustment") { it.getString(1) })
        assertEquals(0, query("SELECT COUNT(*) FROM hrv_session") { it.getInt(1) }.single())
        assertEquals(0, query("SELECT COUNT(*) FROM morning_readiness") { it.getInt(1) }.single())
    }

    @Test fun `surowe R-R zapisuja sie bezstratnie, takze odrzucony pomiar`() {
        createSchema(conn, 15)
        migrate()
        val raw = (800..1100 step 3).joinToString(",")
        exec("INSERT INTO hrv_session (dayKey,startedAtMs,durationSec,beatCount,validBeatCount,artifactFraction,rmssdMs,restingBpm,accepted,rrRaw) VALUES ('2026-03-22',1,180,101,100,0.01,42.5,55,1,'$raw')")
        exec("INSERT INTO hrv_session (dayKey,startedAtMs,durationSec,beatCount,validBeatCount,artifactFraction,rmssdMs,restingBpm,accepted,rrRaw) VALUES ('2026-03-22',2,60,10,5,0.5,NULL,NULL,0,'1,2,3')")
        val rows = query("SELECT accepted, rmssdMs, rrRaw FROM hrv_session ORDER BY id") { Triple(it.getInt(1), it.getObject(2), it.getString(3)) }
        assertEquals(2, rows.size)
        assertEquals(raw, rows[0].third); assertEquals(1, rows[0].first)
        assertEquals(null, rows[1].second); assertEquals(0, rows[1].first)
    }

    @Test fun `jeden poranny zapis na dzien, a sen i gotowosc moga istniec bez HRV`() {
        createSchema(conn, 15)
        migrate()
        exec("INSERT INTO morning_readiness (dayKey,timestampMs,sleepHours,readiness) VALUES ('2026-03-22',1,7.5,8)")
        assertTrue(runCatching { exec("INSERT INTO morning_readiness (dayKey,timestampMs) VALUES ('2026-03-22',2)") }.exceptionOrNull() is SQLException)
        val r = query("SELECT rmssdMs, sleepHours, readiness FROM morning_readiness") { Triple(it.getObject(1), it.getDouble(2), it.getInt(3)) }.single()
        assertEquals(null, r.first); assertEquals(7.5, r.second, 1e-9); assertEquals(8, r.third)
    }
}
