package com.bioos.data.products

import com.bioos.domain.products.FdcImporter
import com.bioos.domain.products.ProductSource
import com.bioos.domain.products.UsdaRule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile

/** Pliki CSV USDA FoodData Central udostępnione do odczytu (linia po linii). [close] sprząta plik tymczasowy. */
interface FdcFiles : AutoCloseable {
    fun foodLines(): Sequence<String>
    fun nutrientLines(): Sequence<String>
    /** Plik porcji (domyślne wagi sztuk); pusty, gdy źródło go nie ma. */
    fun portionLines(): Sequence<String> = emptySequence()
}

/** Źródło plików USDA (pobranie z internetu albo, w testach, atrapa). Błąd = komunikat po polsku, nic nie jest importowane. */
fun interface FdcSource {
    suspend fun open(): Result<FdcFiles>
}

/**
 * Pobiera publiczny plik USDA FoodData Central „SR Legacy” (CSV, ok. 6 MB, bez klucza API) do pamięci podręcznej aplikacji.
 * Do USDA nie wysyłamy żadnych danych. Adres to stała — gdyby USDA go zmieniło, import zgłosi błąd (nie zastępujemy go niczym innym).
 */
class UsdaDownloader(
    private val cacheDir: File,
    private val client: OkHttpClient = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
) : FdcSource {
    companion object {
        const val URL = "https://fdc.nal.usda.gov/fdc-datasets/FoodData_Central_sr_legacy_food_csv_2018-04.zip"
    }

    override suspend fun open(): Result<FdcFiles> = withContext(Dispatchers.IO) {
        runCatching {
            val tmp = File(cacheDir, "usda_sr_legacy.zip")
            val req = Request.Builder().url(URL).header("User-Agent", OffClient.USER_AGENT).build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("Serwer USDA odpowiedział kodem ${resp.code}.")
                resp.body!!.byteStream().use { input -> tmp.outputStream().use { input.copyTo(it) } }
            }
            val zip = ZipFile(tmp)
            fun entry(suffix: String) = zip.entries().asSequence().firstOrNull { it.name.endsWith(suffix) && !it.isDirectory }
                ?: error("W pobranym pliku USDA nie ma $suffix.")
            val food = entry("/food.csv") ?: entry("food.csv"); val nut = entry("food_nutrient.csv")
            val portion = zip.entries().asSequence().firstOrNull { it.name.endsWith("food_portion.csv") && !it.isDirectory }
            object : FdcFiles {
                override fun foodLines() = zip.getInputStream(food).bufferedReader().lineSequence()
                override fun nutrientLines() = zip.getInputStream(nut).bufferedReader().lineSequence()
                override fun portionLines() = portion?.let { zip.getInputStream(it).bufferedReader().lineSequence() } ?: emptySequence()
                override fun close() { runCatching { zip.close() }; runCatching { tmp.delete() } }
            }
        }
    }
}

data class ImportOutcome(val added: Int, val updated: Int, val unmatched: List<UsdaRule>, val incomplete: List<UsdaRule>)

sealed class ImportResult {
    data class Done(val outcome: ImportOutcome) : ImportResult()
    data class Failed(val message: String) : ImportResult()
}

/**
 * Import bazy startowej (USDA). Wstawia/odświeża WYŁĄCZNIE produkty ze źródłem USDA: produkty własne, z etykiety i z Open Food Facts nie są
 * nigdy zmieniane ani usuwane. Ponowny import aktualizuje liczby produktów USDA o tej samej nazwie (waga sztuki ustawiona przez użytkownika zostaje).
 */
class StarterImportService(private val store: ProductStore, private val source: FdcSource, private val clock: () -> Long = System::currentTimeMillis) {
    suspend fun import(): ImportResult {
        val files = source.open().getOrElse {
            return ImportResult.Failed("Nie udało się pobrać danych USDA (${it.message ?: "błąd sieci"}). Nic nie zostało zaimportowane.")
        }
        return files.use {
            val built = runCatching { FdcImporter.build(files.foodLines(), files.nutrientLines(), portionLines = files.portionLines()) }.getOrElse { e ->
                return@use ImportResult.Failed("Plik USDA ma nieoczekiwany format: ${e.message}. Nic nie zostało zaimportowane.")
            }
            val existing = store.observeAll().first()
                .filter { it.source == ProductSource.USDA || it.source == ProductSource.USDA_EDITED }
                .associateBy { it.name }
            var added = 0; var updated = 0
            for (p in built.products) {
                val old = existing[p.name]
                if (old == null) { store.insert(p, clock()); added++ }
                else {
                    // waga sztuki ustawiona przez użytkownika (nie domyślna) zostaje; domyślna z USDA jest odświeżana
                    // ręczna waga zostaje zawsze; szacunek AI zostaje tylko, gdy USDA nie ma własnej wagi (wtedy domyślna z USDA go zastępuje)
                    val keepAi = old.pieceWeightAi && p.pieceWeightG == null
                    val keep = (old.pieceWeightG != null && !old.pieceWeightDefault && !old.pieceWeightAi &&
                        !com.bioos.domain.kitchen.AssumedCulinaryMeasures.isImplausibleStoredPieceWeight(old)) || keepAi
                    // Preserve confirmed corrections. Untouched reference macros still follow the source.
                    val reference = old.source == ProductSource.USDA
                    val next = old.copy(
                        cupG = old.cupG ?: p.cupG, tbspG = old.tbspG ?: p.tbspG,
                        tspG = old.tspG ?: p.tspG, densityGPerMl = old.densityGPerMl ?: p.densityGPerMl,
                        pieceWeightG = if (keep) old.pieceWeightG else p.pieceWeightG,
                        pieceWeightDefault = !keep && p.pieceWeightDefault,
                        pieceWeightAi = keep && old.pieceWeightAi,
                        micro = p.micro + old.micro,
                        nutrients = old.nutrients.copy(
                            kcal = if (reference) p.nutrients.kcal else old.nutrients.kcal,
                            proteinG = if (reference) p.nutrients.proteinG else old.nutrients.proteinG,
                            carbsG = if (reference) p.nutrients.carbsG else old.nutrients.carbsG,
                            fatG = if (reference) p.nutrients.fatG else old.nutrients.fatG,
                            fiberG = old.nutrients.fiberG ?: p.nutrients.fiberG,
                            sodiumMg = old.nutrients.sodiumMg ?: p.nutrients.sodiumMg,
                            potassiumMg = old.nutrients.potassiumMg ?: p.nutrients.potassiumMg,
                            magnesiumMg = old.nutrients.magnesiumMg ?: p.nutrients.magnesiumMg,
                            zincMg = old.nutrients.zincMg ?: p.nutrients.zincMg,
                            seleniumMcg = old.nutrients.seleniumMcg ?: p.nutrients.seleniumMcg,
                            vitaminDIu = old.nutrients.vitaminDIu ?: p.nutrients.vitaminDIu,
                            omega3Mg = old.nutrients.omega3Mg ?: p.nutrients.omega3Mg
                        )
                    )
                    if (store.compareAndUpdate(old, next, clock())) updated++
                }
            }
            ImportResult.Done(ImportOutcome(added, updated, built.unmatched, built.incomplete))
        }
    }
}
