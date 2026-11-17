package com.bioos.data.db

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.File
import java.sql.Connection
import java.sql.DriverManager

/** Migracja 17→18 (baza produktów): schemat = `18.json`, dane istniejące nietknięte, kod kreskowy unikalny (wiele NULL dozwolone). */
class Migration17To18Test {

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
        val cols = tables.associateWith { t ->
            rows("PRAGMA table_info(`$t`)") { "col ${it.getString("name")} ${it.getString("type")} notnull=${it.getInt("notnull")} pk=${it.getInt("pk")} dflt=${it.getString("dflt_value")}" }
        }
        val idx = rows("SELECT name || ' ' || sql FROM sqlite_master WHERE type='index' AND name LIKE 'index_%' ORDER BY name") { it.getString(1) }
        return cols + ("indexes" to idx)
    }

    private fun migrate() = MigrationSql.V17_TO_V18.forEach { exec(it) }

    private fun insertProduct(id: Int, barcode: String?) = exec(
        "INSERT INTO products (id,name,barcode,kcal100,protein100,fat100,carbs100,source,createdAtMs,updatedAtMs) " +
            "VALUES ($id,'p$id',${barcode?.let { "'$it'" } ?: "NULL"},100,10,5,10,'OWN',1,1)"
    )

    @Test fun `schemat po migracji jest identyczny ze schematem 18 (tabele, kolumny, indeksy)`() {
        createSchema(conn, 17)
        migrate()
        val expected = DriverManager.getConnection("jdbc:sqlite::memory:").use { c -> createSchema(c, 18); fingerprint(c) }
        assertEquals(expected, fingerprint(conn))
    }

    @Test fun `dziennik zywienia i dania nietkniete`() {
        createSchema(conn, 17)
        exec("INSERT INTO nutrition_logs (id,dayKey,timestampMs,mealDescription,calories,proteinG,fatG,carbsG,fiberG,potassiumMg,magnesiumMg,sodiumMg,zincMg,seleniumMcg,vitaminDIu,omega3Mg,needsAiSync) VALUES (1,'2026-03-22',1,'obiad',500,30,15,50,0,0,0,0,0,0,0,0,0)")
        exec("INSERT INTO saved_dishes (id,dishName,ingredientsSummary,totalWeightGrams,totalCalories,totalProteinG,totalFatG,totalCarbsG,totalFiberG,totalPotassiumMg,totalMagnesiumMg,totalZincMg,totalSeleniumMcg) VALUES (1,'Kurczak','x',400,800,70,20,60,5,600,80,2.5,20)")
        migrate()
        assertEquals(listOf(500), query("SELECT calories FROM nutrition_logs") { it.getInt(1) })
        assertEquals(listOf(800), query("SELECT totalCalories FROM saved_dishes") { it.getInt(1) })
        assertEquals(0, query("SELECT COUNT(*) FROM products") { it.getInt(1) }.single())
    }

    @Test fun `domyslne wartosci - pusty alias i potwierdzone`() {
        createSchema(conn, 17); migrate()
        insertProduct(1, null)
        assertEquals(listOf("", 1), query("SELECT aliases, confirmed FROM products") { listOf(it.getString(1), it.getInt(2)) }.single())
    }

    @Test fun `wiele produktow bez kodu jest dozwolone, powtorzony kod kreskowy nie`() {
        createSchema(conn, 17); migrate()
        insertProduct(1, null); insertProduct(2, null); insertProduct(3, "5900000000000")
        try { insertProduct(4, "5900000000000"); fail("Powinien zablokować duplikat kodu") } catch (e: java.sql.SQLException) { assertTrue(e.message.orEmpty().contains("UNIQUE")) }
        assertEquals(3, query("SELECT COUNT(*) FROM products") { it.getInt(1) }.single())
    }
}
