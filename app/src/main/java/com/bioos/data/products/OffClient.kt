package com.bioos.data.products

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Open Food Facts przez HTTPS. Do serwisu trafia tylko kod kreskowy (żadnych danych osobowych); nagłówek User-Agent bez adresu e-mail.
 * Wynik parsuje czysty kod w domain/ ([com.bioos.domain.products.OffParser]) — liczby nigdy nie pochodzą od modelu.
 */
class OffClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS).callTimeout(15, TimeUnit.SECONDS).build()
) : OffSource, OffNameFetch {

    companion object {
        /** Identyfikujący User-Agent (wymóg zasad API Open Food Facts): nazwa aplikacji, wersja i identyfikator pakietu — bez danych osobowych. */
        const val USER_AGENT = "BioOS-Android/1.0 (personal use; com.bioos.platform)"
    }

    /** Wyszukiwanie po NAZWIE: do serwisu idzie tylko wpisana nazwa produktu (i język), nic więcej. */
    override suspend fun fetch(query: String, pageSize: Int): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val url = okhttp3.HttpUrl.Builder().scheme("https").host("world.openfoodfacts.org").addPathSegments("cgi/search.pl")
                .addQueryParameter("search_terms", query).addQueryParameter("search_simple", "1").addQueryParameter("action", "process")
                .addQueryParameter("json", "1").addQueryParameter("page_size", pageSize.toString()).addQueryParameter("lc", "pl")
                .addQueryParameter("sort_by", "unique_scans_n")
                .addQueryParameter("fields", "code,product_name,product_name_pl,brands,nutriments,countries_tags").build()
            val req = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                body
            }
        }
    }


    override suspend fun fetch(barcode: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "https://world.openfoodfacts.org/api/v2/product/$barcode.json" +
                "?fields=product_name,product_name_pl,brands,nutriments"
            val req = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
            client.newCall(req).execute().use { resp ->
                // 404 = produktu nie ma — OFF zwraca wtedy też JSON ze status 0, więc czytamy treść, jeśli jest
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful && body.isBlank()) error("HTTP ${resp.code}")
                body
            }
        }
    }
}
