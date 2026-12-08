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

/** Migracja 27→28 (przepisy = dania z krokami, czasem, tagami, ulubionymi): schemat = `28.json`; istniejące dania zachowane i nadal działają jako zwykłe dania. */
class Migration27To28Test {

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

    private fun migrate() = MigrationSql.V27_TO_V28.forEach { exec(it) }

    @Test fun `schemat po migracji jest identyczny ze schematem 28`() {
        createSchema(conn, 27); migrate()
        val expected = DriverManager.getConnection("jdbc:sqlite::memory:").use { c -> createSchema(c, 28); fingerprint(c) }
        assertEquals(expected, fingerprint(conn))
    }

    @Test fun `istniejace dania zachowane, nowe pola maja bezpieczne wartosci domyslne`() {
        createSchema(conn, 27)
        exec("INSERT INTO saved_dishes (id,dishName,ingredientsSummary,totalWeightGrams,totalCalories,totalProteinG,totalFatG,totalCarbsG,totalFiberG,totalPotassiumMg,totalMagnesiumMg,totalZincMg,totalSeleniumMcg,estimateSource,estimateConfirmed,ingredientsJson,microIncomplete) VALUES (1,'Zupa','x',500,300,10,5,50,0,0,0,0,0,'DATABASE',1,'[]',0)")
        migrate()
        assertEquals(listOf("Zupa" to 300), query("SELECT dishName, totalCalories FROM saved_dishes WHERE id=1") { it.getString(1) to it.getInt(2) })
        assertEquals(listOf(Triple("", "MANUAL", 0)), query("SELECT steps, origin, favorite FROM saved_dishes WHERE id=1") { Triple(it.getString(1), it.getString(2), it.getInt(3)) })
        assertNull(query("SELECT prepMinutes FROM saved_dishes WHERE id=1") { it.getObject(1) }.single())
        assertNull(query("SELECT lastUsedAtMs FROM saved_dishes WHERE id=1") { it.getObject(1) }.single())
        assertEquals(listOf("" to ""), query("SELECT notes, tags FROM saved_dishes WHERE id=1") { it.getString(1) to it.getString(2) })
    }
}
