package com.bioos.ui.nutrition

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.room.withTransaction
import com.bioos.data.dishes.LogEditPreview
import com.bioos.data.dishes.PortionEnergySource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.bioos.BioOsApp
import com.bioos.data.dishes.LogEditResult
import com.bioos.data.products.ProductPickerController
import com.bioos.domain.dishes.IngredientRef
import com.bioos.ui.products.ProductPickerBar
import kotlinx.coroutines.launch

/**
 * Edycja składników wpisu dziennika (v35): gramatura każdego składnika, „Zmień produkt” (wspólny pasek wyboru produktu) i usunięcie składnika.
 * Liczb nie wpisuje się ręcznie — po „Zapisz” przelicza je silnik dań z bazy produktów ([com.bioos.data.dishes.LogEditService]); wpis zachowuje dzień, czas i typ posiłku.
 */
@Composable
fun LogIngredientsDialog(
    app: BioOsApp, logId: Long, title: String, subtitle: String = "", entry: com.bioos.data.db.NutritionLogEntity? = null, onRequestDelete: () -> Unit = {},
    newUi: Boolean = com.bioos.ui.newui.defaultNewUi(), otherDayKcal: Int? = null, onClose: (String?) -> Unit
) {
    val scope = rememberCoroutineScope()
    var refs by remember { mutableStateOf<List<IngredientRef>>(emptyList()) }
    var known by remember { mutableStateOf<List<Boolean>>(emptyList()) }
    var grams by remember { mutableStateOf<List<String>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    var missing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var pickIndex by remember { mutableIntStateOf(-1) }
    var query by remember { mutableStateOf("") }
    val picker = remember { ProductPickerController(app.productCatalog, scope) }
    // nowy układ (2e1): pole ilości z jednostkami na składnik, „Razem po zmianach”, „Usuń wpis” z potwierdzeniem (stan pól liczony w LogEditInputs, sumy w silniku dań)
    var texts by remember { mutableStateOf<List<String>>(emptyList()) }
    val effective = remember(refs, texts) { com.bioos.domain.nutrition.LogEditInputs.effective(refs, texts) }
    var preview by remember(logId, effective) { mutableStateOf<LogEditPreview?>(null) }
    var choice by remember(logId, refs.singleOrNull()?.productId) { mutableStateOf<PortionEnergySource?>(null) }
    val ready = preview as? LogEditPreview.Ok
    val options = ready?.energyOptions
    val selected = options?.let { choice ?: it.source }
    val shown = if (ready != null && options != null && selected != null) ready.copy(kcal = options.kcalFor(selected)) else preview
    // typ posiłku i godzina (2e2): tylko wpisy z dzisiaj; reguły w LogMeta, zapis razem ze składnikami w jednym zapisie (LogEditService.saveEdit)
    val zone = remember { java.time.ZoneId.systemDefault() }
    var origRefs by remember { mutableStateOf<List<IngredientRef>>(emptyList()) }
    var mealTypeId by remember(entry?.id) { mutableStateOf(entry?.mealType) }
    // dodawanie składnika (2e3): produkt z paska wyboru (jawnie) + ilość; wysoki wpływ na kalorie = osobne potwierdzenie; szkic nie jest częścią zapisu, dopóki nie zostanie dodany
    var draft by remember { mutableStateOf<com.bioos.domain.nutrition.NewIngredientDraft?>(null) }
    var addPicking by remember { mutableStateOf(false) }
    var confirmAdd by remember { mutableStateOf<com.bioos.domain.products.ProductData?>(null) }
    var timeText by remember(entry?.id) { mutableStateOf(entry?.let { com.bioos.domain.nutrition.LogMeta.formatTime(com.bioos.domain.nutrition.LogMeta.minuteOfDay(it.timestampMs, zone)) } ?: "") }
    val minutes = com.bioos.domain.nutrition.LogMeta.parseTime(timeText)
    val metaCheck = if (entry == null) null else if (minutes == null) com.bioos.domain.nutrition.LogMetaResult.Rejected("Wpisz godzinę jako gg:mm (np. 12:20).")
        else com.bioos.domain.nutrition.LogMeta.apply(entry.dayKey, entry.timestampMs, entry.mealType, com.bioos.domain.nutrition.LogMetaEdit(mealTypeId, minutes), System.currentTimeMillis(), zone)
    val metaError = (metaCheck as? com.bioos.domain.nutrition.LogMetaResult.Rejected)?.message
    LaunchedEffect(effective, loaded, newUi) {
        if (!newUi || !loaded || missing) return@LaunchedEffect
        if (effective != null) {
            kotlinx.coroutines.delay(200)
            val changed = com.bioos.domain.nutrition.LogEditInputs.changed(origRefs, effective)
            preview = app.logEditService.preview(logId, if (changed) effective else null)
        }
    }

    LaunchedEffect(logId) {
        val lines = app.logEditService.load(logId)
        if (lines == null) missing = true else { refs = lines.map { it.ref }; origRefs = refs; known = lines.map { it.productKnown }; grams = lines.map { fmtG(it.ref.grams) }; texts = lines.map { com.bioos.domain.nutrition.LogEditInputs.fmt(it.ref.grams) } }
        loaded = true
    }
    fun closePick() { picker.close(); pickIndex = -1; addPicking = false; query = "" }

    // zawartość ekranu edycji: stary układ w Dialogu (jak dotąd), nowy układ wprost w ekranie Dieta (okno Dialog na tym telefonie ma przesunięte marginesy — pasek akcji wychodził poza ekran)
    val body: @Composable () -> Unit = {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                if (!newUi) Box(Modifier.fillMaxSize()) {
                    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        item { Text("Składniki: $title", style = MaterialTheme.typography.titleMedium) }
                        item { Text("Zmień gramaturę albo wybierz inny produkt. Liczby (kcal, makro, mikro) przeliczy aplikacja z bazy produktów — nie wpisujesz ich ręcznie.", style = MaterialTheme.typography.bodySmall) }
                        if (loaded && missing) item { Text("Ten wpis nie ma zapisanych składników (wpis ręczny, szacunek AI albo sprzed tej funkcji) — użyj „Popraw liczby” albo „Edytuj”.", color = MaterialTheme.colorScheme.error) }
                        itemsIndexed(refs) { i, r ->
                            Card(Modifier.fillMaxWidth()) {
                                androidx.compose.foundation.layout.Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(r.name + if (known.getOrNull(i) == false) " — produktu nie ma już w bazie (wybierz inny)" else "", style = MaterialTheme.typography.bodyMedium,
                                        color = if (known.getOrNull(i) == false) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                                    OutlinedTextField(
                                        value = grams.getOrElse(i) { "" }, onValueChange = { v -> grams = grams.toMutableList().also { it[i] = v } }, label = { Text("Gramy") }, singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth()
                                    )
                                    // jednostki (ml, łyżka, szklanka, szt.) → gramy tym samym mechanizmem co czat; wynik trafia do pola „Gramy” powyżej (zapis dopiero przyciskiem „Zapisz”)
                                    com.bioos.ui.common.AmountField(null, r.name, { g -> grams = grams.toMutableList().also { it[i] = fmtG(g) } }, Modifier.fillMaxWidth(), tag = "log_amount_$i", label = "Przelicz z jednostek", buttonLabel = "Wstaw")
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(onClick = { pickIndex = i; query = ""; picker.open(r.name) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Zmień produkt") }
                                        TextButton(
                                            onClick = {
                                                if (refs.size <= 1) error = "Wpis musi mieć co najmniej jeden składnik (cały wpis usuniesz na liście)."
                                                else { refs = refs.toMutableList().also { it.removeAt(i) }; grams = grams.toMutableList().also { it.removeAt(i) }; known = known.toMutableList().also { it.removeAt(i) }; error = null }
                                            },
                                            modifier = Modifier.heightIn(min = 48.dp)
                                        ) { Text("Usuń składnik") }
                                    }
                                }
                            }
                        }
                        error?.let { e -> item { Text(e, color = MaterialTheme.colorScheme.error) } }
                        item {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    enabled = !saving && refs.isNotEmpty(), modifier = Modifier.heightIn(min = 48.dp),
                                    onClick = {
                                        val parsed = refs.mapIndexed { i, r -> r.copy(grams = grams.getOrElse(i) { "" }.trim().replace(',', '.').toDoubleOrNull() ?: Double.NaN) }
                                        saving = true; error = null
                                        scope.launch {
                                            when (val res = app.logEditService.save(logId, parsed)) {
                                                is LogEditResult.Ok -> onClose("Zapisano składniki: ${res.kcalBefore} → ${res.kcalAfter} kcal")
                                                is LogEditResult.Rejected -> { error = res.message; saving = false }
                                            }
                                        }
                                    }
                                ) { Text(if (saving) "Zapisuję…" else "Zapisz") }
                                OutlinedButton(onClick = { onClose(null) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Anuluj") }
                            }
                        }
                        item { androidx.compose.foundation.layout.Spacer(Modifier.padding(80.dp)) }
                    }
                    ProductPickerBar(
                        controller = picker, repo = app.productRepository, query = query, onQueryChange = { query = it },
                        onPicked = { p ->
                            val i = pickIndex
                            if (i in refs.indices) {
                                refs = refs.toMutableList().also { it[i] = it[i].copy(productId = p.id, name = p.displayName) }
                                known = known.toMutableList().also { it[i] = true }
                            }
                            closePick()
                        },
                        onClose = { closePick() },
                        modifier = Modifier.fillMaxSize(),
                        expanded = true
                    )
                }
                if (newUi) com.bioos.ui.newui.NewLogEditScreen(
                    title = title, subtitle = subtitle, loaded = loaded, missing = missing, names = refs.map { it.name }, known = known, texts = texts,
                    results = com.bioos.domain.nutrition.LogEditInputs.results(refs, texts), preview = shown, error = error, saving = saving, canSave = ready != null && effective != null && refs.isNotEmpty() && !missing && metaError == null && draft == null,
                    selectedEnergy = selected, onEnergyChoice = { choice = it }, otherDayKcal = otherDayKcal,
                    pickerOpen = pickIndex >= 0 || addPicking,
                    onText = { i, v -> texts = texts.toMutableList().also { it[i] = v }; error = null },
                    onChangeProduct = { i -> pickIndex = i; query = ""; picker.open(refs[i].name) },
                    onRemove = { i ->
                        if (refs.size <= 1) error = "Wpis musi mieć co najmniej jeden składnik (cały wpis usuniesz przyciskiem „Usuń wpis”)."
                        else { refs = refs.toMutableList().also { it.removeAt(i) }; texts = texts.toMutableList().also { it.removeAt(i) }; grams = grams.toMutableList().also { it.removeAt(i) }; known = known.toMutableList().also { it.removeAt(i) }; error = null }
                    },
                    onSave = {
                        val eff = effective
                        if (eff != null && metaError == null) {
                            val refsChanged = com.bioos.domain.nutrition.LogEditInputs.changed(origRefs, eff)
                            val metaOk = metaCheck as? com.bioos.domain.nutrition.LogMetaResult.Ok
                            val metaChanged = metaOk != null && (metaOk.typeChanged || metaOk.timeChanged)
                            val energyChanged = selected != null && selected != options?.source
                            if (!refsChanged && !metaChanged && !energyChanged) onClose("Bez zmian.")
                            else {
                                val metaEdit = if (metaChanged && minutes != null) com.bioos.domain.nutrition.LogMetaEdit(mealTypeId, minutes) else null
                                saving = true; error = null
                                scope.launch {
                                    // składniki tylko, gdy się zmieniły (sama zmiana typu/godziny nie przelicza ani nie rusza liczb wpisu)
                                    val res = try {
                                        app.database.withTransaction {
                                            val stored = app.database.bioDao().getNutritionLog(logId)
                                            if (entry != null && (stored == null || com.bioos.domain.nutrition.ProductLogTitle.forDisplay(stored) != com.bioos.domain.nutrition.ProductLogTitle.forDisplay(entry)))
                                                LogEditResult.Rejected("Wpis zmienił się. Otwórz go ponownie.")
                                            else app.logEditService.saveEdit(logId, if (refsChanged) eff else null, metaEdit, System.currentTimeMillis(), zone,
                                                energySource = selected, expectedPreview = ready)
                                        }
                                    } catch (e: android.database.SQLException) {
                                        LogEditResult.Rejected("Nie udało się zapisać wpisu.")
                                    }
                                    when (res) {
                                        is LogEditResult.Ok -> onClose(buildList {
                                            if (refsChanged || energyChanged) add("${res.kcalBefore} → ${res.kcalAfter} kcal")
                                            if (metaOk != null && metaOk.typeChanged) add("typ posiłku: ${com.bioos.domain.dishes.MealType.fromId(mealTypeId)?.label ?: "bez typu"}")
                                            if (metaOk != null && metaOk.timeChanged) add("godzina: ${com.bioos.domain.nutrition.LogMeta.formatTime(minutes ?: 0)}")
                                        }.joinToString(", ", prefix = "Zapisano — "))
                                        is LogEditResult.Rejected -> { error = res.message; saving = false }
                                    }
                                }
                            }
                        }
                    },
                    onCancel = { onClose(null) }, onDelete = onRequestDelete,
                    picker = {
                        ProductPickerBar(
                            controller = picker, repo = app.productRepository, query = query, onQueryChange = { query = it },
                            onPicked = { p ->
                                val i = pickIndex
                                if (addPicking) {
                                    // nowy składnik: wybór jest JAWNY (dotknięty wynik); składnik o dużym wpływie na kalorie wymaga osobnego potwierdzenia
                                    if (com.bioos.domain.nutrition.LogAdd.needsExtraConfirmation(p)) confirmAdd = p
                                    else draft = com.bioos.domain.nutrition.NewIngredientDraft(p, draft?.text.orEmpty())
                                } else if (i in refs.indices) {
                                    refs = refs.toMutableList().also { it[i] = it[i].copy(productId = p.id, name = p.displayName) }
                                    known = known.toMutableList().also { it[i] = true }
                                }
                                closePick()
                            },
                            onClose = { closePick() },
                            modifier = Modifier.fillMaxSize(),
                            expanded = true
                        )
                    },
                    add = if (missing) null else com.bioos.ui.newui.NewLogAdd(
                        name = draft?.product?.displayName, text = draft?.text.orEmpty(), result = draft?.let { com.bioos.domain.nutrition.LogAdd.result(it) },
                        canAdd = com.bioos.domain.nutrition.LogAdd.canAdd(draft, refs.size), atLimit = com.bioos.domain.nutrition.LogAdd.atLimit(refs.size),
                        onStart = { addPicking = true; query = ""; picker.open("Dodaj składnik") },
                        onText = { v -> draft = draft?.copy(text = v) },
                        onChangeProduct = { addPicking = true; query = ""; picker.open("Dodaj składnik") },
                        onConfirm = {
                            val d = draft
                            val applied = if (d == null) null else com.bioos.domain.nutrition.LogAdd.apply(refs, texts, d)
                            if (applied != null) {
                                refs = applied.first; texts = applied.second; grams = grams + fmtG(applied.first.last().grams); known = known + true; draft = null; error = null
                            }
                        },
                        onCancel = { draft = null }
                    ),
                    meta = if (entry == null) null else com.bioos.ui.newui.NewLogMeta(mealTypeId, { mealTypeId = it }, timeText, { timeText = it }, metaError)
                )
                confirmAdd?.let { p ->
                androidx.compose.material3.AlertDialog(
                    onDismissRequest = { confirmAdd = null }, title = { Text("Dodać „${p.displayName}”?") },
                    text = { Text("To składnik o dużym wpływie na kalorie (olej, masło, ser, mąka, cukier). Sprawdź ilość — jest wliczana do sum wpisu.") },
                    confirmButton = { TextButton(onClick = { draft = com.bioos.domain.nutrition.NewIngredientDraft(p, draft?.text.orEmpty()); confirmAdd = null }) { Text("Dodaj składnik") } },
                    dismissButton = { TextButton(onClick = { confirmAdd = null }) { Text("Anuluj") } }
                )
            }
            }
    }
    if (newUi) {
        androidx.activity.compose.BackHandler { if (pickIndex >= 0 || addPicking) closePick() else onClose(null) }
        body()
    } else Dialog(
        onDismissRequest = { if (pickIndex >= 0) closePick() else onClose(null) },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)
    ) { body() }
}

private fun fmtG(v: Double): String = if (v == Math.floor(v)) v.toLong().toString() else String.format(java.util.Locale.US, "%.1f", v)
