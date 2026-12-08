package com.bioos.domain.ingredients

import com.bioos.domain.dishes.RecipeParse
import com.bioos.domain.dishes.RecipeParser
import com.bioos.domain.dishes.RecipePrompts
import com.bioos.domain.products.CommunityProduct
import com.bioos.domain.products.OffPlParser
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * D: angielskie linie zbioru 3 (rozwojowy) przez ŚCIEŻKĘ PRODUKCYJNĄ: prawdziwy prompt `RecipePrompts.SYSTEM_FOREIGN` → model → `RecipeParser.parse(foreign = true)` → rozpoznawacz
 * (nazwa polska, a gdy nieznana — nazwa angielska z `nazwa_oryg`, jak w `StrictIngredientMatcher.decide`). Wynik OSOBNO od pomiaru zbioru 3 (nie nadpisuje oficjalnego), do `zbior3/live-en/`.
 * Uruchomienie: BIOOS_EN_TRANSLATE=1, klucz w `C:\Gry\BioOS-eval\live-spike\key.txt` (poza repo), model `BIOOS_EN_MODEL` (domyślnie gemini-3.8-flash). Limit kosztu 1 USD (cena wejście 0,75 / wyjście 3,75 USD za 1 mln tokenów).
 * Odpowiedzi modelu są buforowane w `live-en/cache/` (ponowny przebieg bez kosztu).
 */
class EnTranslationEvalTest {
    private val key: String? = System.getenv("GEMINI_API_KEY") ?: File("C:/Gry/BioOS-eval/live-spike/key.txt").takeIf { it.exists() }?.readText()?.filter { !it.isWhitespace() }
    private val model = System.getenv("BIOOS_EN_MODEL") ?: "gemini-3.8-flash"
    private val outDir = File("C:/Gry/BioOS-eval/zbior3/live-en").also { File(it, "cache").mkdirs() }
    private val morph: PolishMorphology by lazy { File("src/main/assets/lexicon_pl.tsv").inputStream().use { l -> File("src/main/assets/words_pl.txt").inputStream().use { w -> PolishMorphology.fromStreams(l, w) } } }
    private val priceIn = 0.75 / 1e6; private val priceOut = 3.75 / 1e6; private val limitUsd = 1.0

    private class Row(val n: Int, val recipe: String, val lang: String, val line: String, val cls: String, val allowed: Set<String>)

    private fun idOf(p: ProductData): String = when (p.source) {
        ProductSource.USDA -> "U:${p.id}"
        ProductSource.MATVARE -> { val x = p.id - 10_000_000_000L; "M:%02d.%03d".format(x / 1000, x % 1000) }
        ProductSource.CIQUAL -> "C:${p.id - 20_000_000_000L}"
        ProductSource.OFF -> "O:${p.barcode}"
        ProductSource.OFF_TYPICAL -> "T:${p.barcode?.removePrefix("typical:")}"
        else -> "?:${p.id}"
    }
    private fun fold(s: String) = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").replace(Regex("[^a-z0-9]+"), " ").trim()
    private fun wilson(k: Int, n: Int): String {
        if (n == 0) return "—"; val z = 1.96; val p = k.toDouble() / n; val d = 1 + z * z / n
        val c = (p + z * z / (2 * n)) / d; val h = z * sqrt(p * (1 - p) / n + z * z / (4.0 * n * n)) / d
        return "%.1f%% [%.1f–%.1f%%]".format(100 * p, 100 * max(0.0, c - h), 100 * min(1.0, c + h))
    }

    private var spent = 0.0; private var tokIn = 0L; private var tokOut = 0L; private var calls = 0

    private fun callModel(recipe: String, text: String, http: OkHttpClient, attempt: Int): String {
        val cache = File(outDir, "cache/${recipe.replace(Regex("[^A-Za-z0-9_-]"), "_")}_$attempt.json")
        if (cache.exists()) return cache.readText(Charsets.UTF_8)
        check(spent < limitUsd) { "Limit kosztu ${limitUsd} USD osiągnięty (wydano %.3f) — przerwano".format(spent) }
        val body = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", org.json.JSONArray().put(JSONObject().put("text", RecipePrompts.SYSTEM_FOREIGN))))
            .put("contents", org.json.JSONArray().put(JSONObject().put("role", "user").put("parts", org.json.JSONArray().put(JSONObject().put("text", RecipePrompts.user(text))))))
            .put("generationConfig", JSONObject().put("temperature", 0.1).put("maxOutputTokens", 16384).put("responseMimeType", "application/json").put("thinkingConfig", JSONObject().put("thinkingLevel", "low")))
        val req = Request.Builder().url("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent").header("x-goog-api-key", key!!)
            .post(okhttp3.RequestBody.create("application/json".toMediaType(), body.toString())).build()
        http.newCall(req).execute().use { r ->
            val t = r.body?.string().orEmpty(); check(r.isSuccessful) { "HTTP ${r.code}: ${t.take(300)}" }
            val j = JSONObject(t); calls++
            j.optJSONObject("usageMetadata")?.let { u -> val i = u.optLong("promptTokenCount"); val o = u.optLong("candidatesTokenCount") + u.optLong("thoughtsTokenCount"); tokIn += i; tokOut += o; spent += i * priceIn + o * priceOut }
            val ps = j.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
            val out = if (ps == null) "" else (0 until ps.length()).joinToString("") { ps.getJSONObject(it).optString("text") }
            cache.writeText(out, Charsets.UTF_8); return out
        }
    }

    @Test fun `EN przez tlumaczenie AI na zbiorze 3`() {
        assumeTrue("tylko przy BIOOS_EN_TRANSLATE=1 i kluczu", System.getenv("BIOOS_EN_TRANSLATE") == "1" && !key.isNullOrBlank())
        val plFile = File("../tools/out/off_pl_v3.tsv.gz"); assumeTrue("brak bazy PL v3", plFile.exists())
        val pl = ArrayList<ProductData>(); GZIPInputStream(plFile.inputStream()).bufferedReader(Charsets.UTF_8).use { OffPlParser.parse(it.lineSequence(), { p: CommunityProduct -> pl += p.toProductData() }) }
        val dict = UsdaTestData.dict
        val idx = IngredientRecognizer(morph).index(UsdaTestData.catalog() + pl, IngredientDict.chooseGroups(dict), null, IngredientDict.defaults(dict), IngredientDict.spiceIds(dict), UsdaTestData.typical)
        val rows = File("src/test/resources/gold/control_set_3.tsv").readLines(Charsets.UTF_8).drop(1).filter { it.isNotBlank() }.map { l ->
            val c = l.split('\t'); Row(c[0].toInt(), c[1], c[2], c[5], c[8], c.getOrElse(10) { "" }.split('|').filter { it.isNotEmpty() }.toSet())
        }.filter { it.lang == "EN" }
        val http = OkHttpClient.Builder().readTimeout(120, TimeUnit.SECONDS).build()
        val log = StringBuilder(); val byRecipe = rows.groupBy { it.recipe }
        val detail = StringBuilder("wiersz\tprzepis\tlinia\tnazwa_pl\tnazwa_oryg\tklasa\twynik\tdecyzja\n")
        var sureOk = 0; var sureWrong = 0; var hit = 0; var miss = 0; var none = 0; var unkOk = 0; var unkMiss = 0; var unmapped = 0; var viaEn = 0; val failedRecipes = ArrayList<String>()
        for ((recipe, rs) in byRecipe) {
            val lines = rs.map { it.line }.distinct(); val text = "Ingredients\n" + lines.joinToString("\n")
            var parsed: com.bioos.domain.dishes.ParsedRecipe? = null; var reason = ""
            for (attempt in 1..3) {
                val raw = try { callModel(recipe, text, http, attempt) } catch (e: IllegalStateException) { log.append("$recipe: ${e.message}\n"); break }
                when (val p = RecipeParser.parse(raw, foreign = true, source = text)) { is RecipeParse.Ok -> { parsed = p.recipe; break }; is RecipeParse.Bad -> reason = p.reason }
            }
            if (parsed == null) { failedRecipes += "$recipe ($reason)"; for (r in rs) { unmapped++; detail.append("${r.n}\t$recipe\t${r.line}\t\t\t${r.cls}\tUNMAPPED\tbrak odpowiedzi/parse: $reason\n") }; continue }
            val pool = parsed.ingredients
            for (r in rs) {
                val want = fold(r.line)
                val cands = pool.filter { it.text != null && fold(it.text!!) == want }.ifEmpty { pool.filter { it.text != null && (fold(it.text!!).contains(want) || want.contains(fold(it.text!!))) } }
                val p = cands.firstOrNull()
                if (p == null) { unmapped++; detail.append("${r.n}\t$recipe\t${r.line}\t\t\t${r.cls}\tUNMAPPED\tmodel nie zwrócił tej linii\n"); continue }
                var d = idx.decide(p.name); var usedEn = false
                if (d is Decision.Unknown && p.originalName != null) { d = idx.decide(p.originalName!!); usedEn = true }
                val noProduct = r.allowed.isEmpty(); val kind: String; val det: String
                when (d) {
                    is Decision.Sure -> { val id = idOf(d.product); if (!noProduct && id in r.allowed) { sureOk++; kind = "SURE_OK" } else { sureWrong++; kind = "SURE_WRONG" }; det = d.product.name + " [" + d.product.source + " " + id + "]" }
                    is Decision.Choose -> { det = d.options.joinToString { it.name }; if (noProduct) { none++; kind = "CHOOSE_NONE" } else if (d.options.any { idOf(it) in r.allowed }) { hit++; kind = "CHOOSE_HIT" } else { miss++; kind = "CHOOSE_MISS" } }
                    Decision.Unknown -> { det = ""; if (noProduct) { unkOk++; kind = "UNK_OK" } else { unkMiss++; kind = "UNK_MISS" } }
                }
                if (usedEn && d !is Decision.Unknown) viaEn++
                detail.append("${r.n}\t$recipe\t${r.line}\t${p.name}\t${p.originalName ?: ""}\t${r.cls}\t$kind\t$det\n")
            }
        }
        val n = rows.size; val mapped = n - unmapped; val sure = sureOk + sureWrong; val success = sureOk + hit + unkOk + none
        val sb = StringBuilder("EN PRZEZ TŁUMACZENIE AI (model $model, ścieżka produkcyjna: SYSTEM_FOREIGN → parse(foreign) → rozpoznawacz; zbiór 3 — ROZWOJOWY; wynik OSOBNO od oficjalnego)\n")
        sb.append("  EN: wierszy $n, zmapowanych $mapped, bez pozycji z modelu $unmapped, przepisów nieudanych ${failedRecipes.size} ${failedRecipes}\n")
        sb.append("  pewne $sure (poprawne $sureOk, BŁĘDNE $sureWrong = ${wilson(sureWrong, sure)} wśród pewnych); pewne poprawne ${wilson(sureOk, n)} wśród wszystkich EN\n")
        sb.append("  do wyboru z trafieniem $hit, bez trafienia $miss, wybór przy braku produktu $none; nieznane: ${unkOk + unkMiss} (z braku pozycji $unkMiss, poprawny brak $unkOk); nazwa angielska uratowała $viaEn pozycji\n")
        sb.append("  wynik całego toru ${wilson(success, n)}\n")
        sb.append("  koszt: wywołań $calls, tokeny wejście $tokIn / wyjście+myślenie $tokOut, %.3f USD (limit %.2f)\n".format(spent, limitUsd))
        if (log.isNotEmpty()) sb.append("  LOG: $log")
        println(sb); File(outDir, "wynik_en_tlumaczenie.txt").writeText(sb.toString(), Charsets.UTF_8); File(outDir, "decyzje_en_tlumaczenie.tsv").writeText(detail.toString(), Charsets.UTF_8)
    }
}
