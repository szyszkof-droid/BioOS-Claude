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

/** Migracja 18→19 (silnik dań): schemat = `19.json`; istniejące dania i wpisy dziennika zachowane z nietkniętymi liczbami. */
class Migration18To19Test {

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

    private fun migrate() = MigrationSql.V18_TO_V19.forEach { exec(it) }

    private fun legacyData() {
        exec("INSERT INTO nutrition_logs (id,dayKey,timestampMs,mealDescription,calories,proteinG,fatG,carbsG,fiberG,potassiumMg,magnesiumMg,sodiumMg,zincMg,seleniumMcg,vitaminDIu,omega3Mg,needsAiSync,estimateSource,estimateConfirmed) VALUES (1,'2026-03-22',1,'obiad',500,30,15,50,5,300,40,200,1.5,10,0,0,0,'AI',0)")
        exec("INSERT INTO saved_dishes (id,dishName,ingredientsSummary,totalWeightGrams,totalCalories,totalProteinG,totalFatG,totalCarbsG,totalFiberG,totalPotassiumMg,totalMagnesiumMg,totalZincMg,totalSeleniumMcg,estimateSource,estimateConfirmed) VALUES (1,'Kurczak','ryż, kurczak',400,800,70,20,60,5,600,80,2.5,20,'USER',1)")
    }

    @Test fun `schemat po migracji jest identyczny ze schematem 19`() {
        createSchema(conn, 18)
        migrate()
        val expected = DriverManager.getConnection("jdbc:sqlite::memory:").use { c -> createSchema(c, 19); fingerprint(c) }
        assertEquals(expected, fingerprint(conn))
    }

    @Test fun `istniejace danie zachowane - liczby bez zmian, nowe pola puste lub zero`() {
        createSchema(conn, 18); legacyData(); migrate()
        val dish = query("SELECT dishName,totalWeightGrams,totalCalories,totalProteinG,totalZincMg,estimateSource,estimateConfirmed,ingredientsJson,cookedWeightGrams,portions,totalSodiumMg,totalVitaminDIu,totalOmega3Mg,microIncomplete FROM saved_dishes") {
            listOf(it.getString(1), it.getInt(2), it.getInt(3), it.getInt(4), it.getDouble(5), it.getString(6), it.getInt(7), it.getString(8), it.getObject(9), it.getObject(10), it.getInt(11), it.getInt(12), it.getInt(13), it.getInt(14))
        }.single()
        assertEquals(listOf("Kurczak", 400, 800, 70, 2.5, "USER", 1, null, null, null, 0, 0, 0, 0), dish)
    }

    @Test fun `istniejacy wpis dziennika zachowany - bez typu posilku, mikro nie oznaczone jako niekompletne`() {
        createSchema(conn, 18); legacyData(); migrate()
        val log = query("SELECT calories,proteinG,sodiumMg,estimateSource,estimateConfirmed,mealType,microIncomplete FROM nutrition_logs") {
            listOf(it.getInt(1), it.getInt(2), it.getInt(3), it.getString(4), it.getInt(5), it.getString(6), it.getInt(7))
        }.single()
        assertEquals(listOf(500, 30, 200, "AI", 0, null, 0), log)
        assertNull(query("SELECT mealType FROM nutrition_logs") { it.getString(1) }.single())
    }

    @Test fun `nowy wpis i danie bez podania nowych kolumn dostaja wartosci domyslne`() {
        createSchema(conn, 18); migrate()
        exec("INSERT INTO nutrition_logs (id,dayKey,timestampMs,mealDescription,calories,proteinG,fatG,carbsG,fiberG,potassiumMg,magnesiumMg,sodiumMg,zincMg,seleniumMcg,vitaminDIu,omega3Mg,needsAiSync) VALUES (2,'d',1,'x',1,1,1,1,0,0,0,0,0,0,0,0,0)")
        assertEquals(0, query("SELECT microIncomplete FROM nutrition_logs") { it.getInt(1) }.single())
    }
}
