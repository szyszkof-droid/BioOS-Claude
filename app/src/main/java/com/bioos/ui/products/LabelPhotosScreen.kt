package com.bioos.ui.products

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.bioos.core.ai.AiBridge
import com.bioos.core.config.AiProvider
import com.bioos.core.config.ConfigRepository
import com.bioos.data.products.LabelAiReader
import com.bioos.data.products.LabelBarcodeReader
import com.bioos.data.products.LabelOcr
import com.bioos.data.products.LabelPhotoFile
import com.bioos.data.products.LabelSession
import com.bioos.data.products.OcrOutput
import com.bioos.data.products.PhotoStatus
import com.bioos.data.products.ProductRepository
import com.bioos.data.products.SaveResult
import com.bioos.domain.micro.MicroConfidence
import com.bioos.domain.products.LabelBuild
import com.bioos.domain.products.LabelEdit
import com.bioos.domain.products.LabelField
import com.bioos.domain.products.LabelParams
import com.bioos.domain.products.OcrRows
import com.bioos.domain.products.PosLine
import com.bioos.domain.products.ReadOrigin
import com.bioos.ui.permissions.Perms
import com.bioos.ui.permissions.rememberPermissionGate
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

/** Punkt wejścia: kod kreskowy (jeśli już znany) i/lub nazwa (z czatu Kuchni). */
data class LabelStart(val barcode: String = "", val name: String = "")

/** Prośby o otwarcie sesji zdjęć z innych ekranów (np. z czatu Kuchni). Konsumuje je ekran Produkty. */
object LabelPhotosRequests { val request = kotlinx.coroutines.flow.MutableStateFlow<LabelStart?>(null) }

/** Bitmapy sesji tylko w pamięci; po zamknięciu ekranu są zwalniane (zdjęć nie zapisujemy trwale). */
private class SessionBitmaps {
    private val map = ConcurrentHashMap<Int, Bitmap>()
    private val thumbs = ConcurrentHashMap<Int, Bitmap>()
    fun put(id: Int, b: Bitmap) { map[id] = b; thumbs[id] = Bitmap.createScaledBitmap(b, 160, (160f * b.height / b.width).toInt().coerceAtLeast(1), true) }
    fun get(id: Int) = map[id]
    fun thumb(id: Int) = thumbs[id]
    fun remove(id: Int) { map.remove(id); thumbs.remove(id) }
    fun clear() { map.clear(); thumbs.clear() }
}

private suspend fun <T> com.google.android.gms.tasks.Task<T>.await(): Result<T> = suspendCancellableCoroutine { c ->
    addOnSuccessListener { c.resume(Result.success(it)) }.addOnFailureListener { c.resume(Result.failure(it)) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LabelPhotosScreen(repo: ProductRepository, configRepo: ConfigRepository, start: LabelStart, onSaved: (Long) -> Unit = {}, onDone: (String?) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val bitmaps = remember { SessionBitmaps() }
    val bridge = remember { AiBridge.create(configRepo) }
    val recognizer = remember { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    val barcodeClient = remember {
        BarcodeScanning.getClient(BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_EAN_13, Barcode.FORMAT_EAN_8, Barcode.FORMAT_UPC_A, Barcode.FORMAT_UPC_E).build())
    }
    val session = remember {
        LabelSession(
            ocr = LabelOcr { id ->
                val b = bitmaps.get(id) ?: return@LabelOcr Result.failure(IllegalStateException("Zdjęcie nie jest już w pamięci."))
                recognizer.process(InputImage.fromBitmap(b, 0)).await().map { vt ->
                    val pos = vt.textBlocks.flatMap { it.lines }.mapNotNull { l -> l.boundingBox?.let { r -> PosLine(l.text, r.left.toFloat(), r.top.toFloat(), r.right.toFloat(), r.bottom.toFloat()) } }
                    OcrOutput(if (pos.isEmpty()) vt.text else OcrRows.build(pos), pos.map { com.bioos.domain.products.OcrLine(it.text, it.height) })
                }
            },
            barcode = LabelBarcodeReader { id ->
                val b = bitmaps.get(id) ?: return@LabelBarcodeReader null
                barcodeClient.process(InputImage.fromBitmap(b, 0)).await().getOrNull()?.firstNotNullOfOrNull { it.rawValue }
            },
            ai = LabelAiReader { id ->
                val b = bitmaps.get(id) ?: return@LabelAiReader Result.failure(IllegalStateException("Zdjęcie nie jest już w pamięci."))
                val cfg = configRepo.config.value
                bridge.readLabelFromPhoto(b, cfg.aiProvider, cfg.activeModelName(), configRepo.getApiKey(cfg.aiProvider), configRepo.getApiKey(AiProvider.GROQ))
            },
            aiAllReader = com.bioos.data.products.LabelMultiAiReader { ids ->
                val cfg = configRepo.config.value
                bridge.readLabelRowsFromPhotos(ids.mapNotNull { bitmaps.get(it) }, cfg.aiProvider, cfg.activeModelName(), configRepo.getApiKey(cfg.aiProvider), configRepo.getApiKey(AiProvider.GROQ))
            }
        )
    }
    val ui by session.state.collectAsState()
    var edit by remember { mutableStateOf(LabelEdit(name = start.name, barcode = start.barcode, nameTouched = false, barcodeTouched = false)) }
    var nextId by remember { mutableIntStateOf(1) }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var askAi by remember { mutableStateOf(false) }
    var askAiAll by remember { mutableStateOf(false) }
    var showSkipped by remember { mutableStateOf(false) }
    val photoFile = remember { File(context.cacheDir, "label_session_photo.jpg") }

    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { bitmaps.clear(); runCatching { photoFile.delete() }; runCatching { recognizer.close() }; runCatching { barcodeClient.close() } } }
    LaunchedEffect(ui.merged) { edit = edit.sync(ui.merged, start.name, start.barcode) }
    // kod ze zdjęcia: własna baza → baza PL → Open Food Facts (ta sama drabina co skaner na żywo); gdy produkt już jest, pokazujemy to zamiast tworzyć duplikat
    var lookedUp by remember { mutableStateOf<String?>(null) }
    var existing by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(ui.merged.barcode) {
        val code = ui.merged.barcode ?: return@LaunchedEffect
        if (code == lookedUp) return@LaunchedEffect
        lookedUp = code
        existing = when (val r = repo.lookupBarcode(code)) {
            is com.bioos.data.products.LookupResult.Local -> "Ten kod ma już produkt w Twojej bazie: ${r.product.displayName}."
            is com.bioos.data.products.LookupResult.Fetched -> "Znaleziono w bazie (Open Food Facts / baza PL): ${r.product.displayName} — dodano jako „do potwierdzenia”. Sprawdź go z opakowaniem na ekranie Produkty."
            else -> null
        }
    }

    fun addBitmap(bmp: Bitmap?) {
        if (bmp == null) { error = "Nie udało się wczytać zdjęcia — spróbuj ponownie."; return }
        if (ui.photos.size >= LabelParams.MAX_PHOTOS) { error = "Limit ${LabelParams.MAX_PHOTOS} zdjęć w sesji — usuń któreś."; return }
        val id = nextId++
        bitmaps.put(id, bmp); error = null
        scope.launch { session.add(id) }
    }

    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (!ok) return@rememberLauncherForActivityResult
        val bmp = LabelPhotoFile.decode(photoFile, 2048)
        runCatching { photoFile.delete() }       // plik zdjęcia nie zostaje na telefonie
        addBitmap(bmp)
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? -> if (uri != null) addBitmap(LabelPhotoFile.decode(context, uri, 2048)) }
    val cameraGate = rememberPermissionGate(Perms.camera(), "Bez zgody na aparat nie zrobię zdjęcia etykiety — możesz wybrać zdjęcie z galerii.") { error = it }

    BackHandler { onDone(null) }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Dodaj produkt ze zdjęć", style = MaterialTheme.typography.titleLarge)
            Text(
                "Zrób kilka zdjęć: przód (nazwa, marka), tabela wartości odżywczych (także w częściach), waga porcji lub opakowania, kod kreskowy. " +
                    "Odczyt idzie najpierw lokalnie na telefonie (bez internetu). Do AI zdjęcia trafiają tylko po Twoim kliknięciu i tylko te, których nie udało się odczytać. " +
                    "Zdjęcia nie są zapisywane — po zamknięciu ekranu znikają.",
                style = MaterialTheme.typography.bodySmall
            )
            Text(
                "Tabela owinięta wokół opakowania: zrób kilka zdjęć z nakładaniem, tak aby na każdym były nagłówki sekcji.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary
            )
            // miniatury
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(ui.photos, key = { it.id }) { p ->
                    Card {
                        Column(Modifier.padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.size(72.dp)) {
                                bitmaps.thumb(p.id)?.let { Image(it.asImageBitmap(), contentDescription = "Zdjęcie ${p.id}", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                            }
                            Text(when (p.status) { PhotoStatus.READING -> "czytam…"; PhotoStatus.FAILED -> "błąd"; PhotoStatus.DONE -> if (p.unreadable) "nieczytelne" else if (p.local?.isEmpty == false) "tabela" else "tekst" }, style = MaterialTheme.typography.labelSmall)
                            TextButton(onClick = { session.remove(p.id); bitmaps.remove(p.id) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Usuń") }
                        }
                    }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { cameraGate { camera.launch(FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", photoFile)) } },
                    enabled = ui.photos.size < LabelParams.MAX_PHOTOS, modifier = Modifier.heightIn(min = 48.dp)
                ) { Text(if (ui.photos.isEmpty()) "Zrób zdjęcie" else "Dodaj kolejne zdjęcie") }
                OutlinedButton(onClick = { gallery.launch("image/*") }, enabled = ui.photos.size < LabelParams.MAX_PHOTOS, modifier = Modifier.heightIn(min = 48.dp)) { Text("Z galerii") }
                Text("${ui.photos.size}/${LabelParams.MAX_PHOTOS}", style = MaterialTheme.typography.labelMedium, modifier = Modifier.align(Alignment.CenterVertically))
            }
            existing?.let { msg ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(msg, style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(onClick = { onDone(msg) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Zamknij — produkt już jest") }
                    }
                }
            }
            ui.message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            if (ui.busy) Text("Czytam zdjęcia…", style = MaterialTheme.typography.bodySmall)

            // co zadziałało lokalnie, a co poszło do AI
            if (ui.photos.isNotEmpty()) {
                val local = ui.merged.values.filter { it.value.origin == ReadOrigin.LOCAL }.keys.joinToString { it.label }
                val aiF = ui.merged.values.filter { it.value.origin == ReadOrigin.AI }.keys.joinToString { it.label }
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Lokalnie (OCR na telefonie): ${local.ifEmpty { "nic jeszcze" }}", style = MaterialTheme.typography.bodySmall)
                        Text("Przez AI: ${aiF.ifEmpty { "nic" }}" + if (ui.sentToAi.isNotEmpty()) " — wysłano zdjęcia: ${ui.sentToAi.joinToString()}" else " — żadne zdjęcie nie zostało wysłane", style = MaterialTheme.typography.bodySmall)
                        if (ui.merged.missingRequired.isNotEmpty()) Text("Brakuje: ${ui.merged.missingRequired.joinToString { it.label.lowercase() }}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
                if (ui.aiCandidates.isNotEmpty() && !ui.busy) Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("OCR nie odczytał wszystkich pól z ${if (ui.aiCandidates.size == 1) "jednego zdjęcia" else "${ui.aiCandidates.size} zdjęć"}. Mogę wysłać je do dostawcy AI (Ty wybierasz: klucz i model z Ustawień), żeby przepisał brakujące liczby. AI uzupełnia tylko braki — nie nadpisuje tego, co odczytano lokalnie.", style = MaterialTheme.typography.bodySmall)
                        Button(onClick = { askAi = true }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Wyślij te zdjęcia do AI") }
                    }
                }
                if (ui.aiAllSuggested && !ui.busy) Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Lokalnie nie udało się złożyć kompletnych wierszy tabeli (nazwy i wartości mogą być na różnych zdjęciach). Mogę wysłać WSZYSTKIE ${ui.photos.size} zdjęcia w jednym zapytaniu do dostawcy AI — odczyta nazwy i wartości po kolejności i sekcjach, a aplikacja sprawdzi, czy liczby się zgadzają. Niczego nie zgadujemy.", style = MaterialTheme.typography.bodySmall)
                        Button(onClick = { askAiAll = true }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Wyślij wszystkie zdjęcia do AI") }
                    }
                }
                if (askAiAll) androidx.compose.material3.AlertDialog(
                    onDismissRequest = { askAiAll = false },
                    title = { Text("Wysłać wszystkie zdjęcia do AI?") },
                    text = { Text("Wszystkie ${ui.photos.size} zdjęcia (całe obrazy) zostaną wysłane w jednym zapytaniu do dostawcy AI wybranego w Ustawieniach. Zdjęcia nie są zapisywane na telefonie.") },
                    confirmButton = { TextButton(onClick = { askAiAll = false; scope.launch { session.runAiAll() } }) { Text("Wyślij") } },
                    dismissButton = { TextButton(onClick = { askAiAll = false }) { Text("Anuluj") } }
                )
                if (askAi) androidx.compose.material3.AlertDialog(
                    onDismissRequest = { askAi = false },
                    title = { Text("Wysłać zdjęcia do AI?") },
                    text = { Text("Zdjęcia nr ${ui.aiCandidates.joinToString()} zostaną wysłane do dostawcy AI wybranego w Ustawieniach. Dostawca zobaczy całe zdjęcie. Pozostałe zdjęcia zostają na telefonie.") },
                    confirmButton = { TextButton(onClick = { askAi = false; scope.launch { session.runAi() } }) { Text("Wyślij") } },
                    dismissButton = { TextButton(onClick = { askAi = false }) { Text("Anuluj") } }
                )
            }

            if (ui.photos.isNotEmpty()) {
                if (ui.merged.pairs.isNotEmpty()) Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Pary nazwa → wartość", style = MaterialTheme.typography.titleSmall)
                        ui.merged.pairs.forEach { p ->
                            Text("${p.name} → ${p.value}" + (if (p.byOrder) " • dopasowano po kolejności" else "") + (if (p.field == null) " • nie śledzimy" else ""), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                ui.merged.pairProblems.forEach { Text("! $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                Text("Sprawdź i popraw", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(edit.name, { edit = edit.withName(it) }, label = { Text("Nazwa produktu") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(edit.brand, { edit = edit.withBrand(it) }, label = { Text("Marka") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(edit.barcode, { edit = edit.withBarcode(it) }, label = { Text("Kod kreskowy (zapisany przy produkcie)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                if (ui.merged.barcodeConflict.isNotEmpty()) Text("Zdjęcia mają różne kody: ${ui.merged.barcodeConflict.joinToString()} — wybierz właściwy.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                ui.merged.portionG?.let { Text("Waga porcji z etykiety: ${LabelEdit.fmt(it)} g" + (ui.merged.packageG?.let { p -> " • opakowanie: ${LabelEdit.fmt(p)} g" } ?: ""), style = MaterialTheme.typography.bodySmall) }
                if (ui.merged.portionMode) {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Produkt liczony w porcjach", style = MaterialTheme.typography.titleSmall)
                            Text("Etykieta podaje wartości tylko NA PORCJĘ i nie ma wagi porcji, więc nie przeliczam na 100 g. W dzienniku wpiszesz liczbę porcji (np. 1 saszetka).", style = MaterialTheme.typography.bodySmall)
                            OutlinedTextField(edit.portionLabel, { edit = edit.withPortionLabel(it) }, label = { Text("Co to jest 1 porcja (np. 1 saszetka (8 tabletek))") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
                if (!ui.merged.portionMode) OutlinedTextField(edit.pieceWeight, { edit = edit.withPiece(it) }, label = { Text("Waga sztuki / porcji (g, opcjonalnie)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())

                for (f in LabelField.values()) {
                    val merged = ui.merged.values[f]; val conflict = ui.merged.conflicts[f]
                    if (merged == null && conflict == null && !f.required && f !in edit.touched) continue
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        OutlinedTextField(
                            edit.texts[f].orEmpty(), { edit = edit.set(f, it) }, label = { Text("${f.label} (${f.unit} ${if (ui.merged.portionMode) "na porcję" else "na 100 g"})${if (f.required) " *" else ""}") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth()
                        )
                        val tag = when {
                            f in edit.touched -> "poprawione ręcznie"
                            merged == null -> null
                            else -> (if (merged.origin == ReadOrigin.AI) "AI ze zdjęcia !" else "OCR") + (if (merged.byOrder) " • dopasowano po kolejności !" else "") + (if (merged.converted) " • przeliczone z porcji ${ui.merged.portionG?.let { LabelEdit.fmt(it) + " g" }} !" else "") +
                                " • pewność: ${merged.confidence.label}" + (if (merged.agreedPhotos >= 2) " (zgodne zdjęcia: ${merged.agreedPhotos})" else "") + " • zdjęcie ${merged.photo}"
                        }
                        tag?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = if (merged?.origin == ReadOrigin.AI || merged?.converted == true) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant) }
                        if (conflict != null && f !in edit.touched) {
                            Text("Zdjęcia podają różne liczby — wybierz:", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                conflict.forEach { c -> AssistChip(onClick = { edit = edit.choose(f, c.value) }, label = { Text("${LabelEdit.fmt(c.value)} (zdjęcie ${c.photo}${if (c.origin == ReadOrigin.AI) ", AI" else ""})") }) }
                            }
                        }
                    }
                }
                val issues = edit.issues(ui.merged)
                (issues.errors + edit.badFields().map { "${it.label}: wpisz liczbę." }).distinct().forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                issues.warnings.forEach { Text("⚠ $it", style = MaterialTheme.typography.bodySmall) }
                ui.merged.warnings.forEach { Text("⚠ $it", style = MaterialTheme.typography.bodySmall) }
                if (ui.merged.skipped.isNotEmpty()) {
                    TextButton(onClick = { showSkipped = !showSkipped }, modifier = Modifier.heightIn(min = 48.dp)) { Text("${if (showSkipped) "▼" else "▶"} pominięte (nie śledzimy): ${ui.merged.skipped.size}") }
                    if (showSkipped) Column {
                        ui.merged.skipped.forEach { Text("${it.name}: ${it.value}", style = MaterialTheme.typography.bodySmall) }
                        Text("Te pozycje nie są zapisywane.", style = MaterialTheme.typography.labelSmall)
                    }
                }
                Text("Pola z „%RWS” pomijam. Cukry i tłuszcze nasycone służą tylko do kontroli — produkt przechowuje energię, makro, błonnik, sód i mikroelementy.", style = MaterialTheme.typography.labelSmall)
            }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, maxLines = 4) }
        if (ui.photos.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(edit.checkedWithPackage, { edit = edit.withChecked(it) })
            Text("Liczby sprawdzone z opakowaniem", style = MaterialTheme.typography.bodyMedium)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Button(
                enabled = !saving && ui.photos.isNotEmpty() && !ui.busy, modifier = Modifier.heightIn(min = 48.dp).weight(1f),
                onClick = {
                    error = null
                    when (val b = edit.build(ui.merged, System.currentTimeMillis())) {
                        is LabelBuild.Errors -> error = b.messages.joinToString(" ")
                        is LabelBuild.Ok -> { saving = true; scope.launch {
                            when (val r = repo.save(b.product, edit.checkedWithPackage)) {
                                is SaveResult.Rejected -> error = r.messages.joinToString(" ")
                                is SaveResult.Saved -> { onSaved(r.id); onDone("Zapisano: ${b.product.displayName}." + r.warnings.joinToString("") { w -> "\n⚠ $w" }) }
                            }
                            saving = false
                        } }
                    }
                }
            ) { Text(if (saving) "Zapisuję…" else "Zapisz produkt") }
            OutlinedButton(onClick = { onDone(null) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Anuluj") }
        }
    }
}
