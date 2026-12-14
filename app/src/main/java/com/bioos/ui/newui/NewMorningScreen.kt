package com.bioos.ui.newui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Plansza „Dziś: check-in poranny” (2g1; tylko z flagą „Nowy interfejs”; trasa `today:checkin`, wstecz = Dziś): TEN SAM komponent co karta „Poranek” na Dziś ([NewMorningCard]) pełnoekranowo —
 * waga, sen, suwak gotowości 1–10 (bez wartości domyślnej), „Zapisz poranek” / „Zaktualizuj poranek”, decyzja dnia — oraz poranny HRV jako OPCJONALNY osobny pomiar (wymaga paska H9; przy
 * rozłączonym pasku start jest nieaktywny z powodem w karcie HRV). Pasek akcji pod listą (nie zasłania pól przy klawiaturze): „Pomiń dziś” (tylko zamyka, bez zapisu stanu) albo, gdy poranek jest
 * zapisany, „Gotowe” (a przy niezapisanych zmianach — „Zapisz i wróć” oraz potwierdzenie przy wyjściu).
 */
@Composable
fun NewMorningScreen(
    dateText: String,
    state: NewMorningState,
    saved: Boolean,
    hrv: @Composable () -> Unit,
    hrvExtras: @Composable () -> Unit,
    onClose: () -> Unit,
    hasUnsavedChanges: Boolean = false,
    onSaveAndClose: (() -> Unit)? = null,
    onDiscardChanges: (() -> Unit)? = null
) {
    var confirmUnsaved by rememberSaveable { mutableStateOf(false) }
    val requestExit: () -> Unit = {
        if (hasUnsavedChanges) confirmUnsaved = true else onClose()
    }
    BackHandler(onBack = requestExit)

    if (confirmUnsaved) {
        AlertDialog(
            onDismissRequest = { confirmUnsaved = false },
            containerColor = BioTokens.Surface,
            title = { Text("Niezapisane zmiany", color = BioTokens.Text) },
            text = { Text("Wprowadzone zmiany poranka nie zostały zapisane.", color = BioTokens.TextSecondary) },
            confirmButton = {
                TextButton(onClick = {
                    confirmUnsaved = false
                    if (onSaveAndClose != null) onSaveAndClose() else state.onSave()
                }) { Text("Zapisz i wróć", color = BioTokens.Accent) }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = {
                        confirmUnsaved = false
                        onDiscardChanges?.invoke()
                        onClose()
                    }) { Text("Odrzuć", color = BioTokens.Danger) }
                    TextButton(onClick = { confirmUnsaved = false }) { Text("Zostać") }
                }
            }
        )
    }

    Column(Modifier.fillMaxSize().imePadding().testTag("new_morning_screen")) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Column {
                    Text("Dziś: check-in poranny", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = BioTokens.Text, modifier = Modifier.testTag("morning_screen_title"))
                    Text(dateText, fontSize = BioTokens.Small, color = BioTokens.TextSecondary)
                }
            }
            item { NewMorningCard(state) }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("HRV (opcjonalne, wymaga paska H9)", fontSize = BioTokens.Small, fontWeight = FontWeight.SemiBold, color = BioTokens.TextSecondary, modifier = Modifier.testTag("morning_hrv_caption"))
                    hrv()
                    hrvExtras()
                }
            }
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp).testTag("morning_bar")) {
            if (state.message != null && state.messageIsError) {
                Text(
                    state.message,
                    fontSize = BioTokens.Small,
                    color = BioTokens.Danger,
                    modifier = Modifier.padding(bottom = 6.dp).testTag("morning_bar_error")
                )
            }
            when {
                saved && hasUnsavedChanges && onSaveAndClose != null ->
                    BioButton("Zapisz i wróć", onSaveAndClose, Modifier.fillMaxWidth().testTag("morning_done"), enabled = !state.saving, height = BioTokens.PrimaryActionHeight)
                saved ->
                    BioButton("Gotowe", requestExit, Modifier.fillMaxWidth().testTag("morning_done"), height = BioTokens.PrimaryActionHeight)
                else ->
                    BioButton("Pomiń dziś", requestExit, Modifier.fillMaxWidth().testTag("morning_skip"), kind = BioButtonKind.OUTLINED, height = BioTokens.ActionHeight)
            }
        }
    }
}
