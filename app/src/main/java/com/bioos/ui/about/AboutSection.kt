package com.bioos.ui.about

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import com.bioos.BuildConfig
import com.bioos.data.db.BIO_DB_VERSION

/** Dane identyfikujące zainstalowany build — żeby wiedzieć, czy na telefonie jest aktualna wersja. */
data class BuildInfo(val versionName: String, val commit: String, val builtAt: String, val dbVersion: Int) {
    /** Jednolinijkowy opis do kopiowania w zgłoszeniach: „5.0.0 • a1b2c3d • 2026-11-17 19:30 • baza v23”. */
    fun oneLine() = "$versionName • $commit • $builtAt • baza v$dbVersion"

    companion object {
        fun current() = BuildInfo(BuildConfig.VERSION_NAME, BuildConfig.GIT_HASH, BuildConfig.BUILD_DATE, BIO_DB_VERSION)
    }
}

@Composable
fun AboutSection(info: BuildInfo = BuildInfo.current()) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text("O aplikacji", style = MaterialTheme.typography.titleMedium)
        Text("Wersja: ${info.versionName}")
        Text("Commit: ${info.commit}" + if (info.commit.endsWith("+zmiany")) " (build z niezacommitowanymi zmianami)" else "")
        Text("Data budowy: ${info.builtAt}")
        Text("Schemat bazy: v${info.dbVersion}", style = MaterialTheme.typography.bodySmall)
        PolishGlyphSample()
    }
}

/** Polskie znaki, które MUSZĄ być widoczne poprawnie w każdym kroju użytym w aplikacji (też w trybie ciemnym). */
const val PL_PANGRAM = "Zażółć gęślą jaźń"
const val PL_LOWER = "ą ć ę ł ń ó ś ź ż"
const val PL_UPPER = "Ą Ć Ę Ł Ń Ó Ś Ź Ż"

/**
 * Próbka kroju pisma. Aplikacja NIE osadza własnej czcionki: wszystkie style (czat, blok „Z aplikacji”, szkic, surowa odpowiedź) używają
 * MaterialTheme.typography z FontFamily.Default = domyślna czcionka systemu telefonu. Poniżej ta sama próbka we wszystkich używanych kombinacjach.
 */
@Composable
fun PolishGlyphSample() {
    val t = MaterialTheme.typography
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text("Test polskich znaków (czcionka systemowa: FontFamily.Default)", style = MaterialTheme.typography.labelMedium)
        listOf(
            "bodyMedium (czat)" to t.bodyMedium, "bodySmall (blok „Z aplikacji”, surowa odpowiedź)" to t.bodySmall, "labelSmall (podpisy, paski)" to t.labelSmall,
            "titleSmall (nagłówki szkicu)" to t.titleSmall
        ).forEach { (label, style) ->
            Text("$label: $PL_PANGRAM", style = style)
        }
        Text("Pogrubione: $PL_PANGRAM", style = t.bodyMedium.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Bold))
        Text("Pochylone: $PL_PANGRAM", style = t.bodyMedium.copy(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic))
        Text("Szeryfowe: $PL_PANGRAM", style = t.bodyMedium.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Serif))
        Text("Stałej szerokości: $PL_PANGRAM", style = t.bodyMedium.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace))
        Text("Małe: $PL_LOWER", style = t.bodyMedium)
        Text("Wielkie: $PL_UPPER", style = t.bodyMedium)
    }
}
