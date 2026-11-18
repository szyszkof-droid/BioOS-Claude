package com.bioos.ui.cooking

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bioos.domain.cooking.CookingCommand
import com.bioos.domain.cooking.CookingController
import com.bioos.domain.dishes.RecipeSnapshot
import com.bioos.reminder.CookingTimers
import com.bioos.ui.permissions.rememberPermissionGate
import kotlinx.coroutines.delay

/**
 * Tryb gotowania: pełnoekranowy widok kroków (duży tekst, wstecz/dalej), ekran nie wygasa, minutniki (lokalne, powiadomienie na ekranie blokady z neutralnym tekstem),
 * skalowanie porcji w locie (tylko widok — przepis się nie zmienia). Wszystko idzie przez [CookingController.handle] — później TE SAME polecenia wywoła głos
 * („następny krok”, „powtórz”, „minutnik na 10 minut”); wynik [com.bioos.domain.cooking.CookingEvent.speech] będzie wtedy czytany lektorem.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CookingModeScreen(recipe: RecipeSnapshot, onClose: () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    val controller = remember(recipe) { CookingController(recipe) }
    var version by remember { mutableStateOf(0) }            // wymusza odświeżenie po poleceniu
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var message by remember { mutableStateOf<String?>(null) }
    var showIngredients by remember { mutableStateOf(false) }
    val scheduledIds = remember { mutableSetOf<Int>() }

    BackHandler { onClose() }
    // ekran nie wygasa w trakcie gotowania
    DisposableEffect(Unit) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false; scheduledIds.forEach { CookingTimers.cancel(context, it) } } }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000); now = System.currentTimeMillis()
            controller.collectFinished().forEach { t -> scheduledIds.remove(t.id); message = "${t.label}: czas minął."; version++ }
        }
    }

    fun run(cmd: CookingCommand) { message = controller.handle(cmd).speech; version++ }
    val notifGate = rememberPermissionGate(
        if (Build.VERSION.SDK_INT >= 33) listOf(Manifest.permission.POST_NOTIFICATIONS) else emptyList(),
        "Bez zgody na powiadomienia minutnik zadzwoni tylko na ekranie aplikacji."
    ) { message = it }
    fun startTimer(minutes: Double) {
        notifGate {
            run(CookingCommand.StartTimer(minutes))
            controller.timers.lastOrNull()?.let { t -> if (CookingTimers.schedule(context, t.id, t.startedAtMs + t.durationMs)) scheduledIds += t.id else message = "Minutnik działa tylko na ekranie (system nie pozwolił zaplanować alarmu)." }
        }
    }
    @Suppress("UNUSED_EXPRESSION") version

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Column {
                Text(recipe.name, style = MaterialTheme.typography.titleMedium)
                Text(if (controller.stepCount == 0) "Brak kroków" else "Krok ${controller.stepIndex + 1} z ${controller.stepCount}", style = MaterialTheme.typography.labelLarge)
            }
            TextButton(onClick = onClose, modifier = Modifier.heightIn(min = 48.dp)) { Text("Zakończ") }
        }
        if (controller.stepCount > 0) LinearProgressIndicator(progress = { (controller.stepIndex + 1).toFloat() / controller.stepCount }, modifier = Modifier.fillMaxWidth())

        // porcje w locie
        controller.portions?.let { p ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Porcje:", style = MaterialTheme.typography.bodyLarge)
                OutlinedButton(onClick = { run(CookingCommand.ScalePortions(p - 1)) }, enabled = p > 1, modifier = Modifier.heightIn(min = 48.dp)) { Text("−") }
                Text("$p", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                OutlinedButton(onClick = { run(CookingCommand.ScalePortions(p + 1)) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("+") }
                TextButton(onClick = { showIngredients = !showIngredients }, modifier = Modifier.heightIn(min = 48.dp)) { Text(if (showIngredients) "Ukryj składniki" else "Składniki") }
            }
        } ?: TextButton(onClick = { showIngredients = !showIngredients }, modifier = Modifier.heightIn(min = 48.dp)) { Text(if (showIngredients) "Ukryj składniki" else "Składniki") }
        if (showIngredients) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    controller.ingredients().forEach { i -> Text("• ${i.name}: ${"%.1f".format(java.util.Locale.forLanguageTag("pl-PL"), i.grams).removeSuffix(",0")} g", style = MaterialTheme.typography.bodyLarge) }
                }
            }
        }

        // duży tekst kroku
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.Center) {
            Text(controller.currentStep ?: "Ten przepis nie ma kroków.", fontSize = 30.sp, lineHeight = 40.sp, fontWeight = FontWeight.Medium)
        }

        message?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary) }

        // minutniki
        controller.timerHint()?.let { m -> Button(onClick = { startTimer(m) }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("Minutnik z kroku: ${"%.0f".format(m)} min") } }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(1.0, 5.0, 10.0, 15.0).forEach { m -> OutlinedButton(onClick = { startTimer(m) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("${m.toInt()} min") } }
        }
        controller.timers.forEach { t ->
            val left = t.remainingMs(now) / 1000
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text("${t.label}: %d:%02d".format(left / 60, left % 60), style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = { CookingTimers.cancel(context, t.id); scheduledIds.remove(t.id); run(CookingCommand.CancelTimer(t.id)) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Wyłącz") }
            }
        }

        // nawigacja
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = { run(CookingCommand.Previous) }, enabled = !controller.isFirst, modifier = Modifier.weight(1f).heightIn(min = 72.dp)) { Text("Wstecz", fontSize = 20.sp) }
            OutlinedButton(onClick = { run(CookingCommand.Repeat) }, modifier = Modifier.heightIn(min = 72.dp)) { Text("Powtórz") }
            Button(onClick = { run(CookingCommand.Next) }, enabled = !controller.isLast && controller.stepCount > 0, modifier = Modifier.weight(1f).heightIn(min = 72.dp)) { Text("Dalej", fontSize = 20.sp) }
        }
    }
}
