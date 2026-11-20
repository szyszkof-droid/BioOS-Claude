package com.bioos.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.bioos.BioOsApp
import com.bioos.core.log.BioLog
import com.bioos.data.dishes.RecipeEvalRunner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Tylko w buildzie debug: uruchamia ocenę importu przepisów (te same fikstury i ten sam kod co przycisk w O aplikacji) z linii poleceń.
 * `adb shell am broadcast -a com.bioos.debug.RECIPE_EVAL -n com.bioos.platform/com.bioos.debug.RecipeEvalReceiver --es models "model1,model2"`
 * Aplikacja ma być na ekranie (inaczej vivo może ubić proces); postęp w logcat (tag BioOS), raport w pliku recipe-eval-report.txt.
 */
class RecipeEvalReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // stan bazy po migracji: liczba przepisów, dań, dań z odwołaniem do przepisu (dbstat=true)
        if (intent.getBooleanExtra("dbstat", false)) {
            val dao = (context.applicationContext as BioOsApp).database.bioDao()
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                val r = dao.getAllRecipes(); val d = dao.getAllSavedDishes()
                BioLog.i("dbstat: przepisow=${r.size} (szkiców=${r.count { it.status == "DRAFT" }}), dan=${d.size}, dan z krokami=${d.count { it.steps.isNotBlank() }}, dan z sourceRecipeId=${d.count { it.sourceRecipeId != null }}")
                r.take(8).forEach { BioLog.i("dbstat: przepis #${it.id} „${it.name}” skladnikow=${com.bioos.domain.dishes.RecipeIngredientsJson.decode(it.ingredientsJson).size} krokow=${it.steps.lines().count { l -> l.isNotBlank() }} legacyDish=${it.legacyDishId}") }
            }
            return
        }
        // diagnostyka natywnej sterty: który element parsowania wiersza USDA alokuje pamięć natywną (wynik w logcat, tag BioOS)
        if (intent.getBooleanExtra("nativeprobe", false)) {
            CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
                fun nat() = android.os.Debug.getNativeHeapAllocatedSize() / 1024
                val lines = context.assets.open("usda_sr_legacy.tsv").bufferedReader(Charsets.UTF_8).readLines().filter { !it.startsWith("#") }
                fun settle() { System.gc(); Thread.sleep(400); System.gc() }
                fun measure(name: String, block: () -> Unit) { settle(); val n0 = nat(); val t0 = System.nanoTime(); block(); val t1 = System.nanoTime(); val n1 = nat(); settle(); BioLog.i("nativeprobe[$name]: natywna $n0 → $n1 KB (+${n1 - n0}), po GC ${nat()} KB, ${(t1 - t0) / 1_000_000} ms") }
                var sink = 0.0
                measure("split") { lines.forEach { sink += it.split('	').size } }
                measure("toDoubleOrNull x20") { lines.forEach { l -> val c = l.split('	'); for (i in 4..21) sink += c.getOrNull(i)?.takeIf { it.isNotEmpty() }?.toDoubleOrNull() ?: 0.0 } }
                measure("toDouble java x20") { lines.forEach { l -> val c = l.split('	'); for (i in 4..21) sink += c.getOrNull(i)?.takeIf { it.isNotEmpty() }?.let { s -> try { java.lang.Double.parseDouble(s) } catch (e: NumberFormatException) { 0.0 } } ?: 0.0 } }
                val cats = HashMap<Int, String>()
                measure("parseRow") { lines.forEach { sink += com.bioos.domain.products.UsdaAsset.parseRow(it, cats)?.kcal ?: 0.0 } }
                BioLog.i("nativeprobe: koniec ($sink)")
            }
            return
        }
        // pomiar indeksu rozpoznawania składników: ładowanie PL (cała polska baza) + USDA (z tabeli usda_food) i budowa indeksu; pamięć z GC przed i po; wynik w logcat (tag BioOS)
        if (intent.getBooleanExtra("indexbench", false)) {
            CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
                fun used(): Long { System.gc(); Thread.sleep(300); System.gc(); val r = Runtime.getRuntime(); return (r.totalMemory() - r.freeMemory()) / 1024 }
                val app = context.applicationContext as BioOsApp
                runCatching {
                    val morph = app.morphology.await()
                    val dict = com.bioos.domain.ingredients.IngredientDict.parse(context.assets.open("ingredient_dict.tsv").bufferedReader(Charsets.UTF_8).lineSequence().toList().asSequence())
                    repeat(3) { n ->
                        val m0 = used(); val t0 = System.nanoTime()
                        val pl = app.communityImport.store0.all().map { it.toProductData() }
                        val t1 = System.nanoTime()
                        val usda = com.bioos.domain.ingredients.IngredientDict.catalog(app.usdaCatalog.foods(false), dict, refs = com.bioos.domain.ingredients.RefFoodAsset.parse(context.assets.open("matvare_foods.tsv").bufferedReader(Charsets.UTF_8).lineSequence().toList().asSequence(), com.bioos.domain.products.ProductSource.MATVARE) + com.bioos.domain.ingredients.RefFoodAsset.parse(context.assets.open("ciqual_foods.tsv").bufferedReader(Charsets.UTF_8).lineSequence().toList().asSequence(), com.bioos.domain.products.ProductSource.CIQUAL))
                        val t2 = System.nanoTime(); val m1 = used()
                        val idx = com.bioos.domain.ingredients.IngredientRecognizer(morph).index(pl + usda, com.bioos.domain.ingredients.IngredientDict.chooseGroups(dict))
                        val t3 = System.nanoTime(); val m2 = used()
                        val d0 = System.nanoTime(); val probe = listOf("mąki pszennej", "masła", "chuck roast", "ząbki czosnku").map { idx.decide(it)::class.simpleName }; val d1 = System.nanoTime()
                        BioLog.i("indexbench #${n + 1}: PL ${pl.size} (${(t1 - t0) / 1_000_000} ms), USDA ${usda.size} (${(t2 - t1) / 1_000_000} ms), indeks ${(t3 - t2) / 1_000_000} ms, razem ${(t3 - t0) / 1_000_000} ms; pamiec: dane +${m1 - m0} KB, indeks +${m2 - m1} KB; 4 frazy w ${(d1 - d0) / 1_000_000} ms $probe")
                    }
                }.onFailure { BioLog.e("indexbench: blad", it) }
            }
            return
        }
        // pomiar leksykonu fleksji: czas ładowania i zajętość pamięci (3 ładowania, GC przed i po); wynik w logcat (tag BioOS)
        if (intent.getBooleanExtra("lexicon", false)) {
            CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
                fun used(): Long { System.gc(); Thread.sleep(300); System.gc(); val r = Runtime.getRuntime(); return (r.totalMemory() - r.freeMemory()) / 1024 }
                repeat(3) { n ->
                    val before = used(); val t0 = System.nanoTime()
                    val m = com.bioos.data.ingredients.MorphologyLoader.load(context)
                    val ms = (System.nanoTime() - t0) / 1_000_000; val after = used()
                    BioLog.i("lexicon: ladowanie #${n + 1}: $ms ms, pamiec +${after - before} KB; test: masla=${m.lemmaKey("masła")} mace=${m.lemmaKey("mące")} ogorkow=${m.lemmaKey("ogórków")}")
                }
            }
            return
        }
        // test warunków bojowych: prawdziwe strony (fikstury HTML w recipe-eval-real); --es real "recipe-eval-real" [--es only "a,b"] [--ez nomodel true] — patrz RealImportHarness
        intent.getStringExtra("real")?.let { dirName ->
            val appReal = context.applicationContext as BioOsApp
            val only = intent.getStringExtra("only").orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
            val withModel = !intent.getBooleanExtra("nomodel", false)
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                runCatching { RealImportHarness.run(appReal, java.io.File(context.getExternalFilesDir(null), dirName), only, withModel, intent.getStringExtra("model"), intent.getStringExtra("suffix").orEmpty(), intent.getBooleanExtra("strict", false)) }.onFailure { BioLog.i("real: BŁĄD harnessu: ${it.message}") }
            }
            return
        }
        // test dopasowania na prawdziwej bazie telefonu: --es lines "250 g twarogu;2 jajka" (linie rozdzielone średnikiem) — wynik w logcat
        intent.getStringExtra("lines")?.let { raw ->
            val appForMatch = context.applicationContext as BioOsApp
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                val ings = raw.split(';').map { it.trim() }.filter { it.isNotEmpty() }.flatMap { com.bioos.domain.dishes.RecipeParser.ingredientsOf(it) }
                val draft = appForMatch.recipeImport.draftFrom(com.bioos.domain.dishes.ParsedRecipe("test", null, null, ings, emptyList(), emptyList()), "debug")
                draft.lines.forEach { l ->
                    BioLog.i("dopasowanie: ${l.parsedName} -> ${l.status} produkt=${l.product?.displayName} (${l.product?.source}) kcal=${l.product?.nutrients?.kcal} g=${l.grams} wariantow=${l.variants.size} kand=${l.candidates.size} nota=${l.note}")
                }
            }
            return
        }
        val models = intent.getStringExtra("models").orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val app = context.applicationContext as BioOsApp
        BioLog.i("eval: start, modele=$models")
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            val report = runCatching { RecipeEvalRunner(app, app.aiBridge, app.configRepository).run(models) { BioLog.i("eval: $it") } }.getOrElse { "Błąd: ${it.message}" }
            BioLog.i("eval: gotowe (${report.length} znakow), raport: recipe-eval-report.txt")
        }
    }
}
