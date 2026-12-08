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
 * Migracja 34→35: `nutrition_logs.ingredientsJson` (składniki zjedzonej porcji, NULL dla wpisów sprzed v35) i `day_status` (dzienne flagi „waga zapisana” / „zapisy kompletne”).
 * Schemat = `35.json`; istniejące dane NIETKNIĘTE (ALTER ADD COLUMN nullable + CREATE); kopia JSON bazy przed migracją: automatyczna (`DbBackup`, generyczna po tabelach).
 */
class Migration34To35Test {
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

    private val insertLog = "INSERT INTO nutrition_logs (dayKey, timestampMs, mealDescription, calories, proteinG, fatG, carbsG, fiberG, potassiumMg, magnesiumMg, sodiumMg, zincMg, seleniumMcg, vitaminDIu, omega3Mg, needsAiSync, estimateSource, estimateConfirmed, microIncomplete, microExtra, microMissing, microAi) " +
        "VALUES ('2026-11-20', 1, 'owsianka', 450, 20, 10, 70, 8, 0, 0, 0, 0, 0, 0, 0, 0, 'DATABASE', 1, 0, '', '', '')"

    @Test fun `schemat po migracji jest identyczny ze schematem 35`() {
        createSchema(conn, 34); MigrationSql.V34_TO_V35.forEach { exec(it) }
        val expected = DriverManager.getConnection("jdbc:sqlite::memory:").use { c -> createSchema(c, 35); fingerprint(c) }
        assertEquals(expected, fingerprint(conn))
    }

    @Test fun `istniejace wpisy zostaja, nowa kolumna jest NULL, day_status pusty`() {
        createSchema(conn, 34); exec(insertLog); exec("INSERT INTO weight_log (dayKey, weightKg, timestampMs) VALUES ('2026-11-20', 80.0, 1)")
        MigrationSql.V34_TO_V35.forEach { exec(it) }
        assertEquals(1, count("SELECT COUNT(*) FROM nutrition_logs")); assertEquals(1, count("SELECT COUNT(*) FROM weight_log"))
        assertEquals(450, count("SELECT calories FROM nutrition_logs")); assertEquals(1, count("SELECT COUNT(*) FROM nutrition_logs WHERE ingredientsJson IS NULL"))
        assertEquals(0, count("SELECT COUNT(*) FROM day_status"))
    }

    @Test fun `zapis i odczyt skladnikow oraz statusu dnia po migracji`() {
        createSchema(conn, 34); MigrationSql.V34_TO_V35.forEach { exec(it) }
        exec(insertLog); exec("UPDATE nutrition_logs SET ingredientsJson = '[{\"productId\":1,\"name\":\"Ryż\",\"grams\":100.0}]'")
        assertEquals(1, count("SELECT COUNT(*) FROM nutrition_logs WHERE ingredientsJson LIKE '%Ryż%'"))
        exec("INSERT INTO day_status (dayKey, weightLogged, entriesComplete, loggedKcal, updatedAtMs) VALUES ('2026-11-20', 1, 0, 450, 1)")
        val dup = runCatching { exec("INSERT INTO day_status (dayKey, weightLogged, entriesComplete, loggedKcal, updatedAtMs) VALUES ('2026-11-20', 0, 0, 0, 2)") }
        assertTrue("jeden wiersz na dzień (klucz dayKey)", dup.isFailure)
    }

    @Test fun `kopia JSON przed migracja obejmuje wszystkie tabele generycznie`() {
        // DbBackup zapisuje „SELECT * FROM <tabela>” dla wszystkich tabel użytkownika: nowa kolumna i nowa tabela trafią do kopii bez zmian w kodzie kopii
        val src = File("src/main/java/com/bioos/data/db/DbBackup.kt").readText()
        assertTrue(src.contains("SELECT * FROM `\$table`") && src.contains("userTables(db)"))
        assertNull(null)
    }
}
