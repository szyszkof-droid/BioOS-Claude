package com.bioos.data.db

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.io.File
import java.sql.Connection
import java.sql.DriverManager

/** Migracja 16→17 (oznaczanie szacunków AI): schemat = `17.json`, dane zachowane, wpisy offline czekające na AI oznaczone jako niepotwierdzone. */
class Migration16To17Test {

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

    private fun migrate() = MigrationSql.V16_TO_V17.forEach { exec(it) }

    private fun insertLog(id: Int, needsSync: Int) = exec(
        "INSERT INTO nutrition_logs (id,dayKey,timestampMs,mealDescription,calories,proteinG,fatG,carbsG,fiberG,potassiumMg,magnesiumMg,sodiumMg,zincMg,seleniumMcg,vitaminDIu,omega3Mg,needsAiSync) " +
            "VALUES ($id,'2026-03-22',$id,'posilek $id',500,30,15,50,0,0,0,0,0,0,0,0,$needsSync)"
    )

    @Test fun `schemat po migracji jest identyczny ze schematem 17, z wartosciami domyslnymi kolumn`() {
        createSchema(conn, 16)
        migrate()
        val expected = DriverManager.getConnection("jdbc:sqlite::memory:").use { c -> createSchema(c, 17); fingerprint(c) }
        assertEquals(expected, fingerprint(conn))
    }

    @Test fun `istniejace wpisy zachowane - zrodlo nieznane i potwierdzone, offline czekajace na AI to niepotwierdzony szacunek offline`() {
        createSchema(conn, 16)
        insertLog(1, needsSync = 0); insertLog(2, needsSync = 1)
        exec("INSERT INTO saved_dishes (id,dishName,ingredientsSummary,totalWeightGrams,totalCalories,totalProteinG,totalFatG,totalCarbsG,totalFiberG,totalPotassiumMg,totalMagnesiumMg,totalZincMg,totalSeleniumMcg) VALUES (1,'Kurczak','x',400,800,70,20,60,5,600,80,2.5,20)")
        migrate()
        val logs = query("SELECT id, calories, estimateSource, estimateConfirmed FROM nutrition_logs ORDER BY id") { listOf(it.getInt(1), it.getInt(2), it.getString(3), it.getInt(4)) }
        assertEquals(listOf(1, 500, "UNKNOWN", 1), logs[0])
        assertEquals(listOf(2, 500, "OFFLINE", 0), logs[1])
        val dish = query("SELECT totalCalories, estimateSource, estimateConfirmed FROM saved_dishes") { listOf(it.getInt(1), it.getString(2), it.getInt(3)) }.single()
        assertEquals(listOf(800, "UNKNOWN", 1), dish)
    }

    @Test fun `nowy wpis bez podania zrodla dostaje wartosci domyslne`() {
        createSchema(conn, 16); migrate()
        insertLog(5, needsSync = 0)
        assertEquals(listOf("UNKNOWN", 1), query("SELECT estimateSource, estimateConfirmed FROM nutrition_logs") { listOf(it.getString(1), it.getInt(2)) }.single())
    }
}
