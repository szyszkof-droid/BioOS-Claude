package com.bioos.data.db

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.io.File
import java.sql.Connection
import java.sql.DriverManager

/** Migracja 20→21 (płeć w profilu): schemat = `21.json`; istniejący profil zachowany, płeć NIE ustawiona domyślnie, „Rozumiem” = 0. */
class Migration20To21Test {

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
            rows("PRAGMA table_info(`$t`)") { "col ${it.getString("name")} ${it.getString("type")} notnull=${it.getInt("notnull")} pk=${it.getInt("pk")} dflt=${it.getString("dflt_value")}" }
        }
    }

    private fun migrate() = MigrationSql.V20_TO_V21.forEach { exec(it) }

    @Test fun `schemat po migracji jest identyczny ze schematem 21`() {
        createSchema(conn, 20)
        migrate()
        val expected = DriverManager.getConnection("jdbc:sqlite::memory:").use { c -> createSchema(c, 21); fingerprint(c) }
        assertEquals(expected, fingerprint(conn))
    }

    @Test fun `istniejacy profil zachowany, plec pusta (brak domyslnej), zastrzezenie nieprzyjete`() {
        createSchema(conn, 20)
        exec(
            "INSERT INTO user_profile (id,ageYears,heightCm,weightKg,targetWeightKg,goal,paceKgPerWeek,experience,trainingDays," +
                "equipment,injuries,diet,lactoseFree,maxCookMinutes,hrMaxBpm,disclaimerAcceptedAtMs,createdAtMs,updatedAtMs," +
                "priorityStrength,priorityZone2,priorityIntervals) " +
                "VALUES (1,30,180,80.0,88.0,'MASS',0.25,'INTERMEDIATE',4,'GYM','','MEAT',0,30,NULL,1,1,1,3,1,0)"
        )
        migrate()
        assertEquals(listOf(30, "MASS"), query("SELECT ageYears, goal FROM user_profile") { listOf(it.getInt(1), it.getString(2)) }.single())
        assertNull(query("SELECT sex FROM user_profile") { it.getString(1) }.single())
        assertNull(query("SELECT smallStepsOverride FROM user_profile") { it.getObject(1) }.single())
        assertEquals(0, query("SELECT safetyAck FROM user_profile") { it.getInt(1) }.single())
    }

    @Test fun `zapis plci i zastrzezenia po migracji dziala`() {
        createSchema(conn, 20); migrate()
        exec(
            "INSERT INTO user_profile (id,ageYears,heightCm,weightKg,targetWeightKg,goal,paceKgPerWeek,experience,trainingDays," +
                "equipment,injuries,diet,lactoseFree,maxCookMinutes,hrMaxBpm,disclaimerAcceptedAtMs,createdAtMs,updatedAtMs,sex,smallStepsOverride,safetyAck) " +
                "VALUES (1,30,170,60.0,NULL,'MAINTAIN',0,'BEGINNER',3,'HOME','','MEAT',0,30,NULL,1,1,1,'FEMALE',1,1)"
        )
        assertEquals(listOf("FEMALE", 1, 1), query("SELECT sex, smallStepsOverride, safetyAck FROM user_profile") { listOf(it.getString(1), it.getInt(2), it.getInt(3)) }.single())
    }
}
