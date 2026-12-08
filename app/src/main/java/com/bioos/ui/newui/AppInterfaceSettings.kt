package com.bioos.ui.newui

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.bioos.ui.about.*
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class BundledNotice(val title: String, val asset: String) {
    POLIMORF("PoliMorf i Morfologik", "LEXICON_NOTICE.txt"),
    MATVARE("Matvaretabellen", "MATVARE_NOTICE.txt"),
    CIQUAL("CIQUAL", "CIQUAL_NOTICE.txt"),
    INTER("Krój pisma Inter", "INTER_OFL.txt")
}

@Composable
internal fun AppInterfaceSettings(flag: NewUiFlag, info: BuildInfo = BuildInfo.current()) {
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf<BundledNotice?>(null) }
    BioCard {
        BioSectionLabel("Wygląd")
        InterfaceToggle(flag)
    }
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
    SettingsDisclosure("Testy rozpoznawania", "Odczyt etykiet na telefonie i import przepisów przez AI") {
        LabelEvalSection()
        HorizontalDivider(color = BioTokens.Outline)
        RecipeEvalSection()
    }
    selected?.let { notice ->
        val body by produceState<String?>(null, notice) {
            value = withContext(Dispatchers.IO) {
                try {
                    context.assets.open(notice.asset).bufferedReader(Charsets.UTF_8).use { it.readText() }
                } catch (_: IOException) {
                    "! Nie udało się odczytać dokumentu."
                }
            }
        }
        AlertDialog(onDismissRequest = { selected = null }, title = { Text(notice.title) }, text = {
            Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState())) {
                Text(body ?: "Wczytywanie…", style = MaterialTheme.typography.bodySmall)
            }
        }, confirmButton = { TextButton(onClick = { selected = null }) { Text("Zamknij") } })
    }
}
