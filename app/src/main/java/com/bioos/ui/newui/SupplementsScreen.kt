package com.bioos.ui.newui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.bioos.data.db.BioDao
import com.bioos.data.micro.LogMicroMapper
import com.bioos.data.micro.ScheduledSupplement
import com.bioos.data.micro.SupplementSchedule
import com.bioos.domain.micro.Micro
import com.bioos.domain.micro.MicroReport
import com.bioos.domain.nutrition.MicroNorms
import com.bioos.domain.profile.UserProfile
import com.bioos.ui.nutrition.formatMicro
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

@Composable
internal fun SupplementsScreen(schedule: SupplementSchedule, dao: BioDao, profile: UserProfile) {
    val day = rememberDayKey()
    val entries by schedule.entries.collectAsState()
    var adding by rememberSaveable { mutableStateOf(false) }
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var removeId by rememberSaveable { mutableStateOf<String?>(null) }
    val editing = entries.find { it.id == editingId }
    if (adding || editing != null) key(editingId) {
        SupplementEditor(editing, onCancel = { adding = false; editingId = null }) { name, portion, timing ->
            schedule.save(editingId, name, portion, timing)
            adding = false
            editingId = null
        }
    }
    entries.find { it.id == removeId }?.let { entry ->
        AlertDialog(onDismissRequest = { removeId = null }, containerColor = BioTokens.Surface,
            title = { Text("Usunąć z harmonogramu?") }, text = { Text(entry.name) },
            confirmButton = { BioButton("Usuń", { schedule.remove(entry.id); removeId = null }, kind = BioButtonKind.DANGER) },
            dismissButton = { TextButton({ removeId = null }) { Text("Anuluj") } })
    }

    val taken = entries.count { it.takenOn == day }
    val date = LocalDate.parse(day).format(DateTimeFormatter.ofPattern("d MMMM", Locale.forLanguageTag("pl-PL")))
    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                BioCard {
                    Text("Status suplementacji na dziś", style = MaterialTheme.typography.titleLarge)
                    if (entries.isEmpty()) {
                        Text("Brak zaplanowanych dawek", Modifier.padding(top = 8.dp), color = BioTokens.TextSecondary)
                    } else {
                        val fraction = taken.toFloat() / entries.size
                        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("$taken z ${entries.size}", Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium)
                            Text("${(fraction * 100).roundToInt()}%", color = BioTokens.Accent)
                        }
                        LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth(),
                            color = BioTokens.Accent, trackColor = BioTokens.Outline)
                        val pending = entries.filter { it.takenOn != day }
                        if (pending.isNotEmpty()) Text(pending.joinToString(", ", prefix = "Pozostało na dziś · ") { it.name },
                            Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Zaplanowane suplementy", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Text(date, color = BioTokens.TextSecondary, style = MaterialTheme.typography.bodySmall)
                }
            }
            items(entries, key = { it.id }) { entry ->
                val checked = entry.takenOn == day
                var menu by remember { mutableStateOf(false) }
                BioCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Row(Modifier.weight(1f).heightIn(min = BioTokens.MinTouch)
                            .toggleable(checked, role = Role.Checkbox) { schedule.mark(entry.id, com.bioos.domain.nutrition.DayKeys.of(System.currentTimeMillis()), it) },
                            verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked, onCheckedChange = null)
                            Column(Modifier.padding(start = 12.dp)) {
                                Text(entry.name, style = MaterialTheme.typography.titleMedium)
                                val status = if (checked) "Przyjęto" else "Zaplanowano"
                                Text(listOf(entry.portion, entry.timing, status).filter(String::isNotBlank).joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (checked) BioTokens.Accent else BioTokens.TextSecondary)
                            }
                        }
                        Box {
                            IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, "Opcje · ${entry.name}") }
                            DropdownMenu(menu, { menu = false }) {
                                DropdownMenuItem(text = { Text("Edytuj") }, onClick = { menu = false; editingId = entry.id })
                                DropdownMenuItem(text = { Text("Usuń z harmonogramu") }, onClick = { menu = false; removeId = entry.id })
                            }
                        }
                    }
                }
            }
            item { DietaryMicrosCard(dao, day, profile) }
        }
        BioBottomActionBar(solid = true) {
            BioButton("Dodaj suplement", { adding = true }, Modifier.fillMaxWidth(), icon = Icons.Default.Add)
        }
    }
}

@Composable
private fun SupplementEditor(entry: ScheduledSupplement?, onCancel: () -> Unit, onSave: (String, String, String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(entry?.name.orEmpty()) }
    var portion by rememberSaveable { mutableStateOf(entry?.portion.orEmpty()) }
    var timing by rememberSaveable { mutableStateOf(entry?.timing.orEmpty()) }
    AlertDialog(onDismissRequest = onCancel, containerColor = BioTokens.Surface,
        title = { Text(if (entry == null) "Dodaj suplement" else "Edytuj suplement") },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(name, { name = it }, label = { Text("Nazwa suplementu") }, singleLine = true)
            OutlinedTextField(portion, { portion = it }, label = { Text("Porcja (opcjonalnie)") }, singleLine = true)
            OutlinedTextField(timing, { timing = it }, label = { Text("Pora przyjęcia (opcjonalnie)") }, singleLine = true)
        } },
        confirmButton = { TextButton({ onSave(name, portion, timing) }, enabled = name.isNotBlank()) { Text("Zapisz") } },
        dismissButton = { TextButton(onCancel) { Text("Anuluj") } })
}

@Composable
private fun DietaryMicrosCard(dao: BioDao, day: String, profile: UserProfile) {
    val logs = key(day, dao) { remember { dao.observeNutritionForDay(day) }.collectAsState(initial = null).value }
    val entries = remember(logs) { logs.orEmpty().map(LogMicroMapper::toLogged) }
    val rows = remember(entries, profile.sex, profile.ageYears) {
        MicroReport.today(entries, MicroNorms.DEFAULT, profile.sex, profile.ageYears).associateBy { it.micro }
    }
    val shown = listOf(Micro.SODIUM, Micro.POTASSIUM, Micro.CALCIUM, Micro.FIBER)
    BioCard {
        Text("Mikroskładniki z diety", style = MaterialTheme.typography.titleMedium)
        when {
            logs == null -> Text("Wczytywanie dziennika…", color = BioTokens.TextSecondary)
            entries.isEmpty() -> Text("Brak wpisów w dzisiejszym dzienniku", color = BioTokens.TextSecondary)
            else -> {
                for (micro in shown) {
                    val row = rows.getValue(micro)
                    val missing = row.value == 0.0 && entries.all { it.isMissing(micro) || (!micro.legacy && micro !in it.extra) }
                    val partial = row.incomplete || entries.any { !micro.legacy && micro !in it.extra }
                    val amount = if (missing) "—" else formatMicro(micro, row.value)
                    val norm = row.norm?.takeIf { row.percent != null }?.let {
                        " / ${formatMicro(micro, it.amount)} (${it.kind.name})"
                    }.orEmpty()
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(micro.label, Modifier.weight(1f))
                        Text(amount + norm, style = MaterialTheme.typography.bodySmall)
                    }
                    if (!missing) row.percent?.let { percent ->
                        Text("${percent.roundToInt()}%", style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
                        LinearProgressIndicator(progress = { (percent / 100).toFloat().coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(), color = BioTokens.Accent, trackColor = BioTokens.Outline)
                    }
                    if (partial || row.ai) {
                        Text(listOfNotNull("Niepełne dane".takeIf { partial }, "Wartość szacunkowa".takeIf { row.ai })
                            .joinToString(" · ", prefix = "! "), style = MaterialTheme.typography.bodySmall, color = BioTokens.Warn)
                    }
                }
            }
        }
    }
}
