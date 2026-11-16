package com.bioos.data.db

import com.bioos.domain.strength.ExerciseCatalog
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.sql.Connection
import java.sql.DriverManager

/**
 * Test migracji 11→12 na JVM: schemat v11 z `11.json`, migracja z [MigrationSql.v11ToV12], porównanie ze schematem `12.json`
 * oraz mapowanie nazw zapisanych w historii na stałe ID ćwiczeń (bez gubienia danych i bez zgadywania).
 */
class Migration11To12Test {

    private val schemaDir = File("schemas/com.bioos.data.db.BioDatabase")
    private lateinit var conn: Connection

    @Before
    fun setUp() {
        conn = DriverManager.getConnection("jdbc:sqlite::memory:")
        conn.createStatement().use { it.execute("PRAGMA foreign_keys = ON") }
    }

    @After
    fun tearDown() = conn.close()

    private fun createSchema(c: Connection, version: Int) {
        val entities = JSONObject(File(schemaDir, "$version.json").readText())
            .getJSONObject("database").getJSONArray("entities")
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
            val cols = rows("PRAGMA table_info(`$t`)") { "col ${it.getString("name")} ${it.getString("type")} notnull=${it.getInt("notnull")} pk=${it.getInt("pk")} dflt=${it.getString("dflt_value")}" }
            val fks = rows("PRAGMA foreign_key_list(`$t`)") { "fk ${it.getString("from")}->${it.getString("table")}.${it.getString("to")} del=${it.getString("on_delete")}" }
            val idxNames = rows("PRAGMA index_list(`$t`)") { it.getString("name") + "|" + it.getString("origin") }
                .filter { it.endsWith("|c") }.map { it.substringBefore('|') }.sorted()
            val idx = idxNames.map { n -> "idx $n(" + rows("PRAGMA index_info(`$n`)") { it.getString("name") }.joinToString(",") + ")" }
            cols + fks + idx
        }
    }

    private fun migrate() = MigrationSql.v11ToV12().forEach { exec(it) }

    private fun insertSession() =
        exec("INSERT INTO workout_sessions (id,type,startedAtMs,endedAtMs,totalDistanceMeters,notes) VALUES (1,'STRENGTH',1000,2000,0.0,'a')")

    private fun insertSet(id: Int, name: String, kg: Double = 50.0) =
        exec("INSERT INTO strength_sets (id,sessionId,exerciseName,weightKg,reps,rir,restSecondsBeforeSet,peakBpm,startBpm,hrr60DropBpm,timestampMs) VALUES ($id,1,'${name.replace("'", "''")}',$kg,8,2,120,150,90,NULL,${1500 + id})")

    private fun ids() = query("SELECT id, exerciseId FROM strength_sets ORDER BY id") { it.getInt(1) to it.getString(2) }

    @Test
    fun `schemat po migracji jest identyczny ze schematem 12`() {
        createSchema(conn, 11)
        migrate()
        val expected = DriverManager.getConnection("jdbc:sqlite::memory:").use { c ->
            createSchema(c, 12)
            fingerprint(c)
        }
        assertEquals(expected, fingerprint(conn))
    }

    @Test
    fun `nazwy z katalogu i dawne aliasy dostaja ID, reszta zostaje wlasna (NULL)`() {
        createSchema(conn, 11)
        insertSession()
        insertSet(1, "Wyciskanie hantli na ławce")
        insertSet(2, "Martwy ciąg rumuński (RDL)")
        insertSet(3, "Przysiad ze sztangą")
        insertSet(4, "Box Squat płytki do ławki (Bezpieczne kolana)")
        insertSet(5, "Moje własne ćwiczenie")
        insertSet(6, "Przysiad")                 // zbyt ogólne — NIE zgadujemy
        insertSet(7, "wyciskanie")               // podciąg — NIE mapujemy
        insertSet(8, "Allahy / Spięcia brzucha")

        migrate()

        assertEquals(
            listOf(1 to "bench_db", 2 to "rdl_bb", 3 to "squat_bb", 4 to "box_squat", 5 to null, 6 to null, 7 to null, 8 to "cable_crunch"),
            ids()
        )
    }

    @Test
    fun `wielkosc liter ASCII nie ma znaczenia, nazwy zostaja nietkniete`() {
        createSchema(conn, 11)
        insertSession()
        insertSet(1, "wyciskanie sztangi leżąc")
        insertSet(2, "PODCIĄGANIE NA DRĄŻKU".replace("Ą", "ą").replace("Ż", "ż")) // wielkie litery ASCII, polskie małe
        migrate()
        assertEquals("bench_bb", ids()[0].second)
        // nazwa pozostaje dokładnie taka, jak ją zapisano (dane nie są nadpisywane)
        assertEquals("wyciskanie sztangi leżąc", query("SELECT exerciseName FROM strength_sets WHERE id = 1") { it.getString(1) }.single())
    }

    @Test
    fun `pozostale kolumny serii i inne tabele nie sa ruszane`() {
        createSchema(conn, 11)
        insertSession()
        insertSet(1, "Wyciskanie sztangi leżąc", 82.5)
        exec("INSERT INTO body_metrics (id,timestampMs,weightKg,waistCm,chestCm,bicepsCm,morningRestingBpm,morningRmssdMs) VALUES (1,1,78.0,84.0,100.0,35.0,60,45.0)")
        migrate()
        val row = query("SELECT weightKg, reps, rir, restSecondsBeforeSet, peakBpm, timestampMs FROM strength_sets WHERE id = 1") {
            listOf(it.getDouble(1), it.getInt(2).toDouble(), it.getInt(3).toDouble(), it.getInt(4).toDouble(), it.getInt(5).toDouble(), it.getLong(6).toDouble())
        }.single()
        assertEquals(listOf(82.5, 8.0, 2.0, 120.0, 150.0, 1501.0), row)
        assertEquals(1, query("SELECT COUNT(*) FROM body_metrics") { it.getInt(1) }.single())
        assertEquals(1, query("SELECT COUNT(*) FROM workout_sessions") { it.getInt(1) }.single())
    }

    @Test
    fun `migracja dziala na pustej bazie i nowe wiersze moga miec ID lub NULL`() {
        createSchema(conn, 11)
        migrate()
        insertSession()
        exec("INSERT INTO strength_sets (sessionId,exerciseName,weightKg,reps,rir,restSecondsBeforeSet,timestampMs,exerciseId) VALUES (1,'X',1.0,1,1,1,1,'bench_bb')")
        exec("INSERT INTO strength_sets (sessionId,exerciseName,weightKg,reps,rir,restSecondsBeforeSet,timestampMs) VALUES (1,'Y',1.0,1,1,1,2)")
        assertEquals(listOf("bench_bb", null), query("SELECT exerciseId FROM strength_sets ORDER BY id") { it.getString(1) })
        assertNull(ids().last().second)
    }

    @Test
    fun `kazdy alias z katalogu ma polecenie migracji, a SQL jest odporny na apostrofy`() {
        val statements = MigrationSql.v11ToV12()
        assertTrue(statements.size >= 2 + ExerciseCatalog.all.size)
        createSchema(conn, 11)
        insertSession()
        insertSet(1, "Przysiad 'testowy'") // apostrof w nazwie własnej nie psuje zapytań
        migrate()
        assertNull(ids().single().second)
    }
}
