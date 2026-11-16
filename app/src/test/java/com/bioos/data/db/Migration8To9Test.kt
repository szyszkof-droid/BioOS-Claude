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

/**
 * Test migracji 8→9 na JVM: schemat v8 budowany z `8.json`, migracja z [MigrationSql.V8_TO_V9],
 * wynik porównywany ze schematem `9.json` (to, czego Room oczekuje przy otwarciu bazy).
 */
class Migration8To9Test {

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
            val fks = rows("PRAGMA foreign_key_list(`$t`)") { "fk ${it.getString("from")}->${it.getString("table")}.${it.getString("to")} upd=${it.getString("on_update")} del=${it.getString("on_delete")}" }
            val idxNames = rows("PRAGMA index_list(`$t`)") { it.getString("name") + "|" + it.getString("origin") + "|" + it.getInt("unique") }
                .filter { it.contains("|c|") }.map { it.substringBefore('|') }.sorted()
            val idx = idxNames.map { n -> "idx $n(" + rows("PRAGMA index_info(`$n`)") { it.getString("name") }.joinToString(",") + ")" }
            cols + fks + idx
        }
    }

    private fun migrate() = MigrationSql.V8_TO_V9.forEach { exec(it) }

    @Test
    fun `schemat po migracji jest identyczny ze schematem 9`() {
        createSchema(conn, 8)
        migrate()

        val expected = DriverManager.getConnection("jdbc:sqlite::memory:").use { c ->
            createSchema(c, 9)
            fingerprint(c)
        }
        assertEquals(expected, fingerprint(conn))
    }

    @Test
    fun `migracja nie rusza istniejacych danych`() {
        createSchema(conn, 8)
        exec("INSERT INTO workout_sessions (id,type,startedAtMs,endedAtMs,totalDistanceMeters,notes) VALUES (1,'STRENGTH',1000,2000,0.0,'a')")
        exec("INSERT INTO strength_sets (id,sessionId,exerciseName,weightKg,reps,rir,restSecondsBeforeSet,peakBpm,startBpm,hrr60DropBpm,timestampMs) VALUES (1,1,'Przysiad',100.0,5,2,120,150,90,NULL,1500)")
        exec("INSERT INTO body_metrics (id,timestampMs,weightKg,waistCm,chestCm,bicepsCm,morningRestingBpm,morningRmssdMs) VALUES (1,1,78.0,84.0,100.0,35.0,60,45.0)")
        exec("INSERT INTO nutrition_logs (id,dayKey,timestampMs,mealDescription,calories,proteinG,fatG,carbsG,fiberG,potassiumMg,magnesiumMg,sodiumMg,zincMg,seleniumMcg,vitaminDIu,omega3Mg,needsAiSync) VALUES (1,'2026-11-16',1,'owsianka',400,20,10,60,5,0,0,0,0.0,0,0,0,0)")

        migrate()

        assertEquals(1, query("SELECT COUNT(*) FROM workout_sessions") { it.getInt(1) }.single())
        assertEquals(1, query("SELECT COUNT(*) FROM strength_sets") { it.getInt(1) }.single())
        assertEquals(1, query("SELECT COUNT(*) FROM body_metrics") { it.getInt(1) }.single())
        assertEquals(1, query("SELECT COUNT(*) FROM nutrition_logs") { it.getInt(1) }.single())
        // nowe tabele puste — profil powstaje dopiero w onboardingu
        assertTrue(query("SELECT id FROM user_profile") { it.getInt(1) }.isEmpty())
        assertTrue(query("SELECT id FROM food_exclusions") { it.getInt(1) }.isEmpty())
    }

    @Test
    fun `nowe tabele przyjmuja dane, a duplikat wykluczenia jest odrzucany przez indeks unikalny`() {
        createSchema(conn, 8)
        migrate()

        exec(
            "INSERT INTO user_profile (id,ageYears,heightCm,weightKg,targetWeightKg,goal,paceKgPerWeek,experience,trainingDays," +
                "equipment,injuries,diet,lactoseFree,maxCookMinutes,hrMaxBpm,disclaimerAcceptedAtMs,createdAtMs,updatedAtMs) " +
                "VALUES (1,30,180,80.0,NULL,'MASS',0.25,'INTERMEDIATE',4,'GYM','',  'MEAT',0,30,NULL,1,1,1)"
        )
        exec("INSERT INTO food_exclusions (kind,term) VALUES ('ALLERGY','orzechy')")
        exec("INSERT INTO food_exclusions (kind,term) VALUES ('DISLIKE','orzechy')") // inny rodzaj = OK

        val duplicate = runCatching { exec("INSERT INTO food_exclusions (kind,term) VALUES ('ALLERGY','orzechy')") }
        assertTrue(duplicate.exceptionOrNull() is SQLException)

        assertEquals(1, query("SELECT COUNT(*) FROM user_profile") { it.getInt(1) }.single())
        assertEquals(2, query("SELECT COUNT(*) FROM food_exclusions") { it.getInt(1) }.single())
    }

    @Test
    fun `migracja jest idempotentna - powtorne uruchomienie nie psuje bazy`() {
        createSchema(conn, 8)
        migrate()
        migrate()
        assertEquals(0, query("SELECT COUNT(*) FROM user_profile") { it.getInt(1) }.single())
    }
}
