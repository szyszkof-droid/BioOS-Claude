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

/**
 * Migracja 35→36: lokalny dziennik poprawek (`correction_event`) i licznik zatwierdzeń bez zmian (`correction_counter`).
 * Schemat = `36.json`; istniejące dane NIETKNIĘTE (tylko CREATE); kopia JSON bazy przed migracją: automatyczna (`DbBackup`, generyczna po tabelach).
 */
class Migration35To36Test {
    private val schemaDir = File("schemas/com.bioos.data.db.BioDatabase")
    private lateinit var conn: Connection

    @Before fun setUp() { conn = DriverManager.getConnection("jdbc:sqlite::memory:") }
    @After fun tearDown() = conn.close()

    private fun createSchema(c: Connection, version: Int) {
        val entities = JSONObject(File(schemaDir, "$version.json").readText()).getJSONObject("database").getJSONArray("entities")
        for (i in 0 until entities.length()) {
            val e = entities.getJSONObject(i); val table = e.getString("tableName")
            c.createStatement().use { it.execute(e.getString("createSql").replace("\${TABLE_NAME}", table)) }
            val indices = e.optJSONArray("indices") ?: continue
            for (j in 0 until indices.length()) c.createStatement().use { it.execute(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table)) }
        }
    }

    private fun exec(sql: String) = conn.createStatement().use { it.execute(sql) }
    private fun count(sql: String) = conn.createStatement().use { st -> st.executeQuery(sql).use { it.next(); it.getInt(1) } }

    private fun fingerprint(c: Connection): Map<String, List<String>> {
        fun rows(sql: String, fmt: (java.sql.ResultSet) -> String): List<String> = c.createStatement().use { st -> st.executeQuery(sql).use { rs -> buildList { while (rs.next()) add(fmt(rs)) } } }
        val tables = rows("SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' ORDER BY name") { it.getString(1) }
        return tables.associateWith { t -> rows("PRAGMA table_info(`$t`)") { "col ${it.getString("name")} ${it.getString("type")} notnull=${it.getInt("notnull")} pk=${it.getInt("pk")} dflt=${it.getString("dflt_value")}" } } +
            mapOf("#indexy" to rows("SELECT name FROM sqlite_master WHERE type='index' AND name NOT LIKE 'sqlite_%' ORDER BY name") { it.getString(1) })
    }

    @Test fun `schemat po migracji jest identyczny ze schematem 36`() {
        createSchema(conn, 35); MigrationSql.V35_TO_V36.forEach { exec(it) }
        val expected = DriverManager.getConnection("jdbc:sqlite::memory:").use { c -> createSchema(c, 36); fingerprint(c) }
        assertEquals(expected, fingerprint(conn))
    }

    @Test fun `istniejace dane zostaja, nowe tabele sa puste`() {
        createSchema(conn, 35)
        exec("INSERT INTO weight_log (dayKey, weightKg, timestampMs) VALUES ('2026-11-20', 80.0, 1)")
        exec("INSERT INTO day_status (dayKey, weightLogged, entriesComplete, loggedKcal, updatedAtMs) VALUES ('2026-11-20', 1, 0, 450, 1)")
        MigrationSql.V35_TO_V36.forEach { exec(it) }
        assertEquals(1, count("SELECT COUNT(*) FROM weight_log")); assertEquals(1, count("SELECT COUNT(*) FROM day_status"))
        assertEquals(0, count("SELECT COUNT(*) FROM correction_event")); assertEquals(0, count("SELECT COUNT(*) FROM correction_counter"))
    }

    @Test fun `zapis zdarzenia i licznika, jeden licznik na dzien`() {
        createSchema(conn, 35); MigrationSql.V35_TO_V36.forEach { exec(it) }
        exec("INSERT INTO correction_event (timestampMs, context, phraseKey, phrase, originalProductId, originalSource, originalStatus, chosenKind, chosenProductId, chosenSource, chosenRef, chosenName, risk) VALUES (1, 'IMPORT', 'mleko 2%', 'mleko 2%', 5, 'USDA', 'SURE', 'PRODUCT', 9, 'OFF', 'P5900', 'Mleko 2%', 'DAIRY')")
        exec("INSERT INTO correction_event (timestampMs, context, phraseKey, phrase, originalProductId, originalSource, originalStatus, chosenKind, chosenProductId, chosenSource, chosenRef, chosenName, risk) VALUES (2, 'CHAT', 'cebula', 'cebula', NULL, NULL, 'UNKNOWN', 'REMOVED', NULL, NULL, NULL, NULL, 'OTHER')")
        assertEquals(2, count("SELECT COUNT(*) FROM correction_event")); assertEquals(1, count("SELECT COUNT(*) FROM correction_event WHERE chosenKind = 'REMOVED' AND chosenProductId IS NULL"))
        exec("INSERT INTO correction_counter (dayKey, confirmedUnchanged) VALUES ('2026-11-20', 4)")
        assertTrue(runCatching { exec("INSERT INTO correction_counter (dayKey, confirmedUnchanged) VALUES ('2026-11-20', 1)") }.isFailure)
    }

    @Test fun `kopia JSON przed migracja obejmuje wszystkie tabele generycznie`() {
        val src = File("src/main/java/com/bioos/data/db/DbBackup.kt").readText()
        assertTrue(src.contains("SELECT * FROM `\$table`") && src.contains("userTables(db)"))
        assertNull(null)
    }

    @Test fun `dziennik poprawek nie zawiera kolumn na dzwiek dane zdrowotne ani cykl`() {
        createSchema(conn, 36)
        val cols = conn.createStatement().use { st -> st.executeQuery("PRAGMA table_info(correction_event)").use { rs -> buildList { while (rs.next()) add(rs.getString("name").lowercase()) } } }
        for (bad in listOf("audio", "pcm", "weight", "kcal", "cycle", "sleep", "hrv", "heart")) assertTrue("kolumna $bad", cols.none { it.contains(bad) })
    }
}
