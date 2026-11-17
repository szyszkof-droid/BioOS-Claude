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

/** Migracja 19→20 (Kuchnia Live): schemat = `20.json`; produkty zachowane (waga sztuki NULL); kasowanie rozmowy usuwa transkrypty kaskadowo. */
class Migration19To20Test {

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
            rows("PRAGMA table_info(`$t`)") { "col ${it.getString("name")} ${it.getString("type")} notnull=${it.getInt("notnull")} pk=${it.getInt("pk")} dflt=${it.getString("dflt_value")}" } +
                rows("PRAGMA foreign_key_list(`$t`)") { "fk ${it.getString("from")}->${it.getString("table")}.${it.getString("to")} del=${it.getString("on_delete")}" }
        }
        val idx = rows("SELECT name || ' ' || sql FROM sqlite_master WHERE type='index' AND name LIKE 'index_%' ORDER BY name") { it.getString(1) }
        return cols + ("indexes" to idx)
    }

    private fun migrate() = MigrationSql.V19_TO_V20.forEach { exec(it) }

    @Test fun `schemat po migracji jest identyczny ze schematem 20 (kolumny, klucze obce, indeksy)`() {
        createSchema(conn, 19)
        migrate()
        val expected = DriverManager.getConnection("jdbc:sqlite::memory:").use { c -> createSchema(c, 20); fingerprint(c) }
        assertEquals(expected, fingerprint(conn))
    }

    @Test fun `istniejacy produkt zachowany, waga sztuki pusta`() {
        createSchema(conn, 19)
        exec("INSERT INTO products (id,name,barcode,kcal100,protein100,fat100,carbs100,source,createdAtMs,updatedAtMs) VALUES (1,'Jajko','4006381333931',140,12,10,1,'OWN',1,1)")
        migrate()
        assertEquals(listOf("Jajko", 140.0), query("SELECT name, kcal100 FROM products") { listOf(it.getString(1), it.getDouble(2)) }.single())
        assertNull(query("SELECT pieceWeightG FROM products") { it.getObject(1) }.single())
        exec("UPDATE products SET pieceWeightG = 55 WHERE id = 1")
        assertEquals(55.0, query("SELECT pieceWeightG FROM products") { it.getDouble(1) }.single(), 0.0)
    }

    @Test fun `dania i dziennik zywienia nietkniete`() {
        createSchema(conn, 19)
        exec("INSERT INTO saved_dishes (id,dishName,ingredientsSummary,totalWeightGrams,totalCalories,totalProteinG,totalFatG,totalCarbsG,totalFiberG,totalPotassiumMg,totalMagnesiumMg,totalZincMg,totalSeleniumMcg) VALUES (1,'Kurczak','x',400,800,70,20,60,5,600,80,2.5,20)")
        migrate()
        assertEquals(800, query("SELECT totalCalories FROM saved_dishes") { it.getInt(1) }.single())
    }

    @Test fun `usuniecie rozmowy kasuje kaskadowo wiadomosci, streszczenie i szkic`() {
        createSchema(conn, 19); migrate()
        exec("PRAGMA foreign_keys = ON")
        exec("INSERT INTO kitchen_conversation (id,title,createdAtMs,updatedAtMs,status) VALUES (1,'Rozmowa',1,1,'ACTIVE'), (2,'Inna',1,1,'ACTIVE')")
        exec("INSERT INTO kitchen_message (conversationId,role,text,timestampMs) VALUES (1,'USER','a',1),(1,'ASSISTANT','b',2),(2,'USER','c',3)")
        exec("INSERT INTO kitchen_summary (conversationId,text,coversUpToMessageId,updatedAtMs) VALUES (1,'s',2,1)")
        exec("INSERT INTO kitchen_draft (conversationId,name,ingredientsJson,updatedAtMs) VALUES (1,'d','[]',1)")
        exec("DELETE FROM kitchen_conversation WHERE id = 1")
        assertEquals(1, query("SELECT COUNT(*) FROM kitchen_message") { it.getInt(1) }.single())
        assertEquals(0, query("SELECT COUNT(*) FROM kitchen_summary") { it.getInt(1) }.single())
        assertEquals(0, query("SELECT COUNT(*) FROM kitchen_draft") { it.getInt(1) }.single())
        assertEquals(listOf(2), query("SELECT conversationId FROM kitchen_message") { it.getInt(1) })
    }
}
