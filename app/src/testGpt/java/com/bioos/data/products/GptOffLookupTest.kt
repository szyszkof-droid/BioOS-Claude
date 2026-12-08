package com.bioos.data.products

import android.app.Application
import com.bioos.domain.products.OffParser
import com.bioos.domain.products.RateLimiter
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class GptOffLookupTest {
    @Test fun retrievesNutritionByBarcodeAfterNameSearch() = runBlocking {
        val visited = mutableListOf<String>()
        val transport = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            visited += request.url.host
            val body = when (request.url.host) {
                "search.openfoodfacts.org" -> {
                    assertEquals("masło łaciate", request.url.queryParameter("q"))
                    assertEquals("pl,en", request.url.queryParameter("langs"))
                    """{"hits":[{"code":"5900820000257"},{"code":"5900820000257"}]}"""
                }
                else -> {
                    assertEquals("/api/v2/product/5900820000257.json", request.url.encodedPath)
                    """{"status":1,"product":{"product_name_pl":"Masło extra","brands":"Łaciate","countries_tags":["en:poland"],
                        "nutriments":{"energy-kcal_100g":753,"fat_100g":83,"proteins_100g":0.7,"carbohydrates_100g":0.8}}}"""
                }
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }.build()
        val lookup = OffClient(transport, RateLimiter(5, 60000L) { 0L })
        val hit = OffParser.parseSearch(lookup.fetch("masło łaciate", 8).getOrThrow())!!.hits.single()
        assertTrue(hit.polish)
        assertEquals("5900820000257", hit.product.barcode)
        assertEquals(753.0, hit.product.nutrients.kcal, 0.0)
        assertEquals(listOf("search.openfoodfacts.org", "world.openfoodfacts.org"), visited)
    }
}
