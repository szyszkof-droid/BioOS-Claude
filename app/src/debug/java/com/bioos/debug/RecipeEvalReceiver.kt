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
        val models = intent.getStringExtra("models").orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val app = context.applicationContext as BioOsApp
        BioLog.i("eval: start, modele=$models")
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            val report = runCatching { RecipeEvalRunner(app, app.aiBridge, app.configRepository).run(models) { BioLog.i("eval: $it") } }.getOrElse { "Błąd: ${it.message}" }
            BioLog.i("eval: gotowe (${report.length} znakow), raport: recipe-eval-report.txt")
        }
    }
}
