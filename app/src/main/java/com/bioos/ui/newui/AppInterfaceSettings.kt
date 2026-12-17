package com.bioos.ui.newui

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.bioos.ui.about.*
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class BundledNotice(val title: String, val asset: String) {
    POLIMORF("PoliMorf i Morfologik", "LEXICON_NOTICE.txt"),
    MATVARE("Matvaretabellen", "MATVARE_NOTICE.txt"),
    CIQUAL("CIQUAL", "CIQUAL_NOTICE.txt"),
    INTER("Krój pisma Inter", "INTER_OFL.txt")
}

@Composable
internal fun AppInterfaceSettings(
    flag: NewUiFlag,
    info: BuildInfo = BuildInfo.current(),
    currentInjuries: String = "",
    onResetTrainer: (suspend (Boolean) -> String)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var copied by remember { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf<BundledNotice?>(null) }
    var confirmReset by rememberSaveable { mutableStateOf(false) }
    var clearInjuries by rememberSaveable(currentInjuries) { mutableStateOf(false) }
    var resetting by remember { mutableStateOf(false) }
    var resetMessage by rememberSaveable { mutableStateOf<String?>(null) }

    BioCard {
        BioSectionLabel("Zainstalowana wersja")
        Text(info.versionName, style = MaterialTheme.typography.headlineSmall)
        Text("Data kompilacji: ${info.builtAt}")
        Text("Rewizja kodu: ${info.commit}")
        Text("Schemat bazy: v${info.dbVersion}")
        BioButton("Kopiuj dane wersji", {
            val clipboard = context.getSystemService(ClipboardManager::class.java)
            clipboard.setPrimaryClip(ClipData.newPlainText("Wersja BioOS", info.oneLine()))
            copied = true
        }, Modifier.fillMaxWidth().padding(top = 8.dp), kind = BioButtonKind.OUTLINED)
        if (copied) Text("Skopiowano dane wersji.", Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodySmall, color = BioTokens.Accent)
        LegacyExportNote()
    }
    SettingsDisclosure("Źródła i licencje", "Dane żywieniowe, polski słownik i krój pisma") {
        DataAttributions()
        OffAttribution()
        BioSectionLabel("Dokumenty w aplikacji")
        BundledNotice.entries.forEach { notice ->
            BioButton(notice.title, { selected = notice }, Modifier.fillMaxWidth(), kind = BioButtonKind.OUTLINED)
        }
    }
    BioCard(tone = BioTone.WARN) {
        BioSectionLabel("Stan trenera · operacja usuwająca historię")
        Text("Resetuj historię trenera (zacznij od nowa)", style = MaterialTheme.typography.titleMedium)
        Text(
            "Usuwa lub zeruje: sesje siłowe, sesje cardio wraz z trasami GPS, aktualny plan i blok siłowy, korekty objętości, raporty check-in, poranne pomiary HRV/gotowości oraz ręczną korektę kalorii względem TDEE. " +
                "Przed resetem tworzona jest automatyczna migawka bazy (do cofnięcia w Kopii zapasowej i eksporcie). " +
                "Profil (płeć, wiek, wzrost), bieżąca waga, pomiary obwodów, produkty, dania, przepisy i dziennik diety pozostają bez zmian.",
            style = MaterialTheme.typography.bodySmall,
            color = BioTokens.TextSecondary
        )
        if (currentInjuries.isNotBlank()) {
            Text(
                "! W profilu są wpisane ograniczenia stawów: „$currentInjuries”. Przy resecie możesz je od razu wyzerować.",
                style = MaterialTheme.typography.bodySmall,
                color = BioTokens.Warn
            )
        }
        BioButton(
            if (resetting) "Resetowanie…" else "Resetuj historię trenera",
            { confirmReset = true },
            Modifier.fillMaxWidth().padding(top = 8.dp),
            kind = BioButtonKind.DANGER,
            enabled = !resetting
        )
        resetMessage?.let { msg ->
            Text(
                msg,
                Modifier.semantics { liveRegion = LiveRegionMode.Polite }.padding(top = 4.dp),
                style = MaterialTheme.typography.bodySmall,
                color = if (msg.startsWith("!")) BioTokens.Warn else BioTokens.Accent
            )
        }
    }
    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { if (!resetting) confirmReset = false },
            title = { Text("Zresetować historię trenera?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Przed resetem aplikacja utworzy automatyczną migawkę bazy danych (możesz ją cofnąć w Ustawieniach → Kopia zapasowa i eksport).\n\n" +
                            "Usunięte lub wyzerowane zostaną: sesje siłowe, sesje cardio z trasami GPS, wygenerowany plan i blok siłowy, korekty objętości, raporty check-in, historia porannej gotowości (HRV) oraz ręczna korekta kalorii względem TDEE.\n\n" +
                            "Uwaga: ręczna korekta kalorii jest zapisana w ustawieniach aplikacji (poza bazą SQLite), więc cofnięcie migawki jej nie przywróci.\n\n" +
                            "Profil, waga, pomiary ciała, produkty, dania, przepisy i dziennik diety pozostają bez zmian."
                    )
                    if (currentInjuries.isNotBlank()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = clearInjuries, onCheckedChange = { clearInjuries = it })
                            Text("Wyczyść wpisane ograniczenia stawów („$currentInjuries”)", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmReset = false }, enabled = !resetting) { Text("Anuluj") }
            },
            confirmButton = {
                TextButton(
                    enabled = !resetting,
                    colors = ButtonDefaults.textButtonColors(contentColor = BioTokens.Danger),
                    onClick = {
                        val app = context.applicationContext as? com.bioos.BioOsApp
                        val fallback: (suspend (Boolean) -> String)? = if (app != null) { clear -> app.resetTrainerHistory(clear) } else null
                        val action = onResetTrainer ?: fallback
                        if (action != null) {
                            resetting = true
                            scope.launch {
                                try {
                                    resetMessage = action(clearInjuries)
                                } finally {
                                    resetting = false
                                    confirmReset = false
                                }
                            }
                        } else {
                            confirmReset = false
                        }
                    }
                ) { Text("Resetuj historię") }
            }
        )
    }
    selected?.let { notice ->
        val body by produceState<String?>(null, notice) {
            val text = withContext(Dispatchers.IO) {
                try {
                    context.assets.open(notice.asset).bufferedReader(Charsets.UTF_8).use { it.readText() }
                } catch (_: IOException) {
                    "! Nie udało się odczytać dokumentu."
                }
            }
            // Zapis stanu na wątku głównym: w testach (UnconfinedTestDispatcher) kontynuacja po IO wraca na wątku roboczym i zapis bywa gubiony
            withContext(Dispatchers.Main) { value = text }
        }
        AlertDialog(onDismissRequest = { selected = null }, title = { Text(notice.title) }, text = {
            Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState())) {
                Text(body ?: "Wczytywanie…", style = MaterialTheme.typography.bodySmall)
            }
        }, confirmButton = { TextButton(onClick = { selected = null }) { Text("Zamknij") } })
    }
}
