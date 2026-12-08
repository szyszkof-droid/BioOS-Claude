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
class Migration22To23Test {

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

    private fun migrate() = MigrationSql.V22_TO_V23.forEach { exec(it) }

    @Test fun `schemat po migracji jest identyczny ze schematem 23`() {
        createSchema(conn, 22)
        migrate()
        val expected = DriverManager.getConnection("jdbc:sqlite::memory:").use { c -> createSchema(c, 23); fingerprint(c) }
        assertEquals(expected, fingerprint(conn))
    }

    @Test fun `istniejacy produkt zachowany, waga sztuki bez zmian, znacznik domyslnej = 0`() {
        createSchema(conn, 22)
        exec("INSERT INTO products (id,name,barcode,kcal100,protein100,fat100,carbs100,source,createdAtMs,updatedAtMs,pieceWeightG) VALUES (1,'Jajko','4006381333931',140,12,10,1,'OWN',1,1,55)")
        migrate()
        assertEquals(listOf("Jajko", 55.0, 0), query("SELECT name, pieceWeightG, pieceWeightDefault FROM products") { listOf(it.getString(1), it.getDouble(2), it.getInt(3)) }.single())
        exec("UPDATE products SET pieceWeightDefault = 1 WHERE id = 1")
        assertEquals(1, query("SELECT pieceWeightDefault FROM products") { it.getInt(1) }.single())
    }
}
