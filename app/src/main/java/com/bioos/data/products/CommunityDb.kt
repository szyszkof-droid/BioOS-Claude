package com.bioos.data.products

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.bioos.core.log.BioLog
import com.bioos.domain.products.CommunityProduct
import com.bioos.domain.products.CommunityStore
import com.bioos.domain.products.OffPlParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.FilterInputStream
import java.io.InputStream
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

/**
 * Polska baza społeczności w OSOBNYM, kompaktowym pliku SQLite (`off_pl.db`) z indeksem pełnotekstowym FTS4 po rdzeniach słów (odmiany polskie);
 * literówki łapie ranking w [com.bioos.domain.products.CommunitySearch]. Nie dotyka głównej bazy Room. Import jest jedną transakcją — przerwany
 * import zostawia poprzednie dane bez zmian.
 */
class SqliteCommunityStore(context: Context) : CommunityStore {
    private val appContext = context.applicationContext

    private fun db(): SQLiteDatabase {
        val db = SQLiteDatabase.openOrCreateDatabase(appContext.getDatabasePath("off_pl.db"), null)
        db.execSQL("CREATE TABLE IF NOT EXISTS pl_product (id INTEGER PRIMARY KEY, code TEXT NOT NULL, name TEXT NOT NULL, brand TEXT, kcal REAL NOT NULL, protein REAL NOT NULL, fat REAL NOT NULL, carbs REAL NOT NULL, fiber REAL, sugars REAL, saltG REAL, sodiumMg REAL)")
        db.execSQL("CREATE VIRTUAL TABLE IF NOT EXISTS pl_fts USING fts4(terms)")
        db.execSQL("CREATE TABLE IF NOT EXISTS pl_meta (k TEXT PRIMARY KEY, v TEXT)")
        return db
    }

    override suspend fun count(): Int = withContext(Dispatchers.IO) {
        db().use { d -> d.rawQuery("SELECT COUNT(*) FROM pl_product", null).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 } }
    }

    override suspend fun importedAtMs(): Long? = withContext(Dispatchers.IO) {
        db().use { d -> d.rawQuery("SELECT v FROM pl_meta WHERE k = 'importedAtMs'", null).use { c -> if (c.moveToFirst()) c.getString(0).toLongOrNull() else null } }
    }

    override suspend fun topBrands(limit: Int): List<String> = withContext(Dispatchers.IO) {
        runCatching {
            db().use { d ->
                d.rawQuery("SELECT brand FROM pl_product WHERE brand IS NOT NULL AND brand != '' GROUP BY brand ORDER BY COUNT(*) DESC LIMIT ?", arrayOf(limit.toString())).use { c ->
                    buildList { while (c.moveToNext()) add(c.getString(0)) }
                }
            }
        }.getOrDefault(emptyList())
    }

    override suspend fun all(): List<CommunityProduct> = withContext(Dispatchers.IO) {
        db().use { d ->
            d.rawQuery("SELECT code,name,brand,kcal,protein,fat,carbs,fiber,sugars,saltG,sodiumMg FROM pl_product", null).use { c ->
                buildList(c.count) {
                    fun dbl(i: Int) = if (c.isNull(i)) null else c.getDouble(i)
                    while (c.moveToNext()) add(CommunityProduct(c.getString(0), c.getString(1), c.getString(2), c.getDouble(3), c.getDouble(4), c.getDouble(5), c.getDouble(6), dbl(7), dbl(8), dbl(9), dbl(10)))
                }
            }
        }
    }

    override suspend fun fingerprints(): Map<String, Int> = withContext(Dispatchers.IO) {
        runCatching {
            db().use { d ->
                d.rawQuery("SELECT code,name,brand,kcal,protein,fat,carbs,fiber,sugars,saltG,sodiumMg FROM pl_product", null).use { c ->
                    val out = HashMap<String, Int>()
                    while (c.moveToNext()) {
                        fun dbl(i: Int) = if (c.isNull(i)) null else c.getDouble(i)
                        val p = com.bioos.domain.products.CommunityProduct(c.getString(0), c.getString(1), c.getString(2), c.getDouble(3), c.getDouble(4), c.getDouble(5), c.getDouble(6), dbl(7), dbl(8), dbl(9), dbl(10))
                        out[p.code] = com.bioos.domain.products.ImportDelta.fingerprint(p)
                    }
                    out
                }
            }
        }.getOrDefault(emptyMap())
    }

    override suspend fun meta(key: String): String? = withContext(Dispatchers.IO) {
        runCatching { db().use { d -> d.rawQuery("SELECT v FROM pl_meta WHERE k = ?", arrayOf(key)).use { c -> if (c.moveToFirst()) c.getString(0) else null } } }.getOrNull()
    }

    override suspend fun setMeta(key: String, value: String) = withContext(Dispatchers.IO) {
        runCatching { db().use { d -> d.execSQL("INSERT OR REPLACE INTO pl_meta (k, v) VALUES (?, ?)", arrayOf(key, value)) } }.let { }
    }

    override suspend fun byCode(code: String): CommunityProduct? = withContext(Dispatchers.IO) {
        db().use { d ->
            d.rawQuery("SELECT code,name,brand,kcal,protein,fat,carbs,fiber,sugars,saltG,sodiumMg FROM pl_product WHERE code = ? LIMIT 1", arrayOf(code)).use { c ->
                if (!c.moveToFirst()) null else CommunityProduct(
                    c.getString(0), c.getString(1), c.getString(2), c.getDouble(3), c.getDouble(4), c.getDouble(5), c.getDouble(6),
                    if (c.isNull(7)) null else c.getDouble(7), if (c.isNull(8)) null else c.getDouble(8), if (c.isNull(9)) null else c.getDouble(9), if (c.isNull(10)) null else c.getDouble(10)
                )
            }
        }
    }

    override suspend fun candidates(queryTerms: List<String>, limit: Int): List<CommunityProduct> = withContext(Dispatchers.IO) {
        if (queryTerms.isEmpty()) return@withContext emptyList()
        db().use { d ->
            fun run(match: String): List<CommunityProduct> = d.rawQuery(
                "SELECT p.code,p.name,p.brand,p.kcal,p.protein,p.fat,p.carbs,p.fiber,p.sugars,p.saltG,p.sodiumMg FROM pl_fts f JOIN pl_product p ON p.id = f.docid WHERE pl_fts MATCH ? LIMIT $limit",
                arrayOf(match)
            ).use { c ->
                buildList {
                    while (c.moveToNext()) add(
                        CommunityProduct(
                            c.getString(0), c.getString(1), c.getString(2), c.getDouble(3), c.getDouble(4), c.getDouble(5), c.getDouble(6),
                            if (c.isNull(7)) null else c.getDouble(7), if (c.isNull(8)) null else c.getDouble(8), if (c.isNull(9)) null else c.getDouble(9), if (c.isNull(10)) null else c.getDouble(10)
                        )
                    )
                }
            }
            val safe = queryTerms.map { it.filter { ch -> ch.isLetterOrDigit() } }.filter { it.isNotEmpty() }
            val and = run(safe.joinToString(" ") { "$it*" })
            if (and.isNotEmpty() || safe.size < 2) and else run(safe.joinToString(" OR ") { "$it*" }) // gdy któreś słowo ma literówkę: szerzej
        }
    }

    override suspend fun replaceAll(products: Sequence<CommunityProduct>, nowMs: Long, onProgress: (Int) -> Unit) = withContext(Dispatchers.IO) {
        db().use { d ->
            d.beginTransaction()
            try {
                d.execSQL("DELETE FROM pl_product"); d.execSQL("DELETE FROM pl_fts")
                var n = 0
                for (p in products) {
                    val v = ContentValues().apply {
                        put("code", p.code); put("name", p.name); put("brand", p.brand); put("kcal", p.kcal); put("protein", p.proteinG); put("fat", p.fatG); put("carbs", p.carbsG)
                        put("fiber", p.fiberG); put("sugars", p.sugarsG); put("saltG", p.saltG); put("sodiumMg", p.sodiumMg)
                    }
                    val id = d.insertOrThrow("pl_product", null, v)
                    d.insertOrThrow("pl_fts", null, ContentValues().apply { put("docid", id); put("terms", p.indexTerms()) })
                    if (++n % 2000 == 0) onProgress(n)
                }
                d.execSQL("INSERT OR REPLACE INTO pl_meta (k, v) VALUES ('importedAtMs', ?)", arrayOf(nowMs.toString()))
                d.setTransactionSuccessful()
            } finally {
                d.endTransaction()
            }
            // VACUUM poza transakcją: zwalnia miejsce po poprzednim imporcie
            runCatching { d.execSQL("VACUUM") }
        }
        Unit
    }
}

sealed class CommunityImportState {
    object Idle : CommunityImportState()
    /** [fraction] null = nieznany rozmiar; [stage] opisuje etap (pobieranie/filtrowanie/zapis). */
    data class Running(val stage: String, val fraction: Float?) : CommunityImportState()
    data class Done(val message: String) : CommunityImportState()
    data class Failed(val message: String) : CommunityImportState()
}

/** Strumień z licznikiem odczytanych bajtów (pasek postępu = odczytane / rozmiar pliku skompresowanego). */
class CountingInputStream(inner: InputStream, private val onBytes: (Long) -> Unit) : FilterInputStream(inner) {
    private var total = 0L
    override fun read(): Int = super.read().also { if (it >= 0) { total++; if (total % 1_000_000L == 0L) onBytes(total) } }
    override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) { val before = total; total += it; if (total / 1_000_000L != before / 1_000_000L) onBytes(total) } }
}

/**
 * Import polskiej bazy społeczności w tle (korutyna aplikacji; wymaga żywego procesu — przy ubiciu przez system import zaczyna się od nowa, a poprzednie dane zostają).
 * Źródło: plik z urządzenia (eksport OFF, także już przefiltrowany, .gz lub nie) albo oficjalny eksport pobrany z internetu — TYLKO po jawnej zgodzie użytkownika
 * z pokazanym rozmiarem (> 100 MB).
 */
class CommunityImportService(
    private val store: CommunityStore, private val scope: CoroutineScope,
    private val openFile: (String) -> InputStream?,
    private val client: OkHttpClient = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build(),
    private val clock: () -> Long = System::currentTimeMillis,
    /** Nazwa pliku do pokazania użytkownikowi (np. z providera dokumentów); null = pokazujemy adres. */
    private val displayName: (String) -> String? = { null }
) {
    companion object {
        /** Oficjalny eksport CSV Open Food Facts (cały świat; ok. 1,5 GB skompresowany). Filtr do Polski robimy na telefonie w locie. */
        const val EXPORT_URL = "https://static.openfoodfacts.org/data/en.openfoodfacts.org.products.csv.gz"
        const val LICENSE_TEXT = "Dane: Open Food Facts (openfoodfacts.org), licencja bazy ODbL; zawartość pojedynczych produktów: CC BY-SA. Wkład społeczności — mogą być błędne."
        const val CONSENT_ABOVE_BYTES = 100L * 1024 * 1024
        const val EXPECTED_FILE = "off_pl.tsv.gz"
        /** Instrukcja przygotowania nowego pliku na komputerze (skrypt w repozytorium: tools/build_off_pl.py). */
        const val HOW_TO_PREPARE = "Jak przygotować nowy plik: na komputerze z Pythonem 3.8+ uruchom w folderze projektu „python tools/build_off_pl.py” (pobiera oficjalny eksport Open Food Facts strumieniowo, " +
            "zostawia produkty z Polski i zapisuje tools/out/off_pl.tsv.gz — kilka MB). Skopiuj ten plik na telefon i wskaż go przyciskiem „Importuj z pliku”."
        private const val K_URI = "sourceUri"; private const val K_LABEL = "sourceLabel"; private const val K_HASH = "sourceHash"; private const val K_RESULT = "lastResult"
    }

    /** Co robi „Aktualizuj” — do pokazania w UI. */
    val updateExplanation: String = "„Aktualizuj” ponownie czyta poprzednio wskazany plik (np. po nadpisaniu go nowszą wersją) i podaje, ile produktów doszło, zmieniło się albo zostało bez zmian."

    sealed class UpdateStart {
        object Started : UpdateStart()
        /** Nie da się powtórzyć poprzedniego źródła — UI otwiera wybór pliku z wyjaśnieniem [reason]. */
        data class NeedsFile(val reason: String) : UpdateStart()
    }

    private val _state = MutableStateFlow<CommunityImportState>(CommunityImportState.Idle)
    val state: StateFlow<CommunityImportState> = _state.asStateFlow()
    private val _count = MutableStateFlow<Int?>(null)
    val count: StateFlow<Int?> = _count.asStateFlow()
    private val _importedAt = MutableStateFlow<Long?>(null)
    val importedAt: StateFlow<Long?> = _importedAt.asStateFlow()
    /** Nazwa pliku z ostatniego importu (trwała) i wynik ostatniego importu (trwały) — widać je po restarcie aplikacji. */
    private val _sourceLabel = MutableStateFlow<String?>(null)
    val sourceLabel: StateFlow<String?> = _sourceLabel.asStateFlow()
    private val _lastResult = MutableStateFlow<String?>(null)
    val lastResult: StateFlow<String?> = _lastResult.asStateFlow()
    private var job: Job? = null
    private var lastSource: String? = null

    val store0: CommunityStore get() = store

    fun refreshStatus() {
        scope.launch {
            _count.value = store.count(); _importedAt.value = store.importedAtMs()
            _sourceLabel.value = store.meta(K_LABEL); _lastResult.value = store.meta(K_RESULT)
        }
    }

    /** Rozmiar eksportu do pokazania w oknie zgody (HEAD); null = serwer nie podał. */
    suspend fun exportSizeBytes(): Long? = withContext(Dispatchers.IO) {
        runCatching {
            client.newCall(Request.Builder().url(EXPORT_URL).head().header("User-Agent", OffClient.USER_AGENT).build()).execute().use { it.header("Content-Length")?.toLongOrNull() }
        }.getOrNull()
    }

    fun cancel() { job?.cancel(); _state.value = CommunityImportState.Idle }

    fun importFromUri(uriString: String) {
        lastSource = uriString
        start(uriString) { openFile(uriString)?.let { it to null } ?: error("Nie można otworzyć wybranego pliku (brak dostępu).") }
    }

    /** Pobranie oficjalnego eksportu — wołać wyłącznie po zgodzie użytkownika. */
    fun downloadExport() {
        lastSource = EXPORT_URL
        start(EXPORT_URL) {
            val resp = client.newCall(Request.Builder().url(EXPORT_URL).header("User-Agent", OffClient.USER_AGENT).build()).execute()
            if (!resp.isSuccessful) { resp.close(); error("Serwer Open Food Facts odpowiedział kodem ${resp.code}.") }
            resp.body!!.byteStream() to resp.body!!.contentLength().takeIf { it > 0 }
        }
    }

    /**
     * „Aktualizuj”: powtarza poprzednio wskazany plik (zapamiętany trwale, także po restarcie). Gdy go nie ma, jest niedostępny (usunięty, przeniesiony, wygasł dostęp) albo poprzednim źródłem był
     * pełny eksport 1,5 GB (wymaga osobnej zgody) — zwraca [UpdateStart.NeedsFile] z powodem, a UI otwiera wybór pliku.
     */
    suspend fun update(): UpdateStart {
        val src = store.meta(K_URI) ?: lastSource
            ?: return UpdateStart.NeedsFile("Aplikacja nie pamięta poprzedniego pliku (import był przed tą wersją albo źródło nie zostało zapisane).")
        if (src == EXPORT_URL) return UpdateStart.NeedsFile("Poprzednim źródłem było pobranie całego eksportu (1,5 GB), którego nie powtarzamy bez Twojej zgody.")
        val reachable = withContext(Dispatchers.IO) { runCatching { openFile(src)?.use { true } ?: false }.getOrDefault(false) }
        if (!reachable) return UpdateStart.NeedsFile("Poprzedni plik jest niedostępny (został usunięty, przeniesiony albo aplikacja straciła do niego dostęp).")
        importFromUri(src)
        return UpdateStart.Started
    }

    private fun label(source: String): String = if (source == EXPORT_URL) "oficjalny eksport Open Food Facts (pobranie)" else displayName(source) ?: source.substringAfterLast('/').ifBlank { source }

    private fun start(source: String, open: () -> Pair<InputStream, Long?>) {
        if (_state.value is CommunityImportState.Running) return
        _state.value = CommunityImportState.Running("Otwieranie źródła…", null)
        job = scope.launch(Dispatchers.IO) {
            try {
                val (raw, total) = open()
                val digest = java.security.MessageDigest.getInstance("SHA-256")
                val counted = CountingInputStream(java.security.DigestInputStream(raw, digest)) { read -> if (total != null) _state.update { CommunityImportState.Running("Czytam plik i filtruję produkty z Polski…", (read.toFloat() / total).coerceIn(0f, 1f)) } }
                val stream = counted.buffered().let { b -> b.mark(2); val m0 = b.read(); val m1 = b.read(); b.reset(); if (m0 == 0x1f && m1 == 0x8b) GZIPInputStream(b, 1 shl 16) else b }
                val products = ArrayList<com.bioos.domain.products.CommunityProduct>()
                val stats = stream.bufferedReader(Charsets.UTF_8).use { r ->
                    OffPlParser.parse(r.lineSequence(), { products += it }, { rows ->
                        if (total == null) _state.update { CommunityImportState.Running("Czytam plik i filtruję produkty z Polski… (przeczytano ${rows / 1000} tys. wierszy)", null) }
                    })
                }
                val hash = digest.digest().joinToString("") { "%02x".format(it) }
                finish(source, products, stats, hash)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                BioLog.e("Import polskiej bazy społeczności nie powiódł się: ${e::class.java.simpleName}")
                val msg = when {
                    e is IllegalArgumentException && e.message?.startsWith("To nie jest eksport") == true -> "${e.message} Wskaż plik $EXPECTED_FILE przygotowany skryptem na komputerze."
                    e is java.util.zip.ZipException || e is java.io.EOFException -> "Plik jest uszkodzony albo niekompletny (${e.message ?: e::class.java.simpleName}). Skopiuj go na telefon jeszcze raz."
                    e is SecurityException || e is java.io.FileNotFoundException -> "Brak dostępu do pliku (${e.message ?: "plik niedostępny"}). Wskaż go ponownie."
                    else -> "${e.message ?: e::class.java.simpleName}"
                }
                _state.value = CommunityImportState.Failed("Aktualizacja nie powiodła się: $msg Poprzednie dane zostały bez zmian.")
            }
        }
    }

    /** Zapis po odczycie: ten sam plik = bez zmian; plik bez poprawnych produktów = niepowodzenie (stare dane zostają); inaczej podmiana z bilansem zmian. */
    private suspend fun finish(source: String, products: List<com.bioos.domain.products.CommunityProduct>, stats: com.bioos.domain.products.OffPlStats, hash: String) {
        val name = label(source)
        val had = store.count()
        if (stats.kept == 0) {
            _state.value = CommunityImportState.Failed(
                "Aktualizacja nie powiodła się: w pliku „$name” nie ma żadnego poprawnego produktu z Polski (przeczytano ${stats.rowsRead} wierszy, " +
                    "${stats.skippedOtherCountry} z innych krajów, ${stats.skippedIncomplete} niekompletnych). Wskaż plik $EXPECTED_FILE przygotowany skryptem na komputerze. Poprzednie dane zostały bez zmian."
            )
            return
        }
        if (had > 0 && store.meta(K_HASH) == hash) {
            val msg = "Bez zmian: plik „$name” jest taki sam jak przy poprzednim imporcie ($had produktów)."
            store.setMeta(K_RESULT, msg); _lastResult.value = msg
            _state.value = CommunityImportState.Done(msg)
            return
        }
        _state.value = CommunityImportState.Running("Porównuję z bazą i zapisuję ${products.size} produktów…", null)
        val old = if (had > 0) store.fingerprints() else emptyMap()
        val delta = com.bioos.domain.products.ImportDelta.between(old, products.associate { it.code to com.bioos.domain.products.ImportDelta.fingerprint(it) })
        store.replaceAll(products.asSequence(), clock())
        store.setMeta(K_URI, source); store.setMeta(K_LABEL, name); store.setMeta(K_HASH, hash)
        val msg = (if (had > 0) "Zaktualizowano z pliku „$name”: ${delta.text()}. Razem ${store.count()} produktów." else "Zaimportowano z pliku „$name”: ${store.count()} produktów") +
            " (pominięto ${stats.skippedIncomplete} bez kompletnych wartości odżywczych)."
        store.setMeta(K_RESULT, msg)
        _count.value = store.count(); _importedAt.value = store.importedAtMs(); _sourceLabel.value = name; _lastResult.value = msg
        _state.value = CommunityImportState.Done(msg)
    }
}
