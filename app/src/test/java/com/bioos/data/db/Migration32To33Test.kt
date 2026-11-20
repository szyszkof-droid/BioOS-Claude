package com.bioos.data.db

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.io.File
import java.sql.Connection
import java.sql.DriverManager

/** Migracja 32→33 (pełny USDA jako tabela referencyjna `usda_food`): schemat = `33.json`; istniejące tabele i dane NIETKNIĘTE (tylko CREATE). */
class Migration32To33Test {
    private val schemaDir = File("schemas/com.bioos.data.db.BioDatabase")
    private lateinit var conn: Connection

    @Before fun setUp() { conn = DriverManager.getConnection("jdbc:sqlite::memory:") }
    @After fun tearDown() = conn.close()

    private fun createSchema(c: Connection, version: Int) {
        val entities = JSONObject(File(schemaDir, "$version.json").readText()).getJSONObject("database").getJSONArray("entities")
        for (i in 0 until entities.length()) {
            val e = entities.getJSONObject(i); val table = e.getString("tableName")
            c.createStatement().use { it.execute(e.getString("createSql").replace("\${TABLE_NAME}", table)) }
            val indices = e.optJSONArray("indices") ?: continue
            for (j in 0 until indices.length()) c.createStatement().use { it.execute(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table)) }
        }
    }

    private fun exec(sql: String) = conn.createStatement().use { it.execute(sql) }
    private fun count(sql: String) = conn.createStatement().use { st -> st.executeQuery(sql).use { it.next(); it.getInt(1) } }

    private fun fingerprint(c: Connection): Map<String, List<String>> {
        fun rows(sql: String, fmt: (java.sql.ResultSet) -> String): List<String> = c.createStatement().use { st -> st.executeQuery(sql).use { rs -> buildList { while (rs.next()) add(fmt(rs)) } } }
        val tables = rows("SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' ORDER BY name") { it.getString(1) }
        return tables.associateWith { t -> rows("PRAGMA table_info(`$t`)") { "col ${it.getString("name")} ${it.getString("type")} notnull=${it.getInt("notnull")} pk=${it.getInt("pk")} dflt=${it.getString("dflt_value")}" } } +
            mapOf("#indexy" to rows("SELECT name FROM sqlite_master WHERE type='index' AND name NOT LIKE 'sqlite_%' ORDER BY name") { it.getString(1) })
    }

    @Test fun `schemat po migracji jest identyczny ze schematem 33`() {
        createSchema(conn, 32); MigrationSql.V32_TO_V33.forEach { exec(it) }
        val expected = DriverManager.getConnection("jdbc:sqlite::memory:").use { c -> createSchema(c, 33); fingerprint(c) }
        assertEquals(expected, fingerprint(conn))
    }

    @Test fun `istniejace dane zostaja, nowa tabela jest pusta`() {
        createSchema(conn, 32)
        exec("INSERT INTO products (name, aliases, kcal100, protein100, fat100, carbs100, source, confirmed, createdAtMs, updatedAtMs, pieceWeightDefault, pieceWeightAi, portionBased) VALUES ('Jajko', '', 143, 12.6, 9.5, 0.7, 'OWN', 1, 1, 1, 0, 0, 0)")
        MigrationSql.V32_TO_V33.forEach { exec(it) }
        assertEquals(1, count("SELECT COUNT(*) FROM products")); assertEquals(0, count("SELECT COUNT(*) FROM usda_food"))
    }

    @Test fun `migracja jest idempotentna`() {
        createSchema(conn, 32)
        repeat(2) { MigrationSql.V32_TO_V33.forEach { exec(it) } }
        assertEquals(1, count("SELECT COUNT(*) FROM sqlite_master WHERE name = 'usda_food'"))
    }
}
