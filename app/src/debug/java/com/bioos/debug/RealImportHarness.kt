package com.bioos.debug

import com.bioos.BioOsApp
import com.bioos.core.log.BioLog
import com.bioos.data.dishes.LineStatus
import com.bioos.data.dishes.MatchedLine
import com.bioos.data.dishes.RecipeImportResult
import com.bioos.data.dishes.RecipeImportService
import com.bioos.data.kitchen.KitchenLlm
import com.bioos.data.kitchen.LlmTask
import com.bioos.data.kitchen.ProviderKitchenLlm
import com.bioos.data.kitchen.RecipeWiring
import com.bioos.data.products.OffSource
import com.bioos.data.products.ProductRepository
import com.bioos.data.products.ProductStore
import com.bioos.data.products.RoomProductStore
import com.bioos.domain.dishes.JsonLdRecipe
import com.bioos.domain.dishes.PageText
import com.bioos.domain.dishes.ParsedIngredient
import com.bioos.domain.dishes.ParsedRecipe
import com.bioos.domain.dishes.RecipeLang
import com.bioos.domain.dishes.RecipeLanguage
import com.bioos.domain.dishes.RecipeParser
import com.bioos.domain.products.ProductData
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * TYLKO debug: test warunków bojowych importu przepisu na prawdziwych stronach (fikstury HTML zapisane poza repozytorium, wgrane adb do `recipe-eval-real` w pamięci aplikacji).
 * Dla każdej strony: (1) ścieżka aplikacji (JSON-LD w kodzie albo tekst do AI), (2) JEDNO wywołanie modelu „do przepisów” (prawdziwy potok `RecipeImportService.structure`),
 * (3) dopasowanie składników do prawdziwej bazy telefonu przez NAKŁADKĘ W PAMIĘCI — baza użytkownika nie jest zmieniana; bez internetu i bez szacunków AI (nieznane lokalnie = „trafiłyby do internetu/AI”).
 * Wynik: `<nazwa>.result.json` obok fikstur.
 */
object RealImportHarness {
    /** Magazyn produktów: odczyt z prawdziwej bazy, zapisy tylko w pamięci (nic nie trafia do Room). */
    private class OverlayStore(private val base: ProductStore) : ProductStore {
        val added = linkedMapOf<Long, ProductData>(); private var next = 2_000_000_000L
        override fun observeAll(): Flow<List<ProductData>> = flow { emit(base.observeAll().first() + added.values) }
        override suspend fun byBarcode(code: String) = added.values.firstOrNull { it.barcode == code } ?: base.byBarcode(code)
        override suspend fun get(id: Long) = added[id] ?: base.get(id)
        override suspend fun insert(product: ProductData, nowMs: Long): Long { val id = next++; added[id] = product.copy(id = id); return id }
        override suspend fun update(product: ProductData, nowMs: Long) { added[product.id] = product }
        override suspend fun delete(id: Long) { added.remove(id) }
    }

    private class Counting(val inner: KitchenLlm) : KitchenLlm {
        var calls = 0; var charsIn = 0; var charsOut = 0; var ms = 0L
        override suspend fun complete(system: String, prompt: String): Result<String> = inner.complete(system, prompt)
        override suspend fun completeFor(task: LlmTask, system: String, prompt: String, jsonSchema: String?, large: Boolean): Result<String> {
            calls++; charsIn += system.length + prompt.length
            val t0 = System.currentTimeMillis()
            return inner.completeFor(task, system, prompt, jsonSchema, large).also { ms += System.currentTimeMillis() - t0; it.getOrNull()?.let { r -> charsOut += r.length } }
        }
    }

    private val noEstimator = KitchenLlm { _, _ -> Result.failure(IllegalStateException("szacunek AI wyłączony w teście")) }

    /** Wiersze „pewnych” przypisań (tryb ścisły) do arkusza oceny użytkownika: zapisywane do `sure_assignments<suffix>.tsv` obok fikstur; kolumna OCENA zostaje pusta (ocenia użytkownik). */
    private class SureRow(val recipe: String, val phrase: String, val text: String, val product: String, val source: String, val id: String, val kcal: Double, val grams: Double?, val status: String)

    suspend fun run(app: BioOsApp, dir: File, only: Set<String>, withModel: Boolean, model: String? = null, suffix: String = "", strict: Boolean = false) {
        val dao = app.database.bioDao()
        val overlay = OverlayStore(RoomProductStore(dao))
        val repo = ProductRepository(overlay, OffSource { Result.failure(IllegalStateException("bez sieci")) })
        val sureRows = ArrayList<SureRow>(); var currentRecipe = ""
        val idOf = HashMap<Long, String>(); var nextId = 3_000_000_000L
        val matcher: com.bioos.data.dishes.IngredientMatcher = if (!strict) RecipeWiring.matcher(noEstimator, overlay, repo, app.dishService, dao, { emptyList() }, null, app.communityImport.store0, null, null)
        else {
            // TRYB ŚCISŁY jak w aplikacji: prawdziwy indeks (PL + USDA), pamięć wyborów PUSTA i tylko w pamięci, adopcja produktów tylko w pamięci (baza użytkownika nietknięta), bez wykluczeń profilu (profil testowy = brak danych zdrowotnych)
            val memory = com.bioos.domain.ingredients.ChoiceMemory(object : com.bioos.domain.ingredients.ChoiceStore {
                private val m = LinkedHashMap<String, com.bioos.domain.ingredients.RememberedChoice>()
                override fun all() = m.values.toList(); override fun put(choice: com.bioos.domain.ingredients.RememberedChoice) { m[choice.phraseKey] = choice }
                override fun remove(phraseKey: String) { m.remove(phraseKey) }; override fun clear() = m.clear()
            }) { it.lowercase().trim() }
            val strictMatcher = com.bioos.data.dishes.StrictIngredientMatcher(
                index = { app.ingredientIndex.await() }, memory = memory,
                adopt = { p -> val id = nextId++; idOf[id] = if (p.source == com.bioos.domain.products.ProductSource.USDA) "fdc:${p.id}" else "kod:${p.barcode ?: p.name}"; p.copy(id = id) },
                savedLookup = { _, _ -> null }, exclusions = { emptyList() }
            )
            com.bioos.data.dishes.IngredientMatcher { ing ->
                val l = strictMatcher.match(ing)
                l.product?.let { pr -> if (l.status != LineStatus.EXCLUDED) sureRows += SureRow(currentRecipe, l.parsedName, l.measure ?: l.source ?: "", pr.name, pr.source, idOf[pr.id] ?: "?", pr.nutrients.kcal, l.grams, l.status.name) }
                l
            }
        }
        val pages = dir.listFiles { f -> f.isFile && f.extension == "html" }?.sortedBy { it.name }.orEmpty().filter { only.isEmpty() || it.nameWithoutExtension in only }
        BioLog.i("real: start, stron=${pages.size}, model=$withModel")
        for (f in pages) {
            val name = f.nameWithoutExtension
            currentRecipe = name
            val out = JSONObject().put("name", name)
            try {
                val html = f.readText()
                val url = File(dir, "$name.url").takeIf { it.exists() }?.readText()?.trim() ?: "https://fixture/$name"
                out.put("url", url)
                val sr = JsonLdRecipe.find(html)
                out.put("jsonld", sr != null)
                var modelText: String
                if (sr != null) {
                    val joined = sr.name + "\n" + sr.ingredients.joinToString("\n") + "\n" + sr.steps.joinToString("\n")
                    val lang = RecipeLanguage.detect(joined)
                    out.put("jsonldLang", lang.name)
                    // ŚCIEŻKA APLIKACJI: PL → układ w kodzie bez AI; obcy → tekst „Ingredients/Instructions” do AI po potwierdzeniu
                    if (lang == RecipeLang.PL) {
                        val ingredients = sr.ingredients.flatMap { RecipeParser.ingredientsOf(it) }
                        val recipe = ParsedRecipe(sr.name, sr.portions, sr.minutes, ingredients, sr.steps, emptyList(), source = url)
                        val t0 = System.currentTimeMillis()
                        val draft = RecipeImportService(null, matcher).draftFrom(recipe, "jsonld")
                        out.put("appPath", "JSON-LD w kodzie (bez AI)").put("codePathMs", System.currentTimeMillis() - t0)
                        out.put("codePath", draftJson(draft.recipe, draft.lines, emptyList()))
                        modelText = PageText.extract(html)
                    } else {
                        modelText = buildString {
                            appendLine(sr.name); appendLine("Ingredients:"); sr.ingredients.forEach { appendLine("- $it") }
                            appendLine("Instructions:"); sr.steps.forEachIndexed { i, s -> appendLine("${i + 1}. $s") }
                            sr.portions?.let { appendLine("Servings: $it") }; sr.minutes?.let { appendLine("Total time: $it minutes") }
                        }
                        out.put("appPath", "tekst z JSON-LD do AI (przepis obcojęzyczny)")
                    }
                    out.put("jsonldIngredients", JSONArray(sr.ingredients)).put("jsonldSteps", JSONArray(sr.steps)).put("jsonldYield", sr.portions ?: JSONObject.NULL)
                } else {
                    modelText = PageText.extract(html)
                    out.put("appPath", "tekst strony do AI (brak JSON-LD)")
                }
                out.put("modelTextChars", modelText.length)
                File(dir, "$name.modeltext.txt").writeText(modelText)
                if (withModel) {
                    val counting = Counting(ProviderKitchenLlm(app.aiBridge, app.configRepository, recipeModelOverride = model))
                    val t0 = System.currentTimeMillis()
                    val res = RecipeImportService(counting, matcher).structure(modelText, sourceUrl = url, via = "eval")
                    val total = System.currentTimeMillis() - t0
                    out.put("modelCalls", counting.calls).put("modelMs", counting.ms).put("totalMs", total).put("charsIn", counting.charsIn).put("charsOut", counting.charsOut)
                    when (res) {
                        is RecipeImportResult.Failed -> out.put("modelResult", "BŁĄD: ${res.message}")
                        is RecipeImportResult.Draft -> out.put("model", draftJson(res.draft.recipe, res.draft.lines, res.draft.rejected.map { "${it.name}: ${it.reason}" }))
                    }
                }
                BioLog.i("real: gotowe $name")
            } catch (e: Throwable) {
                out.put("error", "${e::class.simpleName}: ${e.message}")
                BioLog.i("real: BŁĄD $name: ${e.message}")
            }
            out.put("modelOverride", model ?: JSONObject.NULL)
            File(dir, "$name$suffix.result.json").writeText(out.toString(2))
        }
        if (strict) {
            val header = listOf("zestaw", "przepis", "fraza (nazwa składnika)", "tekst z przepisu", "produkt (pełna nazwa)", "źródło", "id (fdc_id / kod)", "kcal/100 g", "gramy z przepisu", "status", "OCENA (OK/BŁĄD)", "uwagi").joinToString("\t")
            val rows = sureRows.joinToString("\n") { r -> listOf(dir.name, r.recipe, r.phrase, r.text, r.product, r.source, r.id, "%.0f".format(r.kcal), r.grams?.let { "%.0f".format(it) } ?: "", r.status, "", "").joinToString("\t") { it.replace("\t", " ").replace("\n", " ") } }
            File(dir, "sure_assignments$suffix.tsv").writeText(header + "\n" + rows + "\n", Charsets.UTF_8)
            BioLog.i("real: tabela przypisan: ${sureRows.size} wierszy")
        }
        BioLog.i("real: koniec")
    }

    private fun lineJson(l: MatchedLine, ing: ParsedIngredient?): JSONObject = JSONObject()
        .put("parsedName", l.parsedName).put("grams", l.grams ?: JSONObject.NULL).put("status", l.status.name).put("product", l.product?.displayName ?: JSONObject.NULL)
        .put("productSource", l.product?.source ?: JSONObject.NULL).put("kcal100", l.product?.nutrients?.kcal ?: JSONObject.NULL).put("optional", l.optional)
        .put("role", l.role ?: JSONObject.NULL).put("measure", l.measure ?: JSONObject.NULL).put("note", l.note ?: JSONObject.NULL).put("source", l.source ?: JSONObject.NULL)
        .put("candidates", l.candidates.size).put("variants", l.variants.size)
        .put("alternatives", JSONArray(l.alternatives.map { a -> "${a.parsedName} -> ${a.status.name} ${a.product?.displayName ?: ""} g=${a.grams}" }))
        .put("section", ing?.let { JSONObject.NULL } ?: JSONObject.NULL)

    private fun draftJson(r: ParsedRecipe, lines: List<MatchedLine>, rejected: List<String>): JSONObject {
        val statuses = lines.groupingBy { it.status.name }.eachCount()
        val bySource = lines.filter { it.product != null }.groupingBy { it.product!!.source }.eachCount()
        return JSONObject()
            .put("name", r.name).put("portions", r.portions ?: JSONObject.NULL).put("minutes", r.prepMinutes ?: JSONObject.NULL).put("language", r.language.name)
            .put("warnings", JSONArray(r.warnings)).put("steps", JSONArray(r.steps)).put("originalSteps", JSONArray(r.originalSteps)).put("rejected", JSONArray(rejected))
            .put("ingredientCount", r.ingredients.size)
            .put("ingredients", JSONArray(r.ingredients.map { i ->
                JSONObject().put("name", i.name).put("text", i.sourceFragment ?: i.text ?: JSONObject.NULL).put("grams", i.grams ?: JSONObject.NULL).put("pieces", i.pieces ?: JSONObject.NULL)
                    .put("qtyGrams", i.qty.grams ?: JSONObject.NULL).put("qtyMl", i.qty.ml ?: JSONObject.NULL).put("house", i.qty.house?.name ?: JSONObject.NULL).put("houseCount", i.qty.houseCount ?: JSONObject.NULL)
                    .put("optional", i.optional).put("role", i.role ?: JSONObject.NULL).put("alternatives", JSONArray(i.alternatives)).put("originalName", i.originalName ?: JSONObject.NULL)
            }))
            .put("lines", JSONArray(lines.map { lineJson(it, null) }))
            .put("statusCounts", JSONObject(statuses as Map<*, *>)).put("productSourceCounts", JSONObject(bySource as Map<*, *>))
    }
}
