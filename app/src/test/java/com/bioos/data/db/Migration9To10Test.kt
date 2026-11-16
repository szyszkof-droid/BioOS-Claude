package com.bioos.data.db

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.io.File
import java.sql.Connection
import java.sql.DriverManager

/**
 * Test migracji 9→10 na JVM: schemat v9 z `9.json`, migracja z [MigrationSql.V9_TO_V10],
 * wynik porównywany ze schematem `10.json`. Dodatkowo: istniejący profil zostaje i dostaje
 * sensowne priorytety wyprowadzone ze starego celu.
 */
class Migration9To10Test {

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

    private fun migrate() = MigrationSql.V9_TO_V10.forEach { exec(it) }

    private fun insertProfile(goal: String, id: Int = 1) = exec(
        "INSERT INTO user_profile (id,ageYears,heightCm,weightKg,targetWeightKg,goal,paceKgPerWeek,experience,trainingDays," +
            "equipment,injuries,diet,lactoseFree,maxCookMinutes,hrMaxBpm,disclaimerAcceptedAtMs,createdAtMs,updatedAtMs) " +
            "VALUES ($id,30,180,80.0,88.0,'$goal',0.25,'INTERMEDIATE',4,'GYM','kolano','MEAT',1,30,190,111,222,333)"
    )

    private data class Row(val goal: String, val p: List<Int>)

    private fun readProfile(): Row = query("SELECT goal, priorityStrength, priorityZone2, priorityIntervals FROM user_profile WHERE id = 1") {
        Row(it.getString(1), listOf(it.getInt(2), it.getInt(3), it.getInt(4)))
    }.single()

    @Test
    fun `schemat po migracji jest identyczny ze schematem 10`() {
        createSchema(conn, 9)
        migrate()

        val expected = DriverManager.getConnection("jdbc:sqlite::memory:").use { c ->
            createSchema(c, 10)
            fingerprint(c)
        }
        assertEquals(expected, fingerprint(conn))
    }

    @Test
    fun `istniejacy profil zostaje, dane osobowe i meta bez zmian`() {
        createSchema(conn, 9)
        insertProfile("MASS")
        exec("INSERT INTO food_exclusions (kind,term) VALUES ('ALLERGY','orzechy')")

        migrate()

        val r = query("SELECT ageYears,heightCm,weightKg,targetWeightKg,injuries,lactoseFree,hrMaxBpm,disclaimerAcceptedAtMs,createdAtMs,updatedAtMs FROM user_profile") {
            listOf(it.getInt(1), it.getInt(2), it.getDouble(3), it.getDouble(4), it.getString(5), it.getInt(6), it.getInt(7), it.getLong(8), it.getLong(9), it.getLong(10))
        }.single()
        assertEquals(listOf<Any>(30, 180, 80.0, 88.0, "kolano", 1, 190, 111L, 222L, 333L), r)
        assertEquals(listOf("orzechy"), query("SELECT term FROM food_exclusions") { it.getString(1) })
    }

    @Test
    fun `priorytety wyprowadzone ze starego celu, ENDURANCE staje sie MAINTAIN`() {
        for ((oldGoal, expected) in listOf(
            "MASS" to Row("MASS", listOf(3, 1, 0)),
            "CUT" to Row("CUT", listOf(2, 2, 1)),
            "ENDURANCE" to Row("MAINTAIN", listOf(1, 3, 2))
        )) {
            exec("DROP TABLE IF EXISTS user_profile")
            exec("DROP TABLE IF EXISTS food_exclusions")
            createSchema(conn, 9)
            insertProfile(oldGoal)
            migrate()
            assertEquals(oldGoal, expected, readProfile())
        }
    }

    @Test
    fun `migracja na pustej bazie profilu dziala, a nowy wiersz dostaje domyslne priorytety kolumn`() {
        createSchema(conn, 9)
        migrate()
        assertEquals(0, query("SELECT COUNT(*) FROM user_profile") { it.getInt(1) }.single())
        // wiersz wstawiony bez priorytetów (np. ze starego kodu) dostaje DEFAULT kolumn
        insertProfile("CUT")
        assertEquals(listOf(2, 1, 1), readProfile().p)
    }
}
