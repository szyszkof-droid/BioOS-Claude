package com.bioos.data.dishes

import android.content.Context
import com.bioos.core.ai.AiBridge
import com.bioos.core.config.ConfigRepository
import com.bioos.data.kitchen.KitchenLlm
import com.bioos.data.kitchen.LlmTask
import com.bioos.data.kitchen.ProviderKitchenLlm
import com.bioos.domain.dishes.RecipeEval
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Ocena importu przepisów na fiksturach z telefonu (folder `recipe-eval` w pamięci aplikacji; patrz tools/recipe-eval/README.md): dla każdego wskazanego modelu
 * z listy w Ustawieniach (klucz i dostawca użytkownika) wykonuje prawdziwy import (AI porządkuje, kod sprawdza pokrycie w tekście i ilości) i liczy metryki.
 * Dopasowanie do bazy produktów jest pomijane — mierzymy to, co robi model i kontrola w kodzie. Fikstury i klucze zostają poza repozytorium.
 */
class RecipeEvalRunner(private val context: Context, private val bridge: AiBridge, private val config: ConfigRepository) {
    fun root(): File = File(context.getExternalFilesDir(null), "recipe-eval")

    /** Dekorator liczący znaki wejścia/wyjścia (szacunek kosztu; dostawcy nie zawsze zwracają zużycie tokenów). */
    private class Counting(val inner: KitchenLlm) : KitchenLlm {
        var charsIn = 0; var charsOut = 0
        override suspend fun complete(system: String, prompt: String): Result<String> = inner.complete(system, prompt)
        override suspend fun completeFor(task: LlmTask, system: String, prompt: String, jsonSchema: String?, large: Boolean): Result<String> {
            charsIn += system.length + prompt.length
            return inner.completeFor(task, system, prompt, jsonSchema, large).also { r -> r.getOrNull()?.let { charsOut += it.length } }
        }
    }

    suspend fun run(models: List<String>, onProgress: (String) -> Unit = {}): String = withContext(Dispatchers.IO) {
        val dir = root()
        val fixtures = dir.listFiles { f -> f.isFile && f.extension.lowercase() == "txt" }?.sortedBy { it.name }.orEmpty()
        if (fixtures.isEmpty()) return@withContext "Brak fikstur (*.txt + *.expected.json) w ${dir.absolutePath}. Wgraj je skryptem tools/recipe-eval/run.ps1."
        if (models.isEmpty()) return@withContext "Nie wybrano żadnego modelu (lista modeli: Ustawienia)."
        val provider = config.config.value.aiProvider
        val report = StringBuilder()
        report.appendLine("Ocena importu przepisów — dostawca: ${provider.displayName}; fikstury: ${fixtures.size}; modele: ${models.joinToString()}")
        report.appendLine("Kontrola pokrycia w tekście działa w kodzie, niezależnie od modelu. Koszt = szacunek (znaki/4).")
        for (model in models) {
            report.appendLine().appendLine("=== MODEL: $model ===")
            val scores = ArrayList<RecipeEval.Score>()
            for ((i, f) in fixtures.withIndex()) {
                onProgress("$model: ${i + 1}/${fixtures.size} ${f.nameWithoutExtension}")
                val expectedFile = File(dir, f.nameWithoutExtension + ".expected.json")
                if (!expectedFile.exists()) { report.appendLine("  ${f.nameWithoutExtension}: brak ${expectedFile.name} — pominięto"); continue }
                val expected = runCatching { RecipeEval.parseExpected(expectedFile.readText()) }.getOrNull()
                if (expected == null) { report.appendLine("  ${f.nameWithoutExtension}: zły plik ${expectedFile.name}"); continue }
                val llm = Counting(ProviderKitchenLlm(bridge, config, recipeModelOverride = model))
                val service = RecipeImportService(llm, IngredientMatcher { p -> MatchedLine(p.name, p.grams, null, LineStatus.UNKNOWN) })
                when (val r = service.structure(f.readText())) {
                    is RecipeImportResult.Failed -> report.appendLine("  ${f.nameWithoutExtension}: BŁĄD importu — ${r.message}")
                    is RecipeImportResult.Draft -> {
                        val s = RecipeEval.score(expected, r.draft.recipe, r.draft.rejected.map { it.name }, llm.charsIn, llm.charsOut)
                        scores += s
                        report.appendLine(RecipeEval.format(f.nameWithoutExtension, s))
                    }
                }
            }
            report.appendLine("  RAZEM ($model): ${RecipeEval.summary(scores)}")
        }
        val text = report.toString()
        runCatching { File(dir, "recipe-eval-report.txt").writeText(text) }
        text
    }
}
