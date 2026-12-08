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

/** Migracja 26→27 (usunięcie opcji trzeciej płci): schemat = `27.json`; stara wartość → NULL (brak wyboru, bez płci domyślnej), kobieta i mężczyzna bez zmian. */
class Migration26To27Test {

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

    private fun migrate() = MigrationSql.V26_TO_V27.forEach { exec(it) }

    private fun insertProfile(sex: String?) = exec(
        "INSERT INTO user_profile (id,ageYears,heightCm,weightKg,targetWeightKg,goal,paceKgPerWeek,experience,trainingDays,equipment,injuries,diet,lactoseFree,maxCookMinutes,hrMaxBpm,disclaimerAcceptedAtMs,createdAtMs,updatedAtMs,priorityStrength,priorityZone2,priorityIntervals,sex,safetyAck) " +
            "VALUES (1,30,180,80.0,88.0,'MASS',0.25,'INTERMEDIATE',4,'GYM','','MEAT',0,30,NULL,1,1,1,3,1,0," + (if (sex == null) "NULL" else "'$sex'") + ",1)"
    )

    @Test fun `schemat po migracji jest identyczny ze schematem 27`() {
        createSchema(conn, 26); migrate()
        val expected = DriverManager.getConnection("jdbc:sqlite::memory:").use { c -> createSchema(c, 27); fingerprint(c) }
        assertEquals(expected, fingerprint(conn))
    }

    @Test fun `stara trzecia wartosc zamieniona na NULL, reszta profilu bez zmian`() {
        createSchema(conn, 26); insertProfile("UNDISCLOSED"); migrate()
        assertNull(query("SELECT sex FROM user_profile") { it.getString(1) }.single())
        assertEquals(listOf(30, "MASS", 1), query("SELECT ageYears, goal, safetyAck FROM user_profile") { listOf(it.getInt(1), it.getString(2), it.getInt(3)) }.single())
    }

    @Test fun `kobieta i mezczyzna oraz brak wyboru zostaja bez zmian`() {
        for (v in listOf("FEMALE", "MALE", null)) {
            conn.close(); conn = DriverManager.getConnection("jdbc:sqlite::memory:")
            createSchema(conn, 26); insertProfile(v); migrate()
            assertEquals(v, query("SELECT sex FROM user_profile") { it.getString(1) }.single())
        }
    }
}
