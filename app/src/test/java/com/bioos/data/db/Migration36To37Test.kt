package com.bioos.data.db

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.io.File
import java.sql.Connection
import java.sql.DriverManager

/** Migracja 36→37: `kitchen_draft.optionsJson` (opcje pozycji „do wyboru”). Schemat = `37.json`, istniejące szkice zostają, nowa kolumna = ''. */
class Migration36To37Test {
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
    private fun fingerprint(c: Connection): Map<String, List<String>> {
        fun rows(sql: String, fmt: (java.sql.ResultSet) -> String): List<String> = c.createStatement().use { st -> st.executeQuery(sql).use { rs -> buildList { while (rs.next()) add(fmt(rs)) } } }
        val tables = rows("SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' ORDER BY name") { it.getString(1) }
        return tables.associateWith { t -> rows("PRAGMA table_info(`$t`)") { "col ${it.getString("name")} ${it.getString("type")} notnull=${it.getInt("notnull")} pk=${it.getInt("pk")} dflt=${it.getString("dflt_value")}" } }
    }

    @Test fun `schemat po migracji jest identyczny ze schematem 37`() {
        createSchema(conn, 36); MigrationSql.V36_TO_V37.forEach { exec(it) }
        val expected = DriverManager.getConnection("jdbc:sqlite::memory:").use { c -> createSchema(c, 37); fingerprint(c) }
        assertEquals(expected, fingerprint(conn))
    }

    @Test fun `istniejacy szkic zostaje, opcje puste`() {
        createSchema(conn, 36)
        exec("INSERT INTO kitchen_conversation (id, title, createdAtMs, updatedAtMs, status) VALUES (1, 'Rozmowa', 1, 1, 'ACTIVE')")
        exec("INSERT INTO kitchen_draft (conversationId, name, ingredientsJson, cookedWeightG, portions, updatedAtMs, steps) VALUES (1, 'Omlet', '[]', NULL, 2, 1, '')")
        MigrationSql.V36_TO_V37.forEach { exec(it) }
        conn.createStatement().use { st -> st.executeQuery("SELECT name, portions, optionsJson FROM kitchen_draft").use { rs -> rs.next(); assertEquals("Omlet", rs.getString(1)); assertEquals(2, rs.getInt(2)); assertEquals("", rs.getString(3)) } }
    }
}
