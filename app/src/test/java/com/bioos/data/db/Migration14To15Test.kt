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

/** Migracja 14→15 (Tygodniowa Korekta): schemat = `15.json`, istniejące dane nietknięte, jeden raport na tydzień. */
class Migration14To15Test {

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

    private fun migrate() = MigrationSql.V14_TO_V15.forEach { exec(it) }

    @Test fun `schemat po migracji jest identyczny ze schematem 15`() {
        createSchema(conn, 14)
        migrate()
        val expected = DriverManager.getConnection("jdbc:sqlite::memory:").use { c -> createSchema(c, 15); fingerprint(c) }
        assertEquals(expected, fingerprint(conn))
    }

    @Test fun `istniejace dane przetrwaja migracje`() {
        createSchema(conn, 14)
        exec("INSERT INTO body_measurements (dayKey,timestampMs,waistA) VALUES ('2026-03-01',1,84.0)")
        migrate()
        assertEquals(listOf(84.0), query("SELECT waistA FROM body_measurements") { it.getDouble(1) })
        assertEquals(0, query("SELECT COUNT(*) FROM checkin_report") { it.getInt(1) }.single())
        assertEquals(0, query("SELECT COUNT(*) FROM volume_adjustment") { it.getInt(1) }.single())
    }

    @Test fun `jeden raport na tydzien i jedna korekta na grupe`() {
        createSchema(conn, 14)
        migrate()
        val ins = "INSERT INTO checkin_report (weekKey,dayKey,createdAtMs,goal,verdictKind,verdict,reportJson,decisionsJson) VALUES ('2026-03-16','2026-03-22',1,'MASS','CHANGES','v','{}','[]')"
        exec(ins)
        assertTrue(runCatching { exec(ins) }.exceptionOrNull() is SQLException)
        exec("INSERT INTO volume_adjustment (groupName,extraSets,moveFirst,sinceDayKey) VALUES ('BICEPS',2,1,'2026-03-22')")
        assertTrue(runCatching { exec("INSERT INTO volume_adjustment (groupName,extraSets,moveFirst,sinceDayKey) VALUES ('BICEPS',1,0,'2026-03-23')") }.exceptionOrNull() is SQLException)
    }
}
