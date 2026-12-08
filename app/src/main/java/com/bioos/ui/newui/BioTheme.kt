package com.bioos.ui.newui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Motyw aplikacji zależny od flagi „Nowy interfejs”. Flaga wyłączona = dotychczasowy `darkColorScheme()` bez zmian.
 */
@Composable
fun BioThemeSwitch(flag: NewUiFlag, content: @Composable () -> Unit) {
    val on by flag.enabled.collectAsState()
    // JEDNA instancja MaterialTheme (parametry zależne od flagi): przełączenie flagi nie niszczy stanu ekranów (zakładka, otwarte Ustawienia)
    val defaults = androidx.compose.runtime.remember { darkColorScheme() }
    MaterialTheme(
        colorScheme = if (on) BioTokens.colorScheme else defaults,
        typography = if (on) BioTypography.typography else androidx.compose.material3.Typography(),
        shapes = if (on) BioTokens.shapes else androidx.compose.material3.Shapes(),
        content = { CompositionLocalProvider(LocalDecimalComma provides on, content = content) }
    )
}

/** Nowy interfejs pokazuje liczby dziesiętne z przecinkiem; karty współdzielone ze starym układem (waga, wpis dziennika) przepuszczają gotowe teksty przez [dec]. Stary układ: bez zmian (kropka jak dotąd). */
val LocalDecimalComma = staticCompositionLocalOf { false }

@Composable
fun dec(text: String): String = if (LocalDecimalComma.current) com.bioos.domain.format.PolishNumbers.commaDecimals(text) else text

/** Domyślna wartość parametru `newUi` ekranów: flaga z aplikacji (w testach bez BioOsApp = wyłączona; testy podają wartość jawnie). */
@Composable
fun defaultNewUi(): Boolean {
    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext as? com.bioos.BioOsApp
    val flag = app?.newUi ?: androidx.compose.runtime.remember { NewUiFlag() }
    return rememberNewUi(flag)
}

/** Czy nowy interfejs jest włączony (rozgałęzienia ekranów). */
@Composable
fun rememberNewUi(flag: NewUiFlag): Boolean { val on by flag.enabled.collectAsState(); return on }
