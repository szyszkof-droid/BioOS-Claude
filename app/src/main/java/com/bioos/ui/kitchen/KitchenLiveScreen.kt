package com.bioos.ui.kitchen

import android.content.Context
import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.bioos.BioOsApp
import com.bioos.data.kitchen.KitchenChatController
import com.bioos.data.kitchen.KitchenListController
import com.bioos.data.kitchen.KitchenPrefs
import com.bioos.domain.kitchen.Conversation
import com.bioos.domain.kitchen.ProfileExclusions
import com.bioos.data.profile.ProfileState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun Context.findActivity(): ComponentActivity? {
    var c: Context? = this
    while (c is ContextWrapper) { if (c is ComponentActivity) return c; c = c.baseContext }
    return null
}

/** Stan „czy użytkownik widział ostrzeżenie o dostawcy AI” — SharedPreferences (tylko wygoda, nie dane). */
class SharedKitchenPrefs(context: Context) : KitchenPrefs {
    private val prefs = context.applicationContext.getSharedPreferences("kitchen_live", Context.MODE_PRIVATE)
    override fun aiWarningAcknowledged() = runCatching { prefs.getBoolean("ai_warning_ack", false) }.getOrDefault(false)
    override fun acknowledgeAiWarning() { runCatching { prefs.edit().putBoolean("ai_warning_ack", true).apply() } }
}

/** Tryb dopytywania w kuchni (SharedPreferences): „na koniec” domyślnie. */
class SharedAskModeSetting(context: Context) : com.bioos.data.kitchen.AskModeSetting {
    private val prefs = context.applicationContext.getSharedPreferences("kitchen_live", Context.MODE_PRIVATE)
    override fun get() = runCatching { com.bioos.domain.kitchen.AskMode.valueOf(prefs.getString("ask_mode", null) ?: "END") }.getOrDefault(com.bioos.domain.kitchen.AskMode.END)
    override fun set(mode: com.bioos.domain.kitchen.AskMode) { runCatching { prefs.edit().putString("ask_mode", mode.name).apply() } }
}

class KitchenChatViewModel(create: (CoroutineScope) -> KitchenChatController) : ViewModel() {
    val controller: KitchenChatController = create(viewModelScope)

    class Factory(private val create: (CoroutineScope) -> KitchenChatController) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = KitchenChatViewModel(create) as T
    }
}

/** Wejście do „Kuchni”: lista rozmów albo ekran wybranej rozmowy. [navigate]: id modułu albo „settings”, „products”, „products:new:<kod>”. */
@Composable
fun KitchenLiveScreen(app: BioOsApp, navigate: (String) -> Unit) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    var openId by rememberSaveable { mutableStateOf<Long?>(null) }
    val list = remember { KitchenListController(app.kitchenRepository, SharedKitchenPrefs(app)) }
    val leaveScope = androidx.compose.runtime.rememberCoroutineScope()
    /** Wyjście z rozmowy do listy: puste rozmowy (bez wiadomości) znikają od razu; rozmowy z treścią zostają. */
    fun closeConversation() { openId = null; leaveScope.launch { runCatching { list.purgeEmpty(0L) } } }
    BackHandler(enabled = openId != null) { closeConversation() }
    // sprzątanie: puste rozmowy starsze niż 24 h (np. po zabiciu aplikacji w trakcie rozmowy) oraz puste przy wyjściu z całej zakładki Kuchnia
    androidx.compose.runtime.LaunchedEffect(Unit) { runCatching { list.purgeEmpty(24L * 3_600_000L) } }
    // otwartej rozmowy nie ruszamy przy zniszczeniu ekranu (np. obrót): po przywróceniu nie może wskazywać na usunięty wpis; zniknie po wyjściu do listy albo po 24 h
    val openNow = androidx.compose.runtime.rememberUpdatedState(openId)
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { app.purgeEmptyKitchenConversations(exceptId = openNow.value) } }
    // „Otwórz w Kuchni” z listy przepisów: otwiera rozmowę powiązaną z przepisem
    androidx.compose.runtime.LaunchedEffect(Unit) {
        app.kitchenOpenRequest.collect { req -> if (req != null) { openId = req; app.kitchenOpenRequest.value = null } }
    }

    val id = openId
    if (id == null) {
        KitchenListScreen(list, onOpen = { openId = it })
    } else {
        val vm = remember(id) {
            ViewModelProvider(
                checkNotNull(activity) { "Kuchnia wymaga ComponentActivity" },
                KitchenChatViewModel.Factory { scope ->
                    KitchenChatController(
                        id, app.kitchenBrain, app.kitchenRepository,
                        { ProfileExclusions.of((app.profileRepository.state.value as? ProfileState.Ready)?.profile) },
                        { app.productRepository.lookupBarcode(it) }, scope,
                        { spec -> app.dishService.saveDish(spec) }, app.recipeKitchen,
                        voiceTerms = { app.voiceTerms() }, askModeSetting = app.askModeSetting
                    )
                }
            )["kitchen_$id", KitchenChatViewModel::class.java]
        }
        // produkt ze skanera (plansza poza rozmową → „Użyj w Kuchni”): do szkicu TEJ rozmowy
        androidx.compose.runtime.LaunchedEffect(id) {
            app.kitchenPendingAdd.collect { p ->
                if (p != null && p.conversationId == id) { app.kitchenPendingAdd.value = null; vm.controller.addScannedProduct(p.productName, p.productId, p.grams) }
            }
        }
        // Bezpośrednie przejście omija listę. Nowa rozmowa wczytuje własny szkic
        // oraz zaczyna z pustym polem i własnym ustawieniem trybu AI.
        androidx.compose.runtime.key(id) {
            KitchenChatScreen(vm.controller, list, onBack = { closeConversation() }, navigate = navigate)
        }
    }
}

private val dateFormat = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale("pl", "PL"))

@Composable
fun KitchenListScreen(list: KitchenListController, onOpen: (Long) -> Unit) {
    val scope = rememberCoroutineScope()
    val conversations by list.conversations().collectAsState(initial = emptyList<Conversation>())
    var toDelete by remember { mutableStateOf<Conversation?>(null) }

    toDelete?.let { c ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text("Usunąć rozmowę?") },
            text = { Text("„${com.bioos.domain.kitchen.ConversationTitle.display(c.title, c.createdAtMs)}” zniknie razem z transkryptami: wiadomościami, streszczeniem i szkicem dania. Wpisy w dzienniku i zapisane dania zostają.") },
            confirmButton = { TextButton(onClick = { scope.launch { list.delete(c.id) }; toDelete = null }) { Text("Usuń rozmowę") } },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("Anuluj") } }
        )
    }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Text("Kuchnia", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 12.dp)) }
        item {
            Text(
                if (com.bioos.BuildConfig.BUILD_TYPE == "gpt") "Wpisz lub podyktuj składniki. Kuchnia dobierze produkty z katalogu w telefonie. Ilości możesz uzupełnić w szkicu."
                else "Rozmawiasz pisemnie z asystentem, a on układa szkic dania z Twoich produktów. Wiadomości i lista składników (bez wartości odżywczych) " +
                    "trafiają do dostawcy AI wybranego w Ustawieniach. Liczby kcal/makro zawsze liczy aplikacja z bazy produktów.",
                style = MaterialTheme.typography.bodySmall
            )
        }
        item {
            Button(onClick = { scope.launch { onOpen(list.create()) } }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Nowa rozmowa") }
        }
        if (conversations.isEmpty()) item { Text("Nie masz jeszcze rozmów.", style = MaterialTheme.typography.bodyMedium) }
        items(conversations, key = { it.id }) { c ->
            Card(Modifier.fillMaxWidth().clickable { onOpen(c.id) }) {
                Row(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(com.bioos.domain.kitchen.ConversationTitle.display(c.title, c.createdAtMs), style = MaterialTheme.typography.titleMedium)
                        Text(dateFormat.format(Date(c.updatedAtMs)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { toDelete = c }, modifier = Modifier.heightIn(min = 48.dp)) { Icon(Icons.Default.Delete, contentDescription = "Usuń rozmowę") }
                }
            }
        }
    }
}
