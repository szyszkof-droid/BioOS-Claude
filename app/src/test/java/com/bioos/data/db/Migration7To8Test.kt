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

/**
 * Test migracji 7→8 na JVM: schemat v7 jest budowany z wyeksportowanego przez Room `7.json`,
 * migracja uruchamiana jest przez [MigrationSql.V7_TO_V8], a wynik porównywany ze schematem `8.json`
 * (to, czego Room oczekuje przy otwarciu bazy — rozjazd = crash na telefonie).
 */
class Migration7To8Test {

    private val schemaDir = File("schemas/com.bioos.data.db.BioDatabase")
    private lateinit var conn: Connection

    @Before
    fun setUp() {
        conn = DriverManager.getConnection("jdbc:sqlite::memory:")
        conn.createStatement().use { it.execute("PRAGMA foreign_keys = ON") }
    }

    @After
    fun tearDown() = conn.close()

    private fun loadSchema(version: Int): JSONObject =
        JSONObject(File(schemaDir, "$version.json").readText()).getJSONObject("database")

    private fun createSchema(c: Connection, version: Int) {
        val entities = loadSchema(version).getJSONArray("entities")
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

    /** Odcisk struktury: kolumny, klucze obce i indeksy każdej tabeli. */
    private fun fingerprint(c: Connection): Map<String, List<String>> {
        fun rows(sql: String, fmt: (java.sql.ResultSet) -> String): List<String> =
            c.createStatement().use { st -> st.executeQuery(sql).use { rs -> buildList { while (rs.next()) add(fmt(rs)) } } }

        val tables = rows("SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' ORDER BY name") { it.getString(1) }
        return tables.associateWith { t ->
            val cols = rows("PRAGMA table_info(`$t`)") { "col ${it.getString("name")} ${it.getString("type")} notnull=${it.getInt("notnull")} pk=${it.getInt("pk")} dflt=${it.getString("dflt_value")}" }
            val fks = rows("PRAGMA foreign_key_list(`$t`)") { "fk ${it.getString("from")}->${it.getString("table")}.${it.getString("to")} upd=${it.getString("on_update")} del=${it.getString("on_delete")}" }
            val idxNames = rows("PRAGMA index_list(`$t`)") { it.getString("name") + "|" + it.getString("origin") }
                .filter { it.endsWith("|c") }.map { it.substringBefore('|') }.sorted()
            val idx = idxNames.map { n -> "idx $n(" + rows("PRAGMA index_info(`$n`)") { it.getString("name") }.joinToString(",") + ")" }
            cols + fks + idx
        }
    }

    private fun migrate() = MigrationSql.V7_TO_V8.forEach { exec(it) }

    @Test
    fun `schemat po migracji jest identyczny ze schematem 8`() {
        createSchema(conn, 7)
        migrate()

        val expected = DriverManager.getConnection("jdbc:sqlite::memory:").use { c ->
            createSchema(c, 8)
            fingerprint(c)
        }
        assertEquals(expected, fingerprint(conn))
    }

    @Test
    fun `migracja usuwa sesje SLEEP i dane zalezne, zachowuje reszte`() {
        createSchema(conn, 7)
        exec("INSERT INTO workout_sessions (id,type,startedAtMs,endedAtMs,totalDistanceMeters,notes) VALUES (1,'STRENGTH',1000,2000,0.0,'a')")
        exec("INSERT INTO workout_sessions (id,type,startedAtMs,endedAtMs,totalDistanceMeters,notes) VALUES (2,'SLEEP',3000,4000,0.0,'noc')")
        exec("INSERT INTO workout_sessions (id,type,startedAtMs,endedAtMs,totalDistanceMeters,notes) VALUES (3,'CARDIO_GPS',5000,NULL,1234.5,'bieg')")
        exec("INSERT INTO strength_sets (id,sessionId,exerciseName,weightKg,reps,rir,restSecondsBeforeSet,peakBpm,startBpm,hrr60DropBpm,timestampMs) VALUES (1,1,'Przysiad',100.0,5,2,120,150,90,NULL,1500)")
        exec("INSERT INTO telemetry_points (id,sessionId,timestampMs,bpm,rmssdMs,hrStatus,latitude,longitude,speedMps,audioDbfs,audioEventType,cameraMotionPercent) VALUES (1,2,3100,55,40.0,'LIVE',NULL,NULL,NULL,-40.0,'SNORE_CANDIDATE',5.0)")
        exec("INSERT INTO telemetry_points (id,sessionId,timestampMs,bpm,rmssdMs,hrStatus,latitude,longitude,speedMps,audioDbfs,audioEventType,cameraMotionPercent) VALUES (2,3,5100,140,NULL,'LIVE',52.1,21.0,2.5,NULL,NULL,NULL)")
        exec("INSERT INTO nutrition_logs (id,dayKey,timestampMs,mealDescription,calories,proteinG,fatG,carbsG,fiberG,potassiumMg,magnesiumMg,sodiumMg,zincMg,seleniumMcg,vitaminDIu,omega3Mg,needsAiSync) VALUES (1,'2026-11-16',1,'owsianka',400,20,10,60,5,0,0,0,0.0,0,0,0,0)")
        exec("INSERT INTO body_metrics (id,timestampMs,weightKg,waistCm,chestCm,bicepsCm,morningRestingBpm,morningRmssdMs) VALUES (1,1,78.0,84.0,100.0,35.0,60,45.0)")

        migrate()

        assertEquals(listOf("1", "3"), query("SELECT id FROM workout_sessions ORDER BY id") { it.getString(1) })
        assertEquals(1, query("SELECT COUNT(*) FROM strength_sets") { it.getInt(1) }.single())
        // telemetria sesji SLEEP zniknęła, GPS-owa została z wartościami
        assertEquals(listOf(2), query("SELECT id FROM telemetry_points") { it.getInt(1) })
        val t = query("SELECT bpm, hrStatus, latitude, longitude, speedMps FROM telemetry_points WHERE id = 2") {
            listOf(it.getInt(1), it.getString(2), it.getDouble(3), it.getDouble(4), it.getDouble(5))
        }.single()
        assertEquals(listOf<Any>(140, "LIVE", 52.1, 21.0, 2.5), t)
        // dane niezwiązane z migracją nietknięte
        assertEquals(1, query("SELECT COUNT(*) FROM nutrition_logs") { it.getInt(1) }.single())
        assertEquals(1, query("SELECT COUNT(*) FROM body_metrics") { it.getInt(1) }.single())
    }

    @Test
    fun `migracja dziala na pustej bazie i nowe wstawki dzialaja z kluczem obcym`() {
        createSchema(conn, 7)
        migrate()
        exec("INSERT INTO workout_sessions (type,startedAtMs,totalDistanceMeters,notes) VALUES ('CARDIO_GPS',1,0.0,'')")
        exec("INSERT INTO telemetry_points (sessionId,timestampMs,hrStatus) VALUES (1,2,'LIVE')")
        // kaskada po migracji nadal działa
        exec("DELETE FROM workout_sessions WHERE id = 1")
        assertTrue(query("SELECT id FROM telemetry_points") { it.getInt(1) }.isEmpty())
    }

    @Test
    fun `migracja jest odporna na sesje SLEEP z wieloma punktami telemetrii`() {
        createSchema(conn, 7)
        exec("INSERT INTO workout_sessions (id,type,startedAtMs,totalDistanceMeters,notes) VALUES (1,'SLEEP',1,0.0,'')")
        repeat(50) { i ->
            exec("INSERT INTO telemetry_points (sessionId,timestampMs,hrStatus,audioDbfs) VALUES (1,${i + 1},'LIVE',-30.0)")
        }
        migrate()
        assertEquals(0, query("SELECT COUNT(*) FROM telemetry_points") { it.getInt(1) }.single())
        assertEquals(0, query("SELECT COUNT(*) FROM workout_sessions") { it.getInt(1) }.single())
    }
}
