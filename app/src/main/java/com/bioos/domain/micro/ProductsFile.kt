package com.bioos.domain.micro

import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductValidation
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Informacje o licencjach danych dołączane do każdego eksportu bazy produktów. */
object ProductsLicenses {
    val entries: List<Triple<String, String, String>> = listOf(
        Triple("Open Food Facts", "Open Database License (ODbL) 1.0; zawartość pojedynczych rekordów: Database Contents License (DbCL)", "© współtwórcy Open Food Facts, https://world.openfoodfacts.org"),
        Triple("USDA FoodData Central", "Domena publiczna (CC0 1.0)", "U.S. Department of Agriculture, Agricultural Research Service, Beltsville Human Nutrition Research Center, FoodData Central, https://fdc.nal.usda.gov"),
        Triple("Matvaretabellen 2026", "Creative Commons Attribution 4.0 (CC BY 4.0)", "The Norwegian Food Composition Table 2026. The Norwegian Food Safety Authority (Mattilsynet), https://www.matvaretabellen.no/"),
        Triple("CIQUAL 2020 (ANSES)", "Creative Commons Attribution 4.0 (CC BY 4.0) / Licence Ouverte", "ANSES. Table de composition nutritionnelle des aliments Ciqual 2020 (Zenodo DOI: 10.5281/zenodo.4770202), https://ciqual.anses.fr")
    )
}

/** Plik „Baza produktów”: JSON z numerem wersji schematu pliku, produktami (własne, z internetu, uzupełnione), źródłem i pewnością każdego mikroelementu oraz licencjami. */
object ProductsFile {
    const val FORMAT = "BioOS-products"
    /** Wersja schematu PLIKU (nie bazy): zwiększana przy zmianie układu JSON; nowszy plik niż znana wersja jest odrzucany z komunikatem. */
    const val SCHEMA_VERSION = 2

    fun encode(products: List<ProductData>, dbVersion: Int, exportedAtMs: Long, dishes: List<com.bioos.domain.dishes.DishExport> = emptyList()): String {
        val root = JSONObject()
        root.put("format", FORMAT).put("schemaVersion", SCHEMA_VERSION).put("dbVersion", dbVersion).put("exportedAtMs", exportedAtMs)
        root.put("licenses", JSONArray().apply {
            ProductsLicenses.entries.forEach { (s, l, a) -> put(JSONObject().put("source", s).put("license", l).put("attribution", a)) }
        })
        root.put("note", "Wartości odżywcze dotyczą jednej porcji, gdy portionBased = true. W pozostałych przypadkach dotyczą 100 g. Dla każdego mikroelementu zapisane jest źródło i pewność. Puste pole oznacza brak danych.")
        root.put("products", JSONArray().apply { products.forEach { put(encodeProduct(it)) } })
        root.put("dishes", JSONArray().apply { dishes.forEach { put(com.bioos.domain.dishes.DishExportJson.encode(it)) } })
        return root.toString()
    }

    private fun encodeProduct(p: ProductData): JSONObject {
        val o = JSONObject()
        o.put("name", p.name); p.brand?.let { o.put("brand", it) }; p.barcode?.let { o.put("barcode", it) }
        o.put("aliases", JSONArray(p.aliases)); o.put("source", p.source); o.put("confirmed", p.confirmed)
        p.cupG?.let { o.put("cupG", it) }
        p.tbspG?.let { o.put("tbspG", it) }
        p.tspG?.let { o.put("tspG", it) }
        p.densityGPerMl?.let { o.put("densityGPerMl", it) }
        p.pieceWeightG?.let { o.put("pieceWeightG", it) }; o.put("pieceWeightDefault", p.pieceWeightDefault); o.put("pieceWeightAi", p.pieceWeightAi); if (p.portionBased) { o.put("portionBased", true); p.portionLabel?.let { o.put("portionLabel", it) } }
        o.put("nutrients", JSONObject().put("kcal", p.nutrients.kcal).put("proteinG", p.nutrients.proteinG).put("fatG", p.nutrients.fatG).put("carbsG", p.nutrients.carbsG))
        val micro = JSONObject()
        for (s in MicroProfile.slots(p)) {
            val v = s.value ?: continue
            micro.put(s.micro.key, JSONObject().put("value", v).put("source", s.source!!.name).put("confidence", s.confidence!!.name))
        }
        o.put("micro", micro)
        return o
    }

    sealed class Decoded {
        data class Ok(val products: List<ProductData>, val skippedInvalid: Int, val dishes: List<com.bioos.domain.dishes.DishExport> = emptyList(), val skippedDishes: Int = 0) : Decoded()
        data class Error(val message: String) : Decoded()
    }

    fun decode(json: String): Decoded {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return Decoded.Error("To nie jest plik bazy produktów BioOS (nieczytelny JSON).")
        if (root.optString("format") != FORMAT) return Decoded.Error("To nie jest plik bazy produktów BioOS.")
        val ver = root.optInt("schemaVersion", -1)
        if (ver < 1) return Decoded.Error("Plik nie ma numeru wersji schematu.")
        if (ver > SCHEMA_VERSION) return Decoded.Error("Plik pochodzi z nowszej wersji aplikacji (schemat $ver, ta wersja zna $SCHEMA_VERSION). Zaktualizuj BioOS.")
        val arr = root.optJSONArray("products") ?: return Decoded.Error("W pliku brakuje listy produktów.")
        val out = ArrayList<ProductData>(); var skipped = 0
        for (i in 0 until arr.length()) {
            val p = arr.optJSONObject(i)?.let(::decodeProduct)
            if (p == null) skipped++ else out += p
        }
        // dania i przepisy (schemat 2; plik schematu 1 ich nie ma)
        val dishArr = root.optJSONArray("dishes")
        val dishes = ArrayList<com.bioos.domain.dishes.DishExport>(); var skippedDishes = 0
        if (dishArr != null) for (i in 0 until dishArr.length()) {
            val d = dishArr.optJSONObject(i)?.let(com.bioos.domain.dishes.DishExportJson::decode)
            if (d == null) skippedDishes++ else dishes += d
        }
        return Decoded.Ok(out, skipped, dishes, skippedDishes)
    }

    private fun decodeProduct(o: JSONObject): ProductData? {
        val name = o.optString("name").trim().ifEmpty { return null }
        val n = o.optJSONObject("nutrients") ?: return null
        fun num(k: String): Double? = if (n.has(k) && !n.isNull(k)) n.optDouble(k, Double.NaN).takeIf { it.isFinite() } else null
        var nutrients = Nutrients100(num("kcal") ?: return null, num("proteinG") ?: return null, num("fatG") ?: return null, num("carbsG") ?: return null)
        val micro = LinkedHashMap<Micro, MicroEntry>()
        val mj = o.optJSONObject("micro")
        if (mj != null) for (key in mj.keys()) {
            val m = Micro.byKey(key) ?: continue
            val e = mj.optJSONObject(key) ?: continue
            val v = e.optDouble("value", Double.NaN).takeIf { it.isFinite() && it >= 0.0 && it <= m.maxPer100g } ?: continue
            val src = MicroSource.values().firstOrNull { it.name == e.optString("source") } ?: continue
            val conf = MicroConfidence.values().firstOrNull { it.name == e.optString("confidence") } ?: continue
            if (m.legacy) nutrients = m.withValue(nutrients, v)
            micro[m] = MicroEntry(if (m.legacy) null else v, src, conf)
        }
        val portionBased = o.optBoolean("portionBased", false)
        val label = o.optString("portionLabel").takeIf { it.isNotBlank() }
        val validation = if (portionBased) ProductValidation.checkPortion(name, label, nutrients)
            else ProductValidation.check(name, nutrients)
        if (!validation.ok) return null
        fun measure(key: String) = o.optDouble(key, Double.NaN).takeIf { it.isFinite() && it > 0 }
        val aliases = o.optJSONArray("aliases")?.let { a -> (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() } } ?: emptyList()
        return ProductData(
            name = name, brand = o.optString("brand").takeIf { it.isNotBlank() }, barcode = o.optString("barcode").takeIf { it.isNotBlank() },
            aliases = aliases, nutrients = nutrients, source = o.optString("source").ifBlank { com.bioos.domain.products.ProductSource.OWN },
            confirmed = o.optBoolean("confirmed", true),
            pieceWeightG = if (o.has("pieceWeightG") && !o.isNull("pieceWeightG")) o.optDouble("pieceWeightG").takeIf { it.isFinite() } else null,
            pieceWeightDefault = o.optBoolean("pieceWeightDefault", false), pieceWeightAi = o.optBoolean("pieceWeightAi", false), micro = micro,
            cupG = measure("cupG"), tbspG = measure("tbspG"), tspG = measure("tspG"),
            densityGPerMl = measure("densityGPerMl"), portionBased = portionBased, portionLabel = label
        )
    }
}

/** Opcjonalne szyfrowanie pliku hasłem: PBKDF2-HMAC-SHA256 (klucz 256 bit) + AES-GCM. Plik zaszyfrowany zaczyna się od [MAGIC]. */
object ProductsCrypto {
    val MAGIC: ByteArray = "BIOOSENC1\n".toByteArray(Charsets.US_ASCII)
    private const val ITERATIONS = 120_000
    private const val SALT_LEN = 16
    private const val IV_LEN = 12

    fun isEncrypted(bytes: ByteArray): Boolean = bytes.size > MAGIC.size && bytes.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)

    private fun key(password: CharArray, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, ITERATIONS, 256)
        return SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, "AES")
    }

    fun encrypt(plain: ByteArray, password: CharArray, random: SecureRandom = SecureRandom()): ByteArray {
        val salt = ByteArray(SALT_LEN).also(random::nextBytes); val iv = ByteArray(IV_LEN).also(random::nextBytes)
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key(password, salt), GCMParameterSpec(128, iv)) }
        return MAGIC + salt + iv + c.doFinal(plain)
    }

    /** null = błędne hasło albo uszkodzony plik (GCM wykrywa oba). */
    fun decrypt(data: ByteArray, password: CharArray): ByteArray? {
        if (!isEncrypted(data) || data.size < MAGIC.size + SALT_LEN + IV_LEN + 16) return null
        val salt = data.copyOfRange(MAGIC.size, MAGIC.size + SALT_LEN)
        val iv = data.copyOfRange(MAGIC.size + SALT_LEN, MAGIC.size + SALT_LEN + IV_LEN)
        val body = data.copyOfRange(MAGIC.size + SALT_LEN + IV_LEN, data.size)
        return runCatching {
            Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(password, salt), GCMParameterSpec(128, iv)) }.doFinal(body)
        }.getOrNull()
    }
}
