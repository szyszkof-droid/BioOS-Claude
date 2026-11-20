package com.bioos.data.db

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.io.File
import java.sql.Connection
import java.sql.DriverManager

/**
 * Migracja 31→32 (przepisy osobno od dań): schemat = `32.json`; dania z krokami (i dania powiązane z rozmowami Kuchni) KOPIOWANE do `recipes`,
 * dania zostają bez zmian (poza `sourceRecipeId`), rozmowy wskazują na kopię; nic nie jest usuwane.
 */
class Migration31To32Test {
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

    private fun migrate() = MigrationSql.V31_TO_V32.forEach { exec(it) }

    private fun dish(id: Int, name: String, steps: String, ingredients: String?) = exec(
        "INSERT INTO saved_dishes (id, dishName, ingredientsSummary, totalWeightGrams, totalCalories, totalProteinG, totalFatG, totalCarbsG, totalFiberG, totalPotassiumMg, totalMagnesiumMg, totalZincMg, totalSeleniumMcg, steps, ingredientsJson, portions, prepMinutes, favorite, notes, tags, origin) " +
            "VALUES ($id, '$name', 'x', 300, 500, 30, 20, 40, 0, 0, 0, 0, 0, '$steps', ${ingredients?.let { "'$it'" } ?: "NULL"}, 2, 25, 1, 'n', 'a,b', 'PASTE')"
    )

    @Test fun `schemat po migracji jest identyczny ze schematem 32`() {
        createSchema(conn, 31); migrate()
        val expected = DriverManager.getConnection("jdbc:sqlite::memory:").use { c -> createSchema(c, 32); fingerprint(c) }
        assertEquals(expected, fingerprint(conn))
    }

    @Test fun `dania z krokami sa kopiowane do przepisow, nic nie ginie, danie dostaje sourceRecipeId`() {
        createSchema(conn, 31)
        val ing = """[{"productId":1,"name":"Jajko","grams":120.0}]"""
        dish(1, "Omlet", "Rozbij jajka.\nSmaż.", ing)
        dish(2, "Zwykle danie", "", ing)
        dish(3, "Stare z krokami bez skladnikow", "Krok 1", null)
        migrate()
        assertEquals(3, query("SELECT COUNT(*) FROM saved_dishes") { it.getInt(1) }.single())                    // dania nietknięte
        assertEquals(listOf("Omlet", "Stare z krokami bez skladnikow"), query("SELECT name FROM recipes ORDER BY legacyDishId") { it.getString(1) })
        val r = query("SELECT ingredientsJson, steps, prepMinutes, portions, notes, tags, origin, favorite, status, legacyDishId FROM recipes WHERE legacyDishId = 1") {
            listOf(it.getString(1), it.getString(2), it.getInt(3), it.getInt(4), it.getString(5), it.getString(6), it.getString(7), it.getInt(8), it.getString(9), it.getInt(10)).joinToString("|")
        }.single()
        assertEquals("$ing|Rozbij jajka.\nSmaż.|25|2|n|a,b|PASTE|1|READY|1", r)                                      // składniki w formacie zgodnym wstecz — skopiowane bez zmian
        assertEquals("[]", query("SELECT ingredientsJson FROM recipes WHERE legacyDishId = 3") { it.getString(1) }.single())
        val links = query("SELECT id, sourceRecipeId IS NULL FROM saved_dishes ORDER BY id") { "${it.getInt(1)}:${it.getInt(2)}" }
        assertEquals(listOf("1:0", "2:1", "3:0"), links)                                                          // dania z kopią mają link, zwykłe nie
    }

    @Test fun `rozmowy powiazane z przepisem wskazuja na kopie, takze gdy danie nie mialo krokow`() {
        createSchema(conn, 31)
        dish(1, "Omlet", "Krok", """[{"productId":1,"name":"Jajko","grams":100.0}]""")
        dish(2, "Danie bez krokow", "", """[{"productId":2,"name":"Ryz","grams":100.0}]""")
        exec("INSERT INTO kitchen_conversation (id, title, createdAtMs, updatedAtMs, status, recipeId) VALUES (10, 'a', 1, 1, 'ACTIVE', 1)")
        exec("INSERT INTO kitchen_conversation (id, title, createdAtMs, updatedAtMs, status, recipeId) VALUES (11, 'b', 1, 1, 'ACTIVE', 2)")
        exec("INSERT INTO kitchen_conversation (id, title, createdAtMs, updatedAtMs, status, recipeId) VALUES (12, 'c', 1, 1, 'ACTIVE', NULL)")
        migrate()
        val byLegacy = query("SELECT legacyDishId, id FROM recipes") { it.getInt(1) to it.getInt(2) }.toMap()
        assertEquals(setOf(1, 2), byLegacy.keys)                                                                  // danie bez kroków skopiowane, bo miało rozmowę
        val conv = query("SELECT id, recipeId FROM kitchen_conversation ORDER BY id") { it.getInt(1) to it.getObject(2)?.let { v -> (v as Number).toInt() } }
        assertEquals(listOf(10 to byLegacy[1], 11 to byLegacy[2], 12 to null), conv)
    }

    @Test fun `pusta baza i baza bez krokow migruja sie bez bledu`() {
        createSchema(conn, 31); migrate()
        assertEquals(0, query("SELECT COUNT(*) FROM recipes") { it.getInt(1) }.single())
    }
}
