package com.bioos.ui.newui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.bioos.core.config.CustomExerciseDefinition
import com.bioos.core.config.CustomExerciseLibrary
import com.bioos.domain.strength.ExerciseRef
import com.bioos.domain.strength.MuscleRole
import com.bioos.data.db.BioDao

@Composable
internal fun EditCustomExercise(
    dao: BioDao, library: CustomExerciseLibrary, existing: CustomExerciseDefinition,
    onDeleted: (() -> Unit)? = null,
    onClose: () -> Unit
) {
    val names by remember(dao) { dao.observeOwnHistoryNames() }.collectAsState(initial = null)
    val historyKeys = remember(names) { names?.map { ExerciseRef(null, it).key }?.toSet() }
    if (historyKeys == null) {
        BackHandler(onBack = onClose)
        Text("Wczytywanie ćwiczenia…", Modifier.padding(16.dp))
    } else key(existing.ref.key) {
        CustomExerciseForm(existing.name, library, onClose, existing, historyKeys, onDeleted = onDeleted ?: onClose) { _, _ -> onClose() }
    }
}

@Composable
internal fun CustomExerciseForm(initialName: String, library: CustomExerciseLibrary, onBack: () -> Unit,
                               existing: CustomExerciseDefinition? = null, historicalKeys: Set<String> = emptySet(),
                               onDeleted: (() -> Unit)? = null,
                               onSaved: (String, Boolean) -> Unit) {
    val saved by library.definitions.collectAsState()
    var name by rememberSaveable { mutableStateOf(existing?.name ?: initialName) }
    var englishName by rememberSaveable { mutableStateOf(existing?.englishName.orEmpty()) }
    var techniqueNotes by rememberSaveable { mutableStateOf(existing?.techniqueNotes.orEmpty()) }
    var sets by rememberSaveable { mutableStateOf(existing?.workingSets?.toString().orEmpty()) }
    var rest by rememberSaveable { mutableStateOf(existing?.restSeconds?.toString().orEmpty()) }
    var paired by rememberSaveable { mutableStateOf(existing?.pairedLoad ?: false) }
    var kind by rememberSaveable { mutableStateOf(existing?.exerciseType) }
    var checks by rememberSaveable { mutableStateOf(existing?.techniqueChecks.orEmpty()) }
    var alternatives by rememberSaveable { mutableStateOf(ArrayList(existing?.substitutes.orEmpty())) }
    val validSets = sets.isBlank() || sets.toIntOrNull() in 1..99
    val validRest = rest.isBlank() || rest.toIntOrNull() in 1..3600
    var tempo by rememberSaveable { mutableStateOf(existing?.movementTempo.orEmpty()) }
    val validTempo = com.bioos.core.config.validMovementTempo(tempo)
    var equipment by rememberSaveable { mutableStateOf(existing?.equipment.orEmpty()) }
    var movement by rememberSaveable { mutableStateOf(existing?.movement.orEmpty()) }
    var kg by rememberSaveable { mutableStateOf(existing?.startKg?.toString()?.removeSuffix(".0")?.replace('.', ',').orEmpty()) }
    var reps by rememberSaveable { mutableStateOf(existing?.startReps?.toString().orEmpty()) }
    var roles by rememberSaveable { mutableStateOf(LinkedHashMap(existing?.muscleRoles.orEmpty())) }
    val ref = ExerciseRef.fromName(name)
    val duplicate = !ref.isCustom || saved.any { it.ref.key != existing?.ref?.key && it.matchesName(ref.key) } ||
        (existing != null && ref.key in historicalKeys && ref.key != existing.ref.key)
    val weight = kg.trim().replace(',', '.').toFloatOrNull()
    val count = reps.trim().toIntOrNull()
    val invalidWeight = kg.isNotBlank() && (weight == null || !weight.isFinite() || weight < 0)
    val invalidReps = reps.isNotBlank() && (count == null || count !in 1..200)
    val valid = name.isNotBlank() && !duplicate && !invalidWeight && !invalidReps && validTempo && validSets && validRest
    fun save(use: Boolean) {
        val definition = CustomExerciseDefinition(name.trim(), equipment.trim(), movement.trim(), weight, count,
            englishName = englishName.trim(), techniqueNotes = techniqueNotes.trim(), muscleRoles = roles, movementTempo = tempo.trim(),
            workingSets = sets.toIntOrNull(), restSeconds = rest.toIntOrNull(), pairedLoad = paired, exerciseType = kind,
            techniqueChecks = checks.trim(), substitutes = alternatives)
        if (valid && library.save(existing?.ref?.key, definition)) onSaved(definition.name, use)
    }
    val initName = existing?.name ?: initialName
    val initKg = existing?.startKg?.toString()?.removeSuffix(".0")?.replace('.', ',').orEmpty()
    val dirty = name != initName ||
        englishName != existing?.englishName.orEmpty() ||
        techniqueNotes != existing?.techniqueNotes.orEmpty() ||
        sets != existing?.workingSets?.toString().orEmpty() ||
        rest != existing?.restSeconds?.toString().orEmpty() ||
        paired != (existing?.pairedLoad ?: false) ||
        kind != existing?.exerciseType ||
        checks != existing?.techniqueChecks.orEmpty() ||
        alternatives != existing?.substitutes.orEmpty() ||
        tempo != existing?.movementTempo.orEmpty() ||
        equipment != existing?.equipment.orEmpty() ||
        movement != existing?.movement.orEmpty() ||
        kg != initKg ||
        reps != existing?.startReps?.toString().orEmpty() ||
        roles != existing?.muscleRoles.orEmpty()
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    val requestBack: () -> Unit = { if (dirty) confirmDiscard = true else onBack() }

    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            containerColor = BioTokens.Surface,
            title = { Text("Niezapisane zmiany", color = BioTokens.Text) },
            text = { Text("Wprowadzone dane ćwiczenia nie zostały zapisane.", color = BioTokens.TextSecondary) },
            confirmButton = {
                if (valid) {
                    TextButton(onClick = { confirmDiscard = false; save(false) }) { Text("Zapisz", color = BioTokens.Accent) }
                } else {
                    TextButton(onClick = { confirmDiscard = false }) { Text("Zostać", color = BioTokens.Accent) }
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { confirmDiscard = false; onBack() }) { Text("Odrzuć", color = BioTokens.Danger) }
                    if (valid) TextButton(onClick = { confirmDiscard = false }) { Text("Zostać") }
                }
            }
        )
    }
    if (confirmDelete && existing != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = BioTokens.Surface,
            title = { Text("Usunąć własne ćwiczenie?", color = BioTokens.Text) },
            text = { Text("Ćwiczenie „${existing.name}” zostanie usunięte z listy własnych. Zapisane serie w historii pozostaną bez zmian.", color = BioTokens.TextSecondary) },
            confirmButton = {
                BioButton("Usuń", {
                    confirmDelete = false
                    if (library.delete(existing.ref.key)) {
                        (onDeleted ?: onBack)()
                    }
                }, kind = BioButtonKind.DANGER)
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Anuluj") } }
        )
    }
    BackHandler(onBack = requestBack)
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(if (existing == null) "Nowe ćwiczenie" else "Edytuj własne ćwiczenie", style = MaterialTheme.typography.headlineMedium)
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth().testTag("custom_name"), singleLine = true,
            label = { Text("Nazwa ćwiczenia") }, isError = duplicate)
        if (duplicate) Text("! Ćwiczenie o tej nazwie jest już na liście.", color = BioTokens.Warn)
        OutlinedTextField(englishName, { englishName = it }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("Nazwa angielska (opcjonalnie)") })
        OutlinedTextField(equipment, { equipment = it }, Modifier.fillMaxWidth().testTag("custom_equipment"), singleLine = true,
            label = { Text("Sprzęt (opcjonalnie)") })
        OutlinedTextField(movement, { movement = it }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("Wzorzec ruchu (opcjonalnie)") })
        OutlinedTextField(kg, { kg = it }, Modifier.fillMaxWidth().testTag("custom_start_kg"), singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            label = { Text("Ciężar początkowy w kg (opcjonalnie)") }, isError = invalidWeight)
        OutlinedTextField(reps, { reps = it }, Modifier.fillMaxWidth().testTag("custom_start_reps"), singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            label = { Text("Powtórzenia na początek (opcjonalnie)") }, isError = invalidReps)
        OutlinedTextField(tempo, { tempo = it }, Modifier.fillMaxWidth(), singleLine = true, isError = !validTempo,
            label = { Text("Tempo ruchu (opcjonalnie)") },
            supportingText = { Text("Opuszczanie – pauza – podnoszenie – pauza. Np. 3-1-1-0 (sekundy), X = dynamicznie.") })
        if (!validTempo) Text("! Niepoprawne tempo. Użyj 4 wartości rozdzielonych myślnikiem, np. 3-1-1-0 lub 3-0-X-0.", color = BioTokens.Warn)
        OutlinedTextField(techniqueNotes, { techniqueNotes = it }, Modifier.fillMaxWidth(), minLines = 2, maxLines = 5,
            label = { Text("Wskazówki techniczne (opcjonalnie)") })
        BioSectionLabel("Parametry serii")
        OutlinedTextField(sets, { sets = it }, Modifier.fillMaxWidth(), singleLine = true, isError = !validSets,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), label = { Text("Serie robocze (opcjonalnie)") })
        OutlinedTextField(rest, { rest = it }, Modifier.fillMaxWidth(), singleLine = true, isError = !validRest,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), label = { Text("Przerwa w sekundach (opcjonalnie)") })
        if (!validSets || !validRest) Text("! Liczba serii: 1–99. Przerwa: 1–3600 s.", color = BioTokens.Warn)
        GoalToggle("Wpisany ciężar dotyczy jednej z dwóch hantli", paired) { paired = it }
        BioSectionLabel("Rodzaj ćwiczenia")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            com.bioos.domain.strength.ExerciseType.entries.forEach { type ->
                FilterChip(selected = kind == type, onClick = { kind = if (kind == type) null else type },
                    label = { Text(type.label) })
            }
        }
        OutlinedTextField(checks, { checks = it }, Modifier.fillMaxWidth(), minLines = 2, maxLines = 5,
            label = { Text("Punkty kontroli techniki") }, supportingText = { Text("Każdy punkt w osobnym wierszu.") })
        OwnSubstitutePicker(existing?.ref?.key ?: ref.key, saved, alternatives) { alternatives = ArrayList(it) }
        MuscleRolePicker(roles) { group, role ->
            roles = LinkedHashMap(roles).apply {
                if (get(group) == role) remove(group)
                else {
                    if (role == MuscleRole.PRIMARY) entries.removeAll { it.value == MuscleRole.PRIMARY }
                    put(group, role)
                }
            }
        }
        if (invalidWeight) Text("! Ciężar musi być liczbą równą lub większą od zera.", color = BioTokens.Warn)
        if (invalidReps) Text("! Liczba powtórzeń musi być w zakresie 1–200.", color = BioTokens.Warn)
        if (existing != null) {
            BioButton("Zapisz zmiany", { save(false) }, Modifier.fillMaxWidth(), enabled = valid)
            BioButton("Usuń ćwiczenie", { confirmDelete = true }, Modifier.fillMaxWidth().testTag("custom_delete"), kind = BioButtonKind.OUTLINED)
        } else {
            BioButton("Zapisz i dodaj do treningu", { save(true) }, Modifier.fillMaxWidth(), enabled = valid)
            BioButton("Zapisz w moich ćwiczeniach", { save(false) }, Modifier.fillMaxWidth(), enabled = valid, kind = BioButtonKind.OUTLINED)
        }
        BioButton("Anuluj", requestBack, Modifier.fillMaxWidth(), kind = BioButtonKind.GHOST)
    }
}
