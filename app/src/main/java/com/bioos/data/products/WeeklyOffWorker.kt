package com.bioos.data.products

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequest
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.bioos.BioOsApp
import com.bioos.domain.products.CommunityProduct
import com.bioos.domain.products.DataQuality
import com.bioos.domain.products.Ean
import com.bioos.domain.products.OffParser
import com.bioos.domain.products.OffResult
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

internal data class OffDay(val name: String, val start: Long, val end: Long)

internal object OffChanges {
    private val fileName = Regex("""openfoodfacts_products_(\d{10})_(\d{10})\.json\.gz""")

    fun manifest(text: String): List<OffDay> = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.map {
        val match = requireNotNull(fileName.matchEntire(it)) { "Nieznany format indeksu OFF." }
        OffDay(it, match.groupValues[1].toLong(), match.groupValues[2].toLong()).also { day -> require(day.start < day.end) }
    }.distinct().sortedBy { it.end }.toList().also { require(it.isNotEmpty()) }

    /** Raw exports can carry only the new nutrition schema, while API v2 supplies nutriments. */
    fun product(line: String): CommunityProduct? {
        if (!line.contains("en:poland")) return null
        val p = JSONObject(line)
        val countries = p.optJSONArray("countries_tags") ?: return null
        if ((0 until countries.length()).none { countries.optString(it) == "en:poland" }) return null
        val code = p.optString("code")
        if (Ean.error(code) != null || p.optString("product_name_pl").isBlank() && p.optString("product_name").isBlank()) return null
        if (p.optJSONObject("nutriments")?.has("proteins_100g") != true) {
            val sets = p.optJSONObject("nutrition")?.optJSONArray("input_sets") ?: return null
            // Use one complete label per 100 g/ml, as sold. Never mix portions or prepared data.
            for (i in 0 until sets.length()) {
                val set = sets.optJSONObject(i) ?: continue
                if (set.optString("preparation") != "as_sold" || set.optString("per") !in listOf("100g", "100ml")) continue
                val values = set.optJSONObject("nutrients") ?: continue
                val flat = JSONObject()
                for (key in listOf("energy-kcal", "energy-kj", "proteins", "fat", "carbohydrates", "fiber", "sugars", "salt", "sodium")) {
                    val entry = values.optJSONObject(key) ?: continue
                    val unit = entry.optString("unit")
                    val target = when (key) { "energy-kcal" -> "kcal"; "energy-kj" -> "kJ"; else -> "g" }
                    val factor = when { unit == target -> 1.0; target == "g" && unit == "mg" -> 0.001; else -> continue }
                    val value = entry.optDouble("value", entry.optDouble("value_computed"))
                    if (value.isFinite() && value >= 0) flat.put((if (key == "energy-kj") "energy" else key) + "_100g", value * factor)
                }
                if (listOf("proteins", "fat", "carbohydrates").all { flat.has(it + "_100g") } &&
                    (flat.has("energy-kcal_100g") || flat.has("energy_100g"))) {
                    p.put("nutriments", flat)
                    break
                }
            }
        }
        val found = (OffParser.fromProduct(code, p) as? OffResult.Found)?.product ?: return null
        val n = found.nutrients
        val raw = p.getJSONObject("nutriments")
        val tags = p.optJSONArray("categories_tags")
        val quality = when {
            (p.optJSONArray("data_quality_errors_tags")?.length() ?: 0) > 0 -> CommunityProduct.QUALITY_DQ
            !DataQuality.atwaterConsistent(n) -> CommunityProduct.QUALITY_INCONSISTENT
            else -> CommunityProduct.QUALITY_OK
        }
        return CommunityProduct(code, found.name, found.brand, n.kcal, n.proteinG, n.fatG, n.carbsG, n.fiberG,
            raw.optDouble("sugars_100g").takeIf { it.isFinite() }, raw.optDouble("salt_100g").takeIf { it.isFinite() },
            n.sodiumMg, tags?.let { (0 until it.length()).joinToString(",") { i -> it.optString(i) } }.orEmpty(), quality,
            p.optInt("unique_scans_n"))
    }
}

class WeeklyOffWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    companion object {
        private const val BASE = "https://static.openfoodfacts.org/data/delta/"
        fun schedule(context: Context) {
            val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).setRequiresBatteryNotLow(true).build()
            val work = PeriodicWorkRequest.Builder(WeeklyOffWorker::class.java, 7, TimeUnit.DAYS).setConstraints(constraints).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork("gpt-off-pl-weekly", ExistingPeriodicWorkPolicy.KEEP, work)
        }
    }

    @Volatile private var active: okhttp3.Call? = null
    override fun onStopped() { active?.cancel() }

    override fun doWork(): Result = runBlocking {
        val service = (applicationContext as BioOsApp).communityImport
        val store = service.store0 as SqliteCommunityStore
        val client = OkHttpClient.Builder().readTimeout(35, TimeUnit.SECONDS).callTimeout(4, TimeUnit.MINUTES).build()
        fun download(file: String): okhttp3.Response {
            val call = client.newCall(Request.Builder().url(BASE + file).header("User-Agent", OffClient.USER_AGENT).build())
            active = call
            if (isStopped) throw IOException("Przerwano pobieranie")
            return call.execute().also { if (!it.isSuccessful) { it.close(); throw IOException("HTTP ${it.code}") } }
        }
        try {
            val days = download("index.txt").use { OffChanges.manifest(it.body!!.string()) }
            val baseImport = store.importedAtMs()
            var previous = store.meta("delta.through")?.toLongOrNull()
            val snapshot = store.meta("off.snapshot_date")?.let { runCatching { LocalDate.parse(it).atStartOfDay(ZoneOffset.UTC).toEpochSecond() }.getOrNull() }
            var through = previous ?: snapshot ?: 0L
            val pending = days.filter { it.end > through }
            var processed = 0
            for ((index, day) in pending.withIndex()) {
                store.setMeta("delta.status", "Aktualizuję katalog OFF. Paczka ${index + 1} z ${pending.size}.")
                service.refreshStatus()
                val products = LinkedHashMap<String, CommunityProduct>()
                download(day.name).use { response ->
                    GZIPInputStream(response.body!!.byteStream(), 64 * 1024).bufferedReader().useLines { lines ->
                        lines.forEach { line ->
                            if (isStopped) throw IOException("Przerwano pobieranie")
                            OffChanges.product(line)?.let { products[it.code] = it }
                        }
                    }
                }
                if (isStopped) throw IOException("Przerwano aktualizację")
                store.applyDay(products.values, day.end, previous, baseImport, day.start > through)
                processed += products.size
                android.util.Log.i("BioOS-OFF", "Paczka ${day.end}: ${products.size} produktów PL")
                previous = day.end
                through = day.end
            }
            val date = java.time.Instant.ofEpochSecond(through).atZone(ZoneOffset.UTC).toLocalDate()
            val formattedDate = com.bioos.domain.format.PolishDates.format(date)
            val gap = if (store.meta("delta.gap") == "1") " Starsze zmiany są poza archiwum OFF. Pełny katalog można zaimportować z pliku." else ""
            store.setMeta("delta.status", "Uwzględniono zmiany OFF do $formattedDate.$gap")
            android.util.Log.i("BioOS-OFF", "Aktualizacja zakończona: $date, paczki=${pending.size}, wpisy=$processed")
            Result.success()
        } catch (e: Exception) {
            android.util.Log.w("BioOS-OFF", "Pobranie przerwane: ${e.javaClass.simpleName}")
            if (!isStopped) store.setMeta("delta.status", "Aktualizacja przerwana. Ponowię pobieranie od ostatniej zapisanej paczki.")
            Result.retry()
        } finally {
            active = null
            service.refreshStatus()
        }
    }
}
