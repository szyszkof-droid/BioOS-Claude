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
    }
}
