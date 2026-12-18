package com.bioos.data.products

import com.bioos.BuildConfig
import com.bioos.domain.products.RateLimiter
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** Przekroczony nasz własny limit zapytań do OFF (zapytanie NIE zostało wysłane). */
class OffRateLimitException(message: String) : IllegalStateException(message)

/**
 * Open Food Facts przez HTTPS. Do serwisu trafia tylko kod kreskowy (żadnych danych osobowych); nagłówek User-Agent bez adresu e-mail.
 * Wynik parsuje czysty kod w domain/ ([com.bioos.domain.products.OffParser]) — liczby nigdy nie pochodzą od modelu.
 */
class OffClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS).callTimeout(15, TimeUnit.SECONDS).build(),
    /** Limiter odczytu produktu po kodzie (wspólny dla wszystkich instancji — patrz [BARCODE_LIMITER]). */
    private val barcodeLimiter: RateLimiter = BARCODE_LIMITER
) : OffSource, OffNameFetch {

    companion object {
        /**
         * User-Agent w formie `AppName/Version` (decyzja użytkownika 2026-11-23: na razie BEZ adresu kontaktowego; kontakt — osobny adres projektu, nie prywatny — dopiero przy blokadzie
         * albo dystrybucji). Oficjalny format OFF to `AppName/Version (ContactEmail)`; żadnych danych osobowych.
         */
        val USER_AGENT: String = "BioOS/" + BuildConfig.VERSION_NAME

        /**
         * Limit po naszej stronie dla odczytu produktu po kodzie: [BARCODE_MAX_PER_MINUTE]/min. Oficjalna dokumentacja OFF (openfoodfacts.github.io/openfoodfacts-server/api/, sprawdzone
         * 2026-11-23) podaje 15 zapytań/min/IP dla odczytu produktu i 10/min dla wyszukiwania; wartości 100/min nie znaleziono w żadnym źródle. Zapas poniżej limitu; pojedynczy skan nie jest problemem.
         */
        const val BARCODE_MAX_PER_MINUTE = 10
        val BARCODE_LIMITER = RateLimiter(BARCODE_MAX_PER_MINUTE, 60_000L, System::currentTimeMillis)
    }

    /** Wyszukiwanie po NAZWIE: do serwisu idzie tylko wpisana nazwa produktu (i język), nic więcej. */
    override suspend fun fetch(query: String, pageSize: Int): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            if (BuildConfig.BUILD_TYPE == "gpt") return@runCatching searchIndex(query, pageSize)
            val url = okhttp3.HttpUrl.Builder().scheme("https").host("world.openfoodfacts.org").addPathSegments("cgi/search.pl")
                .addQueryParameter("search_terms", query).addQueryParameter("search_simple", "1").addQueryParameter("action", "process")
                .addQueryParameter("json", "1").addQueryParameter("page_size", pageSize.toString()).addQueryParameter("lc", "pl")
                .addQueryParameter("sort_by", "unique_scans_n")
                .addQueryParameter("fields", "code,product_name,product_name_pl,brands,nutriments,countries_tags,categories_tags").build()
            val req = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                body
            }
        }
    }


    private suspend fun searchIndex(query: String, pageSize: Int): String {
        val url = okhttp3.HttpUrl.Builder().scheme("https").host("search.openfoodfacts.org").addPathSegment("search")
            .addQueryParameter("q", query).addQueryParameter("langs", "pl,en")
            .addQueryParameter("page_size", pageSize.coerceIn(1, 8).toString()).addQueryParameter("fields", "code").build()
        val req = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
        val hits = client.newCall(req).execute().use { resp ->
            check(resp.isSuccessful) { "Open Food Facts: HTTP ${resp.code}" }
            org.json.JSONObject(resp.body!!.string()).getJSONArray("hits")
        }
        val products = org.json.JSONArray()
        val seen = mutableSetOf<String>()
        for (i in 0 until hits.length()) {
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            val code = hits.optJSONObject(i)?.optString("code") ?: continue
            if (com.bioos.domain.products.Ean.error(code) != null || !seen.add(code)) continue
            val result = fetch(code)
            if (products.length() > 0 && result.exceptionOrNull() is OffRateLimitException) break
            val detail = result.getOrThrow()
            val product = org.json.JSONObject(detail).optJSONObject("product") ?: continue
            products.put(product.put("code", code))
            if (products.length() >= 4) break
        }
        return org.json.JSONObject().put("products", products).toString()
    }

    override suspend fun fetch(barcode: String): Result<String> = withContext(Dispatchers.IO) {
        val waitMs = barcodeLimiter.tryAcquire()
        if (waitMs > 0L) return@withContext Result.failure(OffRateLimitException("Limit zapytań do Open Food Facts ($BARCODE_MAX_PER_MINUTE/min) — spróbuj za ${(waitMs + 999) / 1000} s."))
        runCatching {
            val url = "https://world.openfoodfacts.org/api/v2/product/$barcode.json" +
                "?fields=code,product_name,product_name_pl,brands,nutriments,countries_tags,categories_tags"
            val req = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
            client.newCall(req).execute().use { resp ->
                // 404 = produktu nie ma — OFF zwraca wtedy też JSON ze status 0, więc czytamy treść, jeśli jest
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful && (resp.code != 404 || body.isBlank())) error("HTTP ${resp.code}")
                body
            }
        }
    }
}
