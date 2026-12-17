package com.bioos.ui.newui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.bioos.domain.nutrition.DailyTargets
import com.bioos.domain.format.PolishNumbers
import com.bioos.domain.profile.UserProfile
import com.bioos.ui.nav.AppRoute

internal enum class SettingsPage(val title: String) {
    HOME("Ustawienia"), PROFILE("Profil i sprzęt"), HEART("Tętno i kalorie"), HR_FORMULA("Wzór HRmax"), HR_TEST("Test wysiłkowy"),
    FOOD("Produkty i preferencje"), VOICE("Głos i mikrofon"), MODELS("Modele AI i prywatność"),
    REMINDERS("Powiadomienia i przypomnienia"), BACKUP("Kopia zapasowa i eksport"), APP("Interfejs i aplikacja")
}

@Composable
internal fun SettingsLayout(
    page: SettingsPage?, onBack: () -> Unit, homeScroll: ScrollState, content: @Composable ColumnScope.() -> Unit
) {
    Column(Modifier.fillMaxSize().imePadding()) {
        if (page != null) {
            Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Wstecz") }
                Text(page.title, style = MaterialTheme.typography.titleLarge)
            }
        }
        key(page) {
            if (page == SettingsPage.PROFILE) Column(Modifier.fillMaxSize(), content = content)
            else {
                val scroll = if (page == SettingsPage.HOME) homeScroll else rememberScrollState()
                Column(Modifier.fillMaxSize().verticalScroll(scroll).testTag("settings_content").padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(if (page == SettingsPage.HOME) 12.dp else 8.dp), content = content)
            }
        }
    }
}

@Composable
internal fun SettingsHome(
    profile: UserProfile, h9: String, onOpen: (SettingsPage) -> Unit, onRoute: (AppRoute) -> Unit,
    onToggleH9: () -> Unit, h9Action: String
) {
    BioCard(tone = BioTone.OK) {
        BioSectionLabel("Profil", tone = BioTone.OK)
        Text("Cel: ${profile.goal.label}", style = MaterialTheme.typography.headlineSmall)
        val target = profile.targetWeightKg?.let { " → ${PolishNumbers.kg(it)}" }.orEmpty()
        Text("${PolishNumbers.kg(profile.weightKg)}$target · ${profile.heightCm} cm")
        val bmr = "%,d".format(java.util.Locale.forLanguageTag("pl-PL"), DailyTargets.bmrKcal(profile))
        Text("Podstawowa przemiana materii: $bmr kcal", color = BioTokens.TextSecondary,
            style = MaterialTheme.typography.bodySmall)
    }
    BioSectionLabel("Biometria i trening")
    BioCard {
        val eqDetail = buildString {
            append("Dni treningowe: ${profile.trainingDays} · ${profile.equipment.label}")
            profile.injuries.trim().takeIf { it.isNotEmpty() }?.let { append(" · ograniczenia: $it") }
        }
        SettingsRow(Icons.Outlined.PersonOutline, SettingsPage.PROFILE.title, eqDetail) { onOpen(SettingsPage.PROFILE) }
        SettingsRow(Icons.Outlined.FavoriteBorder, SettingsPage.HEART.title, "Tętno spoczynkowe, zakres cardio i korekta kalorii") { onOpen(SettingsPage.HEART) }
        SettingsRow(Icons.Outlined.Straighten, "Pomiary ciała", "Obwody, waga i fotografie") { onRoute(AppRoute.BODY) }
        SettingsRow(Icons.Outlined.FitnessCenter, "Plan treningowy", "Sesje i progresja") { onRoute(AppRoute.STRENGTH) }
    }
    BioSectionLabel("Dieta i kuchnia")
    BioCard {
        SettingsRow(Icons.Outlined.Restaurant, SettingsPage.FOOD.title, "Bazy referencyjne, dziennik poprawek i mikroelementy") { onOpen(SettingsPage.FOOD) }
        SettingsRow(Icons.Outlined.Mic, SettingsPage.VOICE.title, "Lektor treningowy i nasłuch w kuchni") { onOpen(SettingsPage.VOICE) }
    }
    BioSectionLabel("Urządzenia")
    BioCard {
        Text("Polar H9", style = MaterialTheme.typography.titleMedium)
        Text(h9, color = BioTokens.TextSecondary)
        BioButton(h9Action, onToggleH9, kind = BioButtonKind.OUTLINED)
        SettingsRow(Icons.Outlined.LocationOn, "Cardio i GPS", "Trasa i pomiar treningu") { onRoute(AppRoute.CARDIO) }
    }
    BioSectionLabel("System")
    BioCard {
        SettingsRow(Icons.Outlined.Psychology, SettingsPage.MODELS.title, "Dostawcy, klucze i zakres wysyłanych danych") { onOpen(SettingsPage.MODELS) }
        SettingsRow(Icons.Outlined.Notifications, SettingsPage.REMINDERS.title, "Poranek i niedzielny check-in") { onOpen(SettingsPage.REMINDERS) }
        SettingsRow(Icons.Outlined.Backup, SettingsPage.BACKUP.title, "Kopia i przywracanie bazy, kopie automatyczne, produkty i CSV") { onOpen(SettingsPage.BACKUP) }
        SettingsRow(Icons.Outlined.Settings, SettingsPage.APP.title, "Reset historii trenera, wersja i licencje") { onOpen(SettingsPage.APP) }
    }
}

@Composable
internal fun SettingsNumber(label: String, unit: String, value: String, signed: Boolean = false, isError: Boolean = false, onChange: (String) -> Unit) {
    OutlinedTextField(value, onChange, Modifier.fillMaxWidth().padding(vertical = 4.dp), singleLine = true,
        isError = isError,
        label = { Text(label) }, suffix = { Text(unit) },
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
            keyboardType = if (signed) androidx.compose.ui.text.input.KeyboardType.Text else androidx.compose.ui.text.input.KeyboardType.Number
        ))
}

@Composable
private fun SettingsRow(icon: ImageVector, title: String, detail: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(role = Role.Button, onClick = onClick).padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = BioTokens.Accent, modifier = Modifier.size(22.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
        }
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = BioTokens.TextSecondary)
    }
}
