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

/** Migracja 25→26 (sumy 7 dodatkowych mikro w dzienniku i daniach): schemat = `26.json`; stare wpisy zachowane, dodatkowe mikro = brak danych. */
class Migration25To26Test {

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

    private fun migrate() = MigrationSql.V25_TO_V26.forEach { exec(it) }

    @Test fun `schemat po migracji jest identyczny ze schematem 26`() {
        createSchema(conn, 25); migrate()
        val expected = DriverManager.getConnection("jdbc:sqlite::memory:").use { c -> createSchema(c, 26); fingerprint(c) }
        assertEquals(expected, fingerprint(conn))
    }

    @Test fun `stare wpisy dziennika i dania zachowane, dodatkowe mikro oznaczone jako brak danych`() {
        createSchema(conn, 25)
        exec("INSERT INTO nutrition_logs (id,dayKey,timestampMs,mealDescription,calories,proteinG,fatG,carbsG,fiberG,potassiumMg,magnesiumMg,sodiumMg,zincMg,seleniumMcg,vitaminDIu,omega3Mg,needsAiSync,estimateSource,estimateConfirmed,microIncomplete) VALUES (1,'2026-11-17',1,'Owsianka',400,20,10,60,7,300,90,5,2.5,10,0,0,0,'DATABASE',1,0)")
        exec("INSERT INTO saved_dishes (id,dishName,ingredientsSummary,totalWeightGrams,totalCalories,totalProteinG,totalFatG,totalCarbsG,totalFiberG,totalPotassiumMg,totalMagnesiumMg,totalZincMg,totalSeleniumMcg,estimateSource,estimateConfirmed,microIncomplete) VALUES (1,'Zupa','x',500,300,10,5,50,0,0,0,0,0,'DATABASE',1,1)")
        migrate()
        assertEquals(listOf(Triple(7, "", "zelazo,wapn,fosfor,b12,wit_c,wit_e,foliany")), query("SELECT fiberG, microExtra, microMissing FROM nutrition_logs WHERE id=1") { Triple(it.getInt(1), it.getString(2), it.getString(3)) })
        assertEquals(listOf(Triple(300, "", "")), query("SELECT totalCalories, microExtra, microAi FROM saved_dishes WHERE id=1") { Triple(it.getInt(1), it.getString(2), it.getString(3)) })
        assertEquals(listOf(1), query("SELECT microIncomplete FROM saved_dishes WHERE id=1") { it.getInt(1) })
    }
}
