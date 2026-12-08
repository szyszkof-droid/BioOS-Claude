package com.bioos.ui.newui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.bioos.domain.nutrition.DayKeys
import com.bioos.domain.readiness.MorningStatus
import kotlinx.coroutines.delay

/** Klucz „dziś”, który sam się odświeża o północy (ekran otwarty przez północ nie zostaje na wczorajszym dniu); zapis dnia wyznacza chwila zapisu, nie ten klucz. */
@Composable
fun rememberDayKey(): String {
    var key by remember { mutableStateOf(DayKeys.of(System.currentTimeMillis())) }
    LaunchedEffect(key) {
        delay(MorningStatus.msToNextMidnight(System.currentTimeMillis()) + 500L)
        key = DayKeys.of(System.currentTimeMillis())
    }
    return key
}
