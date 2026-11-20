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
        // test warunków bojowych: prawdziwe strony (fikstury HTML w recipe-eval-real); --es real "recipe-eval-real" [--es only "a,b"] [--ez nomodel true] — patrz RealImportHarness
        intent.getStringExtra("real")?.let { dirName ->
            val appReal = context.applicationContext as BioOsApp
            val only = intent.getStringExtra("only").orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
            val withModel = !intent.getBooleanExtra("nomodel", false)
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                runCatching { RealImportHarness.run(appReal, java.io.File(context.getExternalFilesDir(null), dirName), only, withModel, intent.getStringExtra("model"), intent.getStringExtra("suffix").orEmpty()) }.onFailure { BioLog.i("real: BŁĄD harnessu: ${it.message}") }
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
