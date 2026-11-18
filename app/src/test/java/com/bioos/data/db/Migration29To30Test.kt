package com.bioos.data.db

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.io.File
import java.sql.Connection
import java.sql.DriverManager

/** Migracja 29→30 (miary domowe produktu: szklanka/łyżka/łyżeczka i gęstość): schemat = `30.json`; istniejące produkty zachowane, nowe kolumny = NULL. */
class Migration29To30Test {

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

    private fun migrate() = MigrationSql.V29_TO_V30.forEach { exec(it) }

    @Test fun `schemat po migracji jest identyczny ze schematem 30`() {
        createSchema(conn, 29); migrate()
        val expected = DriverManager.getConnection("jdbc:sqlite::memory:").use { c -> createSchema(c, 30); fingerprint(c) }
        assertEquals(expected, fingerprint(conn))
    }

    @Test fun `istniejacy produkt zachowany, miary domowe puste`() {
        createSchema(conn, 29)
        exec("INSERT INTO products (id,name,barcode,kcal100,protein100,fat100,carbs100,source,createdAtMs,updatedAtMs,pieceWeightG) VALUES (1,'Jajko','4006381333931',140,12,10,1,'OWN',1,1,55)")
        migrate()
        assertEquals(listOf("Jajko|55.0|true"), query("SELECT name, pieceWeightG, cupG IS NULL AND tbspG IS NULL AND tspG IS NULL AND densityGPerMl IS NULL FROM products WHERE id=1") { "${it.getString(1)}|${it.getDouble(2)}|${it.getInt(3) == 1}" })
    }
}
