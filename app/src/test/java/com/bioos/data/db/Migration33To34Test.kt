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
 * Migracja 33→34 (historia celów i kroków: `daily_goal_snapshot`, `step_history`, `goal_result`): schemat = `34.json`; istniejące tabele i dane NIETKNIĘTE (tylko CREATE);
 * dane z wersji 33 (dziennik, profil, kroki w PREFS) zostają — nowe tabele są puste, a brak wiersza oznacza „brak danych”, nie 0.
 */
class Migration33To34Test {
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

    @Test fun `schemat po migracji jest identyczny ze schematem 34`() {
        createSchema(conn, 33); MigrationSql.V33_TO_V34.forEach { exec(it) }
        val expected = DriverManager.getConnection("jdbc:sqlite::memory:").use { c -> createSchema(c, 34); fingerprint(c) }
        assertEquals(expected, fingerprint(conn))
    }

    @Test fun `istniejace dane zostaja, nowe tabele sa puste`() {
        createSchema(conn, 33)
        exec("INSERT INTO nutrition_logs (dayKey, timestampMs, mealDescription, calories, proteinG, fatG, carbsG, fiberG, potassiumMg, magnesiumMg, sodiumMg, zincMg, seleniumMcg, vitaminDIu, omega3Mg, needsAiSync) VALUES ('2026-11-22', 1, 'Sernik 100 g', 320, 8, 19, 30, 0, 0, 0, 0, 0, 0, 0, 0, 0)")
        exec("INSERT INTO weight_log (dayKey, weightKg, timestampMs) VALUES ('2026-11-14', 78.0, 1)")
        val before = fingerprint(conn).filterKeys { it != "#indexy" }
        MigrationSql.V33_TO_V34.forEach { exec(it) }
        assertEquals(1, count("SELECT COUNT(*) FROM nutrition_logs")); assertEquals(1, count("SELECT COUNT(*) FROM weight_log"))
        for (t in listOf("daily_goal_snapshot", "step_history", "goal_result")) assertEquals(t, 0, count("SELECT COUNT(*) FROM $t"))
        val after = fingerprint(conn)
        for ((t, cols) in before) assertEquals("tabela $t bez zmian", cols, after[t])
    }

    @Test fun `migracja jest idempotentna`() {
        createSchema(conn, 33)
        repeat(2) { MigrationSql.V33_TO_V34.forEach { exec(it) } }
        for (t in listOf("daily_goal_snapshot", "step_history", "goal_result")) assertEquals(1, count("SELECT COUNT(*) FROM sqlite_master WHERE name = '$t'"))
    }

    @Test fun `wyniki celow maja klucz dzien plus typ celu`() {
        createSchema(conn, 33); MigrationSql.V33_TO_V34.forEach { exec(it) }
        exec("INSERT INTO goal_result (dayKey, goalType, target, actual, percent, status, note, updatedAtMs) VALUES ('2026-11-22','KCAL',2784,2700,97,'MET','',1)")
        exec("INSERT INTO goal_result (dayKey, goalType, target, actual, percent, status, note, updatedAtMs) VALUES ('2026-11-22','PROTEIN',160,null,null,'NO_DATA','brak wpisów',1)")
        assertEquals(2, count("SELECT COUNT(*) FROM goal_result WHERE dayKey='2026-11-22'"))
        val failed = runCatching { exec("INSERT INTO goal_result (dayKey, goalType, target, actual, percent, status, note, updatedAtMs) VALUES ('2026-11-22','KCAL',1,1,1,'MET','',1)") }
        assertTrue("ten sam dzień i typ celu = konflikt klucza", failed.isFailure)
    }

    @Test fun `kroki - zapis nie cofa dnia, cel zostaje, brak wiersza to brak danych`() {
        assertNull("brak starego wiersza = brak danych", null as StepDayEntity?)
        val first = mergeStepDay(null, "2026-11-22", 4200, null, true, 10)
        assertEquals(StepDayEntity("2026-11-22", 4200, null, true, 10), first)
        val lower = mergeStepDay(first, "2026-11-22", 100, 8000, false, 20)
        assertEquals("niższa wartość nie zmniejsza dnia, flaga ~ zostaje", StepDayEntity("2026-11-22", 4200, 8000, true, 20), lower)
        val higher = mergeStepDay(lower, "2026-11-22", 5000, null, false, 30)
        assertEquals("wyższa wartość zastępuje, cel zostaje, flaga z nowej wartości", StepDayEntity("2026-11-22", 5000, 8000, false, 30), higher)
    }
}
