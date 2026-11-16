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
import java.time.Instant
import java.time.ZoneId

/**
 * Test migracji 10→11 na JVM: schemat v10 z `10.json`, migracja z [MigrationSql.V10_TO_V11], wynik porównywany ze schematem
 * `11.json`. Sprawdza też, że istniejące dane zostają, a `weight_log` jest uzupełnione wagami z `body_metrics`.
 */
class Migration10To11Test {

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
            val fks = rows("PRAGMA foreign_key_list(`$t`)") { "fk ${it.getString("from")}->${it.getString("table")}.${it.getString("to")}" }
            val idxNames = rows("PRAGMA index_list(`$t`)") { it.getString("name") + "|" + it.getString("origin") }
                .filter { it.endsWith("|c") }.map { it.substringBefore('|') }.sorted()
            val idx = idxNames.map { n -> "idx $n(" + rows("PRAGMA index_info(`$n`)") { it.getString("name") }.joinToString(",") + ")" }
            cols + fks + idx
        }
    }

    private fun migrate() = MigrationSql.V10_TO_V11.forEach { exec(it) }

    private fun localDay(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate().toString()

    private fun insertBody(id: Int, ts: Long, kg: Double) =
        exec("INSERT INTO body_metrics (id,timestampMs,weightKg,waistCm,chestCm,bicepsCm,morningRestingBpm,morningRmssdMs) VALUES ($id,$ts,$kg,84.0,100.0,35.0,60,45.0)")

    @Test
    fun `schemat po migracji jest identyczny ze schematem 11`() {
        createSchema(conn, 10)
        migrate()

        val expected = DriverManager.getConnection("jdbc:sqlite::memory:").use { c ->
            createSchema(c, 11)
            fingerprint(c)
        }
        assertEquals(expected, fingerprint(conn))
    }

    @Test
    fun `waga z body_metrics trafia do weight_log, ostatni wpis z dnia wygrywa, body_metrics bez zmian`() {
        createSchema(conn, 10)
        val noon = Instant.parse("2026-11-10T10:00:00Z").toEpochMilli()
        insertBody(1, noon, 80.0)
        insertBody(2, noon + 3_600_000, 79.6)           // ten sam dzień, godzinę później — wygrywa
        insertBody(3, noon + 2 * 24 * 3_600_000L, 79.0) // dwa dni później

        migrate()

        val log = query("SELECT dayKey, weightKg FROM weight_log ORDER BY dayKey") { it.getString(1) to it.getDouble(2) }
        assertEquals(listOf(localDay(noon + 3_600_000) to 79.6, localDay(noon + 2 * 24 * 3_600_000L) to 79.0), log)
        assertEquals(3, query("SELECT COUNT(*) FROM body_metrics") { it.getInt(1) }.single())
    }

    @Test
    fun `istniejace dane i profil zostaja nietkniete, nowe tabele sa gotowe do zapisu`() {
        createSchema(conn, 10)
        exec(
            "INSERT INTO user_profile (id,ageYears,heightCm,weightKg,targetWeightKg,goal,paceKgPerWeek,experience,trainingDays," +
                "equipment,injuries,diet,lactoseFree,maxCookMinutes,hrMaxBpm,disclaimerAcceptedAtMs,createdAtMs,updatedAtMs," +
                "priorityStrength,priorityZone2,priorityIntervals) " +
                "VALUES (1,30,180,80.0,88.0,'MASS',0.25,'INTERMEDIATE',4,'GYM','',  'MEAT',0,30,NULL,1,1,1,3,1,0)"
        )
        exec("INSERT INTO nutrition_logs (id,dayKey,timestampMs,mealDescription,calories,proteinG,fatG,carbsG,fiberG,potassiumMg,magnesiumMg,sodiumMg,zincMg,seleniumMcg,vitaminDIu,omega3Mg,needsAiSync) VALUES (1,'2026-11-16',1,'owsianka',400,20,10,60,5,0,0,0,0.0,0,0,0,0)")

        migrate()

        assertEquals(1, query("SELECT COUNT(*) FROM user_profile") { it.getInt(1) }.single())
        assertEquals(listOf("MASS", 3), query("SELECT goal, priorityStrength FROM user_profile") { listOf(it.getString(1), it.getInt(2)) }.single())
        assertEquals(1, query("SELECT COUNT(*) FROM nutrition_logs") { it.getInt(1) }.single())
        assertTrue(query("SELECT * FROM weight_log") { it.getString(1) }.isEmpty()) // brak body_metrics → pusta seria
        assertTrue(query("SELECT * FROM calorie_target_state") { it.getInt(1) }.isEmpty())

        exec("INSERT INTO weight_log (dayKey,weightKg,timestampMs) VALUES ('2026-11-16',80.0,1)")
        exec("INSERT OR REPLACE INTO weight_log (dayKey,weightKg,timestampMs) VALUES ('2026-11-16',79.5,2)") // jeden wpis na dzień
        assertEquals(listOf(79.5), query("SELECT weightKg FROM weight_log") { it.getDouble(1) })
        exec("INSERT INTO calorie_target_state (id,targetKcal,changedOnDayKey,goal,previousKcal) VALUES (1,2953,'2026-11-16','MASS',2703)")
    }

    @Test
    fun `migracja na pustej bazie dziala`() {
        createSchema(conn, 10)
        migrate()
        assertEquals(0, query("SELECT COUNT(*) FROM weight_log") { it.getInt(1) }.single())
    }
}
