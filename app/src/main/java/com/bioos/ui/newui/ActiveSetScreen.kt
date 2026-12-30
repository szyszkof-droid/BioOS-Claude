package com.bioos.ui.newui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.bioos.core.bus.HeartRateSnapshot
import com.bioos.data.db.StrengthSetEntity
import com.bioos.data.strength.reserve
import com.bioos.data.strength.role
import com.bioos.domain.strength.LoadOptions
import com.bioos.domain.strength.PlannedExercise
import com.bioos.domain.strength.SetEntry
import com.bioos.domain.strength.SetEntryResult
import java.util.Locale

private fun clockText(seconds: Long): String = String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60)
internal fun setKg(value: Float): String = value.toString().removeSuffix(".0").replace('.', ',')

@Composable
internal fun ActiveSetScreen(
    exerciseName: String, onName: (String) -> Unit, planned: PlannedExercise?, sets: List<StrengthSetEntity>, sessionSets: List<StrengthSetEntity>,
    target: String?, message: String?, bpm: Int?, alert: Boolean, alertThreshold: Int, sessionStart: Long?, nowMs: Long,
    favorite: Boolean, onFavorite: () -> Unit, onBack: () -> Unit, onAtlas: () -> Unit, onSave: () -> Unit,
    canSave: Boolean, onFinish: (() -> Unit)?, editor: @Composable () -> Unit, rest: @Composable () -> Unit,
    onSwap: (() -> Unit)? = null, ownSetCount: Int? = null, zone5Threshold: Int? = null, rirHint: String? = null,
    onUndoLastSet: (() -> Unit)? = null,
    onTechnique: ((StrengthSetEntity) -> Unit)? = null,
    onEditSet: ((StrengthSetEntity, Float, Int, Int) -> Unit)? = null,
    onDeleteSet: ((StrengthSetEntity) -> Unit)? = null,
    onCancelSession: (() -> Unit)? = null,
    stopped: Boolean = false,
    live: @Composable () -> Unit
) {
    val number = sets.count { it.role.countsForVolume } + 1
    val targetSets = planned?.sets ?: ownSetCount
    var editingName by rememberSaveable { mutableStateOf(exerciseName.isBlank()) }
    var editingSet by remember { mutableStateOf<StrengthSetEntity?>(null) }
    var confirmCancel by rememberSaveable { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, focusManager) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) focusManager.clearFocus(force = true)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    editingSet?.let { targetSet ->
        EditLoggedSetDialog(
            set = targetSet,
            onDismiss = { editingSet = null },
            onSave = { kg, reps, rir ->
                editingSet = null
                onEditSet?.invoke(targetSet, kg, reps, rir)
            },
            onTechnique = onTechnique?.let { change ->
                {
                    editingSet = null
                    change(targetSet)
                }
            },
            onDelete = onDeleteSet?.let { del ->
                {
                    editingSet = null
                    del(targetSet)
                }
            }
        )
    }

    if (confirmCancel) {
        AlertDialog(
            onDismissRequest = { confirmCancel = false },
            containerColor = BioTokens.Surface,
            title = { Text("Anulować trening?", color = BioTokens.Text) },
            text = { Text("Wszystkie zapisane serie tej sesji zostaną trwale usunięte. Dzień planu pozostanie bez zmian.", color = BioTokens.TextSecondary) },
            confirmButton = {
                BioButton("Usuń sesję", { confirmCancel = false; onCancelSession?.invoke() }, kind = BioButtonKind.DANGER)
            },
            dismissButton = {
                TextButton(onClick = { confirmCancel = false }) { Text("Wróć") }
            }
        )
    }
    val background = if (alert || zone5Threshold != null) BioTokens.DangerContainer else BioTokens.Background
    Column(Modifier.fillMaxSize().imePadding().background(background).testTag("active_set")) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onBack, Modifier.size(48.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Wróć do planu dnia") }
            Text("Aktywna seria", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            Text("Czas sesji · " + (sessionStart?.let { clockText(((nowMs - it) / 1000).coerceAtLeast(0)) } ?: "—"),
                Modifier.padding(end = 16.dp), style = MaterialTheme.typography.titleMedium, color = BioTokens.TextSecondary)
        }
        if (zone5Threshold != null) Text("! Strefa 5 · $bpm bpm · próg $zone5Threshold bpm",
            Modifier.padding(horizontal = 16.dp, vertical = 6.dp).testTag("set_zone5_alert"),
            color = BioTokens.Danger, style = MaterialTheme.typography.titleMedium)
        else if (alert) Text("! Alert tętna: $bpm BPM · próg $alertThreshold BPM. Odłóż ciężar.",
            Modifier.padding(horizontal = 16.dp, vertical = 6.dp).testTag("set_hr_alert"), color = BioTokens.Danger,
            style = MaterialTheme.typography.titleMedium)
        LazyColumn(Modifier.weight(1f).fillMaxWidth().testTag("set_content"), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                BioCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(planned?.let { "Ćwiczenie ${it.position + 1} · Serie w planie: ${it.sets}" } ?: "Ćwiczenie spoza planu",
                            Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = BioTokens.Accent)
                        Text("H9 · ${bpm?.let { "$it BPM" } ?: "—"}", style = MaterialTheme.typography.labelLarge)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (editingName) OutlinedTextField(exerciseName, onName, Modifier.weight(1f), singleLine = true, label = { Text("Ćwiczenie") })
                        else Text(exerciseName, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                        IconButton({ editingName = !editingName }, Modifier.size(48.dp)) {
                            Icon(if (editingName) Icons.Outlined.Check else Icons.Outlined.Edit, if (editingName) "Gotowe" else "Edytuj nazwę ćwiczenia")
                        }
                        IconButton(onFavorite, Modifier.size(48.dp), enabled = exerciseName.isNotBlank()) {
                            Icon(if (favorite) Icons.Outlined.Star else Icons.Outlined.StarBorder, if (favorite) "Usuń z ulubionych" else "Dodaj do ulubionych")
                        }
                    }
                    Text("Seria $number" + (targetSets?.takeIf { number <= it }?.let { " / $it" } ?: ""),
                        style = MaterialTheme.typography.titleMedium, color = BioTokens.Accent)
                    if (stopped) Text(requireNotNull(com.bioos.domain.strength.ReturnState.STOP.reason), color = BioTokens.Danger)
                    else Text("Cel: ${target ?: "—"}", style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
                    sets.takeLast(2).forEachIndexed { index, set ->
                        HorizontalDivider(Modifier.padding(vertical = 4.dp), color = BioTokens.Outline)
                        Text("✓ Seria ${sets.size - minOf(2, sets.size) + index + 1} · ${setKg(set.weightKg)} kg × ${set.reps} · zapisano",
                            style = MaterialTheme.typography.bodySmall, color = BioTokens.Accent)
                    }
                }
            }
            if (sessionStart != null || sets.isNotEmpty()) item(key = "rest") { rest() }
            if (rirHint != null) item(key = "rir_hint") {
                BioCard(tone = BioTone.WARN, modifier = Modifier.testTag("rir_calibration_hint")) {
                    Text(rirHint, style = MaterialTheme.typography.bodySmall, color = BioTokens.Text)
                }
            }
            item(key = "entry") { BioCard { BioSectionLabel("Rejestracja serii $number"); editor() } }
            if (sessionStart == null && sets.isEmpty()) item(key = "rest") { rest() }
            item { live() }
            item { BioSectionLabel("Serie w tej sesji · ${sessionSets.size}") }
            if (sessionSets.isNotEmpty() && onUndoLastSet != null) {
                item(key = "undo_last_set") {
                    BioButton("Cofnij ostatnią serię", onUndoLastSet, Modifier.fillMaxWidth().testTag("undo_last_set"), kind = BioButtonKind.OUTLINED)
                }
            }
            if (sessionSets.isEmpty()) item { Text("Brak zapisanych serii.", style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary) }
            itemsIndexed(sessionSets, key = { _, set -> set.id }) { index, set ->
                val restTxt = if (set.restSecondsBeforeSet > 0) "${set.restSecondsBeforeSet} s" else "—"
                BioCard {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${index + 1}. ${set.exerciseName}", style = MaterialTheme.typography.labelMedium, color = BioTokens.Accent)
                            Text("${setKg(set.weightKg)} kg × ${set.reps} · RIR ${set.reserve ?: "—"}", style = MaterialTheme.typography.titleMedium)
                        Text(set.sessionLabel(), style = MaterialTheme.typography.bodySmall)
                            Text("Przerwa przed serią: $restTxt · Szczyt: ${set.peakBpm?.let { "$it BPM" } ?: "—"}",
                                style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
                        }
                        if (onEditSet != null || onDeleteSet != null) {
                            IconButton(
                                onClick = { editingSet = set },
                                modifier = Modifier.size(48.dp).testTag("edit_set_${set.id}")
                            ) {
                                Icon(Icons.Outlined.Edit, "Edytuj serię ${index + 1}", tint = BioTokens.TextSecondary)
                            }
                        }
                    }
                }
            }
            item { BioButton("Technika w Atlasie", onAtlas, Modifier.fillMaxWidth(), kind = BioButtonKind.OUTLINED) }
            if (onSwap != null) item { BioButton("Zamień ćwiczenie", onSwap, Modifier.fillMaxWidth(), kind = BioButtonKind.OUTLINED) }
            if (onFinish != null) item { BioButton("Zakończ trening", onFinish, Modifier.fillMaxWidth(), kind = BioButtonKind.GHOST) }
            if (onCancelSession != null) {
                item {
                    BioButton("Anuluj trening (usuń sesję)", { confirmCancel = true }, Modifier.fillMaxWidth().testTag("cancel_session"), kind = BioButtonKind.GHOST)
                }
            }
        }
        BioBottomActionBar(solid = true) {
            if (message != null) Text(message, Modifier.padding(bottom = 4.dp), style = MaterialTheme.typography.bodySmall)
            BioButton("Zapisz serię $number", onSave, Modifier.fillMaxWidth().testTag("set_save"), enabled = canSave, icon = Icons.Outlined.Check)
        }
    }
}

@Composable
internal fun ActiveSetEditor(weight: String, reps: String, rir: String, step: Float, onWeight: (String) -> Unit,
                            onReps: (String) -> Unit, onRir: (String) -> Unit, onReset: (() -> Unit)?, equipment: LoadOptions? = null) {
    val kg = weight.replace(',', '.').toFloatOrNull()?.takeIf { it.isFinite() && it >= 0f }
    val down = if (equipment == null) kg?.takeIf { it > 0 }?.let { (it - step).coerceAtLeast(0f) }
        else equipment.levels.lastOrNull { kg != null && it < kg }
    val up = if (equipment == null) (kg ?: 0f).takeIf { it < SetEntry.MAX_WEIGHT_KG }
        ?.let { (it + step).coerceAtMost(SetEntry.MAX_WEIGHT_KG) }
        else equipment.levels.firstOrNull { it > (kg ?: 0f) }
    SetStepper("Obciążenie (kg)", weight, onWeight, if (equipment == null) setKg(step) else "", KeyboardType.Decimal,
        minus = down?.let { { onWeight(setKg(it)) } },
        plus = up?.let { { onWeight(setKg(it)) } })
    val count = reps.toIntOrNull() ?: 0
    SetStepper("Powtórzenia", reps, onReps, "1", KeyboardType.Number,
        minus = if (count > 1) ({ onReps((count - 1).coerceAtMost(200).toString()) }) else null,
        plus = if (count < 200) ({ onReps((count + 1).coerceAtLeast(1).toString()) }) else null)
    val reserve = rir.toIntOrNull()
    Text("Zapas powtórzeń (RIR) · RPE ${reserve?.takeIf { it in 0..10 }?.let { 10 - it } ?: "—"}", style = MaterialTheme.typography.labelMedium)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (r in 0..3) {
            val selected = reserve == r || (r == 3 && reserve != null && reserve > 3)
            BioChip(if (r == 3) "3+" else "$r", { onRir(r.toString()) }, Modifier.weight(1f).testTag("rir_chip_$r"),
                tone = if (selected) BioTone.OK else BioTone.NEUTRAL)
        }
    }
    TextButton(onClick = { onRir(if (rir == "—") "" else "—") }) {
        Text(if (rir == "—") "RIR nieznany · zmień" else "Nie znam RIR")
    }
    if (reserve == null && rir != "—") {
        Text("Wybierz RIR (zapas powtórzeń), aby zapisać serię.", style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
    } else if (reserve != null && reserve !in 0..2) {
        SetStepper("Dokładny RIR", rir, onRir, "1", KeyboardType.Number,
            minus = reserve.takeIf { it > 0 }?.let { { onRir((it - 1).toString()) } },
            plus = if (reserve < 10) ({ onRir((reserve + 1).toString()) }) else null)
    }
    if (onReset != null) BioButton("Użyj zalecenia", onReset, kind = BioButtonKind.GHOST)
}

@Composable
private fun SetStepper(label: String, value: String, onChange: (String) -> Unit, step: String, keyboard: KeyboardType,
                       minus: (() -> Unit)?, plus: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        BioButton("−$step", { minus?.invoke() }, height = 56.dp, kind = BioButtonKind.OUTLINED, enabled = minus != null, contentDescription = "Zmniejsz: $label")
        OutlinedTextField(value, onChange, Modifier.weight(1f), singleLine = true, label = { Text(label) },
            textStyle = MaterialTheme.typography.titleLarge.copy(textAlign = androidx.compose.ui.text.style.TextAlign.Center),
            keyboardOptions = KeyboardOptions(keyboardType = keyboard))
        BioButton("+$step", { plus?.invoke() }, height = 56.dp, kind = BioButtonKind.OUTLINED, enabled = plus != null, contentDescription = "Zwiększ: $label")
    }
}

@Composable
internal fun SetRestCard(target: Int, elapsed: Int, started: Boolean, suggested: IntRange, onAdjust: (Int) -> Unit, onSkip: () -> Unit) {
    val remaining = (target - elapsed).coerceAtLeast(0)
    BioCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(76.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(progress = { if (started && target > 0) remaining.toFloat() / target else 0f },
                    modifier = Modifier.fillMaxSize(), color = BioTokens.Accent, trackColor = BioTokens.Outline)
                Text(if (started) clockText(remaining.toLong()) else "—", style = MaterialTheme.typography.titleMedium)
            }
            Column {
                Text("Odpoczynek", style = MaterialTheme.typography.titleMedium)
                Text(when {
                    !started -> if (suggested.first == suggested.last) "Po zapisie serii · ${suggested.first} s"
                        else "Po zapisie serii · ${suggested.first}–${suggested.last} s"
                    target == 0 -> "Pominięto przerwę"
                    remaining == 0 -> "Przerwa zakończona"
                    else -> "Cel: ${clockText(target.toLong())}"
                }, style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
            }
        }
        if (started) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BioButton("−15 s", { onAdjust(-15) }, Modifier.weight(1f), kind = BioButtonKind.OUTLINED, enabled = remaining > 0)
                BioButton("+15 s", { onAdjust(15) }, Modifier.weight(1f), kind = BioButtonKind.OUTLINED)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BioButton("+30 s", { onAdjust(30) }, Modifier.weight(1f), kind = BioButtonKind.OUTLINED)
                BioButton("Pomiń", onSkip, Modifier.weight(1f), kind = BioButtonKind.GHOST, enabled = remaining > 0)
            }
        }
    }
}

@Composable
internal fun ActiveSetHeart(hr: HeartRateSnapshot, bpm: Int?, age: Long?, gate: Int, resting: Int,
                            peak: Int?, drop: Int?, advice: String, correction: Float?, onCorrection: (Float) -> Unit) {
    BioCard {
        BioSectionLabel("Trener live")
        Text(when {
            bpm == null && age != null -> "! Pomiar nieaktualny · ${age} s temu"
            bpm == null -> "Brak sygnału H9 · ${hr.statusNote}"
            bpm > gate -> "Odpoczynek · $bpm BPM (próg $gate BPM)"
            else -> "Tętno poniżej lub na progu przerwy · $bpm BPM"
        }, style = MaterialTheme.typography.titleSmall)
        Text("Spoczynkowe: $resting BPM · HRV: ${if (bpm != null) hr.rmssdMs?.let { "${fmt(it)} ms" } ?: "—" else "—"}",
            style = MaterialTheme.typography.bodySmall)
        Text("Szczyt: ${peak?.let { "$it BPM" } ?: "—"} · Spadek HRR60: ${drop?.let { "$it BPM" } ?: "—"}", style = MaterialTheme.typography.bodySmall)
        Text(advice, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
        if (correction != null) BioButton("Zastosuj korektę: ${setKg(correction)} kg", { onCorrection(correction) }, kind = BioButtonKind.OUTLINED)
    }
}

@Composable
internal fun EditLoggedSetDialog(
    set: StrengthSetEntity,
    onDismiss: () -> Unit,
    onSave: (Float, Int, Int) -> Unit,
    onDelete: (() -> Unit)? = null
) = EditLoggedSetDialog(set, onDismiss, onSave, onTechnique = null, onDelete = onDelete)

// Preserve the four-argument contract, including callers using a trailing delete lambda.
@Composable
internal fun EditLoggedSetDialog(
    set: StrengthSetEntity,
    onDismiss: () -> Unit,
    onSave: (Float, Int, Int) -> Unit,
    onTechnique: (() -> Unit)?,
    onDelete: (() -> Unit)?
) {
    var wText by remember(set) { mutableStateOf(setKg(set.weightKg)) }
    var rText by remember(set) { mutableStateOf(set.reps.toString()) }
    var rirText by remember(set) { mutableStateOf(set.reserve?.toString().orEmpty()) }
    var removing by remember(set) { mutableStateOf(false) }
    if (removing && onDelete != null) {
        AlertDialog(
            onDismissRequest = { removing = false },
            title = { Text("Usunąć zapisaną serię?") },
            text = { Text("${set.exerciseName} · ${setKg(set.weightKg)} kg × ${set.reps} · RIR ${set.reserve ?: "—"} · ${set.sessionLabel()}") },
            confirmButton = { TextButton(onClick = {
                if (removing) { removing = false; onDelete() }
            }) { Text("Usuń", color = BioTokens.Danger) } },
            dismissButton = { TextButton(onClick = { removing = false }) { Text("Anuluj") } }
        )
        return
    }
    val keepUnknown = set.reserve == null && rirText.isBlank()
    val result = SetEntry.validate(set.exerciseName, wText, rText, if (keepUnknown) "0" else rirText)
    val error = (result as? SetEntryResult.Error)?.message
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = BioTokens.Surface,
        title = { Text("Edytuj serię", color = BioTokens.Text) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(set.exerciseName, style = MaterialTheme.typography.labelMedium, color = BioTokens.Accent)
                Text(set.sessionLabel(), style = MaterialTheme.typography.bodySmall)
                if (onTechnique != null) {
                    TextButton(onClick = onTechnique, enabled = wText == setKg(set.weightKg) &&
                        rText == set.reps.toString() && rirText == set.reserve?.toString().orEmpty(),
                        modifier = Modifier.testTag("technique_flag")) {
                        Text(if (set.techniqueIssue == true) "Wycofaj problem z techniką" else "Oznacz problem z techniką")
                    }
                }
                OutlinedTextField(
                    value = wText, onValueChange = { wText = it }, singleLine = true,
                    label = { Text("Obciążenie (kg)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth().testTag("edit_set_weight")
                )
                OutlinedTextField(
                    value = rText, onValueChange = { rText = it }, singleLine = true,
                    label = { Text("Powtórzenia") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth().testTag("edit_set_reps")
                )
                OutlinedTextField(
                    value = rirText, onValueChange = { rirText = it }, singleLine = true,
                    label = { Text("RIR (0–10)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth().testTag("edit_set_rir")
                )
                if (error != null) {
                    Text("! $error", style = MaterialTheme.typography.bodySmall, color = BioTokens.Warn)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = result is SetEntryResult.Ok,
                onClick = {
                    val ok = result as? SetEntryResult.Ok ?: return@TextButton
                    onSave(ok.weightKg, ok.reps, if (keepUnknown) -1 else ok.rir)
                }
            ) { Text("Zapisz", color = if (result is SetEntryResult.Ok) BioTokens.Accent else BioTokens.TextSecondary) }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (onDelete != null) {
                    TextButton(onClick = { removing = true }) { Text("Usuń serię", color = BioTokens.Danger) }
                }
                TextButton(onClick = onDismiss) { Text("Anuluj") }
            }
        }
    )
}

internal fun StrengthSetEntity.sessionLabel(): String = listOfNotNull(
    role.label, loadIdentity?.substringBeforeLast('/'),
    loadIdentity?.substringAfterLast('/')?.let { unit -> com.bioos.domain.strength.LoadUnit.entries.find { it.name == unit }?.label },
    "Technika do sprawdzenia".takeIf { techniqueIssue == true }, "STOP".takeIf { stopped == true }
).joinToString(" · ")
