package com.bioos.data.db

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.sql.SQLException
import java.time.Instant
import java.time.ZoneId

/** Migracja 13→14 (pełne pomiary ciała): schemat = `14.json`, dane z `body_metrics` skopiowane (nic nie ginie), jeden pomiar na dzień. */
class Migration13To14Test {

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
            val fks = rows("PRAGMA foreign_key_list(`$t`)") { "fk ${it.getString("from")}->${it.getString("table")}.${it.getString("to")} del=${it.getString("on_delete")}" }
            val idxNames = rows("PRAGMA index_list(`$t`)") { it.getString("name") + "|" + it.getString("origin") + "|" + it.getInt("unique") }
                .filter { it.contains("|c|") }.map { it.substringBefore('|') }.sorted()
            val idx = idxNames.map { n -> "idx $n(" + rows("PRAGMA index_info(`$n`)") { it.getString("name") }.joinToString(",") + ")" }
            cols + fks + idx
        }
    }

    private fun migrate() = MigrationSql.V13_TO_V14.forEach { exec(it) }
    private fun localDay(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate().toString()

    private fun insertBody(id: Int, ts: Long, waist: Double, chest: Double, biceps: Double, rhr: Int? = 60, rmssd: Double? = 45.0) =
        exec("INSERT INTO body_metrics (id,timestampMs,weightKg,waistCm,chestCm,bicepsCm,morningRestingBpm,morningRmssdMs) VALUES ($id,$ts,78.0,$waist,$chest,$biceps,${rhr ?: "NULL"},${rmssd ?: "NULL"})")

    @Test fun `schemat po migracji jest identyczny ze schematem 14`() {
        createSchema(conn, 13)
        migrate()
        val expected = DriverManager.getConnection("jdbc:sqlite::memory:").use { c -> createSchema(c, 14); fingerprint(c) }
        assertEquals(expected, fingerprint(conn))
    }

    @Test fun `stare pomiary sa kopiowane - obwody jako odczyt A, tetno i HRV zachowane, body_metrics bez zmian`() {
        createSchema(conn, 13)
        val t1 = Instant.parse("2026-03-01T08:00:00Z").toEpochMilli()
        val t2 = Instant.parse("2026-03-08T08:00:00Z").toEpochMilli()
        insertBody(1, t1, 84.0, 100.0, 35.0)
        insertBody(2, t2, 83.0, 101.0, 35.5, rhr = null, rmssd = null)
        migrate()

        val rows = query("SELECT dayKey, waistA, waistB, chestA, bicepsA, thighA, morningRestingBpm, morningRmssdMs FROM body_measurements ORDER BY dayKey") {
            listOf(it.getString(1), it.getDouble(2), it.getObject(3), it.getDouble(4), it.getDouble(5), it.getObject(6), it.getObject(7), it.getObject(8))
        }
        assertEquals(2, rows.size)
        assertEquals(localDay(t1), rows[0][0]); assertEquals(84.0, rows[0][1]); assertNull(rows[0][2]); assertEquals(100.0, rows[0][3]); assertEquals(35.0, rows[0][4]); assertNull(rows[0][5])
        assertEquals(60, (rows[0][6] as Number).toInt()); assertEquals(45.0, (rows[0][7] as Number).toDouble(), 1e-6)
        assertNull(rows[1][6]); assertNull(rows[1][7])
        assertEquals(2, query("SELECT COUNT(*) FROM body_metrics") { it.getInt(1) }.single()) // archiwum nietknięte
    }

    @Test fun `dwa wpisy tego samego dnia - zostaje pozniejszy (jeden pomiar na dzien)`() {
        createSchema(conn, 13)
        val noon = Instant.parse("2026-03-01T10:00:00Z").toEpochMilli()
        insertBody(1, noon, 84.0, 100.0, 35.0)
        insertBody(2, noon + 3_600_000, 83.0, 101.0, 35.5)
        migrate()
        val r = query("SELECT waistA FROM body_measurements") { it.getDouble(1) }
        assertEquals(listOf(83.0), r)
    }

    @Test fun `unikalny indeks dnia i migracja na pustej bazie`() {
        createSchema(conn, 13)
        migrate()
        assertEquals(0, query("SELECT COUNT(*) FROM body_measurements") { it.getInt(1) }.single())
        exec("INSERT INTO body_measurements (dayKey,timestampMs,waistA) VALUES ('2026-03-01',1,84.0)")
        val dup = runCatching { exec("INSERT INTO body_measurements (dayKey,timestampMs,waistA) VALUES ('2026-03-01',2,83.0)") }
        assertTrue(dup.exceptionOrNull() is SQLException)
        exec("INSERT INTO body_photos (dayKey,timestampMs,angle,fileName) VALUES ('2026-03-01',1,'FRONT','a.jpg')")
        assertEquals(1, query("SELECT COUNT(*) FROM body_photos") { it.getInt(1) }.single())
    }
}
