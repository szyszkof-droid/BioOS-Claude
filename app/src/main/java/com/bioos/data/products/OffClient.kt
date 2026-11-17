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
) : OffSource {

    override suspend fun fetch(barcode: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "https://world.openfoodfacts.org/api/v2/product/$barcode.json" +
                "?fields=product_name,product_name_pl,brands,nutriments"
            val req = Request.Builder().url(url).header("User-Agent", "BioOS-Android/5.0 (personal use)").build()
            client.newCall(req).execute().use { resp ->
                // 404 = produktu nie ma — OFF zwraca wtedy też JSON ze status 0, więc czytamy treść, jeśli jest
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful && body.isBlank()) error("HTTP ${resp.code}")
                body
            }
        }
    }
}
