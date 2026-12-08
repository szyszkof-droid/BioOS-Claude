package com.bioos.ui.newui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.key
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bioos.core.config.CustomExerciseDefinition
import com.bioos.data.atlas.FreeDbExerciseEntry
import com.bioos.domain.strength.Exercise
import com.bioos.domain.strength.ExerciseRef
import com.bioos.data.atlas.AtlasLogic
import kotlinx.coroutines.delay

/** Szczegóły wybranego ćwiczenia w dolnym panelu Atlasu (wszystko gotowe z kodu i z `ExerciseAtlasViewModel`). */
class AtlasPanelUi(
    val ref: ExerciseRef, val exercise: Exercise?, val matchedLine: String?, val message: String?, val loading: Boolean,
    val bitmaps: List<Bitmap>, val englishSteps: List<String>, val alternatives: List<Exercise>, val favorite: Boolean, val displayName: String = ref.name,
    val onEdit: (() -> Unit)? = null, val ownDefinition: CustomExerciseDefinition? = null, val lastSet: String? = null,
    val startPhoto: ExercisePhotoUi? = null, val endPhoto: ExercisePhotoUi? = null,
    val muscleRoles: Map<String, com.bioos.domain.strength.MuscleRole> = emptyMap(), val completedSets: Int? = null,
    val lastKg: Float? = null, val ownLinks: List<AtlasLink> = emptyList(), val planDays: String = "",
    val onOpenLink: (ExerciseRef) -> Unit = {}, val readNotes: ((String) -> Unit)? = null,
    val readingNotes: Boolean = false, val stopNotes: () -> Unit = {}
)

class AtlasActions(
    val onBack: () -> Unit, val onQuery: (String) -> Unit,
    val onSelectCatalog: (Exercise) -> Unit, val onSelectDb: (FreeDbExerciseEntry) -> Unit, val onClosePanel: () -> Unit,
    val onToggleFavorite: (ExerciseRef) -> Unit, val onUse: (ExerciseRef) -> Unit, val onVideo: (ExerciseRef) -> Unit, val onSpeak: (Exercise) -> Unit
)

/**
 * Plansza „Atlas ćwiczeń” (3.2; tylko z flagą „Nowy interfejs”, trasa `trening:atlas`): katalog polski na górze (filtr grupy + wyszukiwanie), pełna baza 870+ jako druga sekcja,
 * szczegóły w DOLNYM PANELU w ekranie (nie `Dialog`; chowa się przy otwartej klawiaturze, żeby nie zasłaniać pola szukania). Dane i zdjęcia z tego samego `ExerciseAtlasViewModel` co dotychczasowy Atlas:
 * miniatury listy z cache dyskowego bez pobierania z sieci, zdjęcia szczegółów pobierane raz i trzymane w cache.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NewAtlasView(
    query: String, catalog: List<Exercise>, db: List<FreeDbExerciseEntry>, dbHint: String?,
    favorites: Set<String>, selectedKey: String?, panel: AtlasPanelUi?,
    thumbPath: (Exercise) -> String?, loadThumb: suspend (String?) -> Bitmap?, actions: AtlasActions,
    ownExercises: List<CustomExerciseDefinition> = emptyList(), onSelectOwn: (ExerciseRef) -> Unit = {}
) {
    var applied by rememberSaveable { mutableStateOf(AtlasFilters()) }
    var draft by rememberSaveable { mutableStateOf<AtlasFilters?>(null) }
    val dbCandidates = remember(query, db) {
        if (query.isBlank()) db else AtlasLogic.search(query, db, limit = Int.MAX_VALUE)
    }
    val hintOnly = query.isBlank() && applied.size == 0 || query.trim().length == 1
    val dbResults = remember(dbCandidates, applied, hintOnly) {
        if (hintOnly) emptyList() else dbCandidates.filter(applied::matches)
    }
    val visibleOwn = remember(ownExercises, applied) { ownExercises.filter(applied::matches) }
    val visibleCatalog = remember(catalog, applied) { catalog.filter(applied::matches) }
    val hint = dbHint ?: when {
        hintOnly -> "Wpisz co najmniej 2 znaki po angielsku lub wybierz filtry bez wpisywania nazwy."
        dbResults.isEmpty() -> "Brak wyników w pełnej bazie."
        else -> null
    }
    draft?.let { selection ->
        val count = remember(catalog, ownExercises, dbCandidates, selection, query) {
            catalog.count(selection::matches) + ownExercises.count(selection::matches) +
                if (query.trim().length == 1 || query.isBlank() && selection.size == 0) 0 else dbCandidates.count(selection::matches)
        }
        AtlasFilterSheet(selection, count, { draft = it }, {
            applied = selection
            draft = null
            if (panel != null) actions.onClosePanel()
        }, { draft = null })
    }
    val imeVisible = WindowInsets.isImeVisible
    BoxWithConstraints(Modifier.fillMaxSize().imePadding().testTag("atlas_screen")) {
        val panelMax = maxHeight * 0.56f
        val panelVisible = panel != null && !imeVisible
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 20.dp, top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = actions.onBack, modifier = Modifier.size(BioTokens.MinTouch).testTag("atlas_back")) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Wróć", tint = BioTokens.Text) }
                Column(Modifier.padding(start = 6.dp)) {
                    Text("Trening", fontSize = BioTokens.Small, color = BioTokens.TextSecondary)
                    Text("Atlas ćwiczeń", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = BioTokens.Text)
                }
            }
            Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query, onValueChange = actions.onQuery, singleLine = true,
                    label = { Text("Szukaj ćwiczenia") }, placeholder = { Text("po polsku w katalogu albo po angielsku w pełnej bazie") },
                    modifier = Modifier.fillMaxWidth().testTag("atlas_search")
                )
                BioButton(if (applied.size == 0) "Filtry Atlasu" else "Filtry Atlasu · ${applied.size}",
                    { draft = applied }, Modifier.fillMaxWidth().testTag("atlas_filters"), kind = BioButtonKind.OUTLINED)
            }
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = if (panelVisible) panelMax else 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (visibleOwn.isNotEmpty()) {
                    item { BioSectionLabel("Własne ćwiczenia") }
                    items(visibleOwn, key = { it.ref.key }) { own ->
                        ExerciseRow(own.name, own.equipment, selectedKey == own.ref.key, own.ref.key in favorites,
                            null, loadThumb, "atlas_own_${own.ref.key}") { onSelectOwn(own.ref) }
                    }
                }
                item { BioSectionLabel("Katalog (po polsku) · ${visibleCatalog.size}") }
                if (visibleCatalog.isEmpty()) item { Text("Brak ćwiczeń w katalogu dla tego filtra.", fontSize = BioTokens.Small, color = BioTokens.TextSecondary, modifier = Modifier.testTag("atlas_catalog_empty")) }
                items(visibleCatalog, key = { "c_" + it.id }) { e ->
                    ExerciseRow(e.namePl, com.bioos.domain.strength.AtlasList.subtitle(e), selectedKey == e.id, e.id in favorites, thumbPath(e), loadThumb, "atlas_catalog_row_${e.id}") { actions.onSelectCatalog(e) }
                }
                item { BioSectionLabel("Pełna baza (870+, nazwy angielskie)", modifier = Modifier.padding(top = 8.dp)) }
                hint?.let { h -> item { Text(h, fontSize = BioTokens.Small, color = BioTokens.TextSecondary, modifier = Modifier.testTag("atlas_db_hint")) } }
                items(dbResults, key = { "d_" + it.id }) { d ->
                    ExerciseRow(d.name, "${d.primaryMuscles} · ${d.equipment}", false, false, d.imagePaths.firstOrNull(), loadThumb, "atlas_db_row_${d.id}") { actions.onSelectDb(d) }
                }
                item { Box(Modifier.height(8.dp)) }
            }
        }
        // dolny panel NAKŁADA się na listę (nie ściska jej): lista ma dolny odstęp równy wysokości panelu, więc ostatnie pozycje da się przewinąć nad panel
        if (panel != null && panelVisible) Box(Modifier.align(Alignment.BottomCenter)) { key(panel.ref.key) { AtlasPanel(panel, panelMax, actions) } }
    }
}

@Composable
private fun ExerciseRow(title: String, subtitle: String, selected: Boolean, favorite: Boolean, imagePath: String?, loadThumb: suspend (String?) -> Bitmap?, tag: String, onClick: () -> Unit) {
    val thumb by produceState<Bitmap?>(null, imagePath) { value = loadThumb(imagePath) }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 72.dp).clip(RoundedCornerShape(16.dp)).background(BioTokens.Surface).border(1.dp, if (selected) BioTokens.Accent else BioTokens.Outline, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp).testTag(tag),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(Modifier.size(56.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFF1F2630))) {
            thumb?.let { Image(it.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        }
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = BioTokens.Text)
            Text(subtitle, fontSize = BioTokens.Helper, color = BioTokens.TextSecondary)
        }
        if (favorite) Icon(Icons.Default.Star, contentDescription = "Ulubione", tint = BioTokens.Warn, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun CadenceDisplay(tempo: String) {
    if (tempo.isBlank()) {
        Text("—", color = BioTokens.TextSecondary)
        return
    }
    val phases = listOf("W dół", "Pauza", "W górę", "Pauza")
    val parts = tempo.split('-', '–')
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        phases.zip(parts).forEach { (phase, raw) ->
            val seconds = raw.trim()
            Column(Modifier.weight(1f).background(BioTokens.SurfaceRaised, RoundedCornerShape(10.dp)).padding(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (seconds.equals("X", ignoreCase = true)) "X" else "$seconds s",
                    style = MaterialTheme.typography.titleMedium, color = BioTokens.Accent)
                Text(phase, style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
            }
        }
    }
    if (parts.any { it.trim().equals("X", ignoreCase = true) }) {
        Text("X · ruch dynamiczny", color = BioTokens.TextSecondary, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun PhasePhoto(label: String, exerciseName: String, exerciseKey: String, photo: ExercisePhotoUi, showImage: Boolean, modifier: Modifier) {
    var confirmRemoval by rememberSaveable(exerciseKey) { mutableStateOf(false) }
    val chooseLabel = if (photo.image == null) "Dodaj zdjęcie" else "Zmień zdjęcie"
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        BioSectionLabel(label)
        if (showImage) {
            Box(Modifier.fillMaxWidth().height(112.dp).clip(RoundedCornerShape(12.dp)).background(BioTokens.SurfaceRaised),
                contentAlignment = Alignment.Center) {
                if (photo.image != null) Image(photo.image.asImageBitmap(), "$label · $exerciseName",
                    modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                else Text("—", color = BioTokens.TextSecondary)
            }
        }
        BioButton(chooseLabel, photo.choose, Modifier.fillMaxWidth(), kind = BioButtonKind.OUTLINED,
            enabled = !photo.busy, contentDescription = "$chooseLabel · $label")
        if (photo.image != null) {
            BioButton("Usuń zdjęcie", { confirmRemoval = true }, Modifier.fillMaxWidth(), kind = BioButtonKind.GHOST,
                enabled = !photo.busy, contentDescription = "Usuń zdjęcie · $label")
            if (confirmRemoval) AlertDialog(
                onDismissRequest = { confirmRemoval = false },
                title = { Text("Usunąć zdjęcie z karty ćwiczenia?") },
                text = { Text("$exerciseName · $label") },
                confirmButton = { TextButton(onClick = { confirmRemoval = false; photo.remove() }) {
                    Text("Usuń", color = BioTokens.Danger)
                } },
                dismissButton = { TextButton(onClick = { confirmRemoval = false }) { Text("Anuluj") } },
                containerColor = BioTokens.Surface
            )
        }
        if (photo.error) Text("! Nie udało się zapisać zmiany zdjęcia. Spróbuj ponownie.", color = BioTokens.Warn)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AtlasPanel(p: AtlasPanelUi, maxHeight: androidx.compose.ui.unit.Dp, actions: AtlasActions) {
    var animate by remember(p.ref.key) { mutableStateOf(true) }
    var frame by remember(p.ref.key) { mutableIntStateOf(0) }
    LaunchedEffect(p.bitmaps.size, animate, p.ref.key) {
        frame = 0
        if (p.bitmaps.size >= 2 && animate) while (true) { delay(1200L); frame = (frame + 1) % p.bitmaps.size }
    }
    Column(
        Modifier.fillMaxWidth().heightIn(max = maxHeight).clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)).background(BioTokens.Surface)
            .border(1.dp, BioTokens.Outline, RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)).testTag("atlas_panel")
    ) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.align(Alignment.CenterHorizontally).size(width = 44.dp, height = 5.dp).clip(RoundedCornerShape(3.dp)).background(BioTokens.Outline))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    p.ownDefinition?.let { own ->
                        BioSectionLabel(listOfNotNull("Baza prywatna", own.exerciseType?.label).joinToString(" · "))
                    }
                    Text(p.displayName, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = BioTokens.Text, modifier = Modifier.testTag("atlas_panel_title"))
                    p.ownDefinition?.let { own ->
                        if (own.englishName.isNotBlank()) Text(own.englishName, fontSize = BioTokens.Small, color = BioTokens.TextSecondary)
                        Text("ID · ${own.ref.key}", fontSize = BioTokens.Caption, color = BioTokens.TextSecondary)
                    }
                    p.exercise?.let { e ->
                        Text("${e.group.label} · ${e.type.label} · powtórzenia ${e.repRange} · przerwa ${e.restSeconds.first}–${e.restSeconds.last} s · sprzęt: ${e.tier.label}", fontSize = BioTokens.Helper, color = BioTokens.TextSecondary, modifier = Modifier.testTag("atlas_panel_meta"))
                        Text("Zaangażowane mięśnie: ${e.musclesText}", fontSize = BioTokens.Helper, color = BioTokens.TextSecondary)
                    }
                    p.matchedLine?.let { Text(it, fontSize = BioTokens.Caption, color = BioTokens.TextSecondary) }
                }
                p.exercise?.let { e -> IconButton(onClick = { actions.onSpeak(e) }, modifier = Modifier.size(BioTokens.MinTouch).testTag("atlas_speak")) { Icon(Icons.Default.VolumeUp, contentDescription = "Przeczytaj na głos", tint = BioTokens.Accent) } }
                IconButton(onClick = actions.onClosePanel, modifier = Modifier.size(BioTokens.MinTouch).testTag("atlas_close")) { Icon(Icons.Default.Close, contentDescription = "Zamknij", tint = BioTokens.TextSecondary) }
            }
            if (p.startPhoto != null && p.endPhoto != null) {
                BioSectionLabel("Własne media")
                val showImages = p.startPhoto.image != null || p.endPhoto.image != null
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PhasePhoto("Początek ruchu", p.displayName, p.ref.key, p.startPhoto, showImages, Modifier.weight(1f))
                    PhasePhoto("Koniec ruchu", p.displayName, p.ref.key, p.endPhoto, showImages, Modifier.weight(1f))
                }
                if (p.startPhoto.image != null && p.endPhoto.image != null) {
                    key(p.ref.key) { MovementPreview(p.displayName, p.startPhoto.image, p.endPhoto.image) }
                }
            }
            p.ownDefinition?.let { own ->
                val intro = listOf(own.name, own.movement, own.equipment, own.movementTempo.takeIf(String::isNotBlank)?.let { "Tempo $it" }.orEmpty(), own.techniqueNotes).filter(String::isNotBlank).joinToString(". ")
                BioButton(if (p.readingNotes) "Zatrzymaj instruktaż" else "Instruktaż", {
                    if (p.readingNotes) p.stopNotes() else p.readNotes?.invoke(intro)
                }, Modifier.fillMaxWidth(), kind = BioButtonKind.OUTLINED, enabled = p.readingNotes || p.readNotes != null)
                OwnAtlasParameters(own, p.lastSet, p.lastKg)
                BioSectionLabel("Tempo ruchu")
                CadenceDisplay(own.movementTempo)

            }
            AtlasMuscleVolume(p.muscleRoles, p.completedSets, p.ownDefinition != null)
            p.ownDefinition?.let { own ->
                AuthorNotes(own, p.readNotes, p.readingNotes, p.stopNotes)
                BioCard {
                    BioSectionLabel("Zamienniki motoryczne")
                    if (p.ownLinks.isEmpty()) Text("Brak wybranych zamienników", color = BioTokens.TextSecondary)
                    p.ownLinks.forEach { link ->
                        BioButton(link.name, { p.onOpenLink(link.ref) }, Modifier.fillMaxWidth(), BioButtonKind.OUTLINED)
                    }
                }
                Text("Plan · " + p.planDays.ifBlank { "Ćwiczenie spoza planu" }, color = BioTokens.TextSecondary)
            }
            p.message?.let { Text(it, fontSize = BioTokens.Small, color = BioTokens.Warn, modifier = Modifier.testTag("atlas_message")) }
            when {
                p.loading -> Box(Modifier.fillMaxWidth().height(120.dp).clip(RoundedCornerShape(12.dp)).background(BioTokens.Background), contentAlignment = Alignment.Center) { Text("Pobieram zdjęcia instruktażowe…", fontSize = BioTokens.Small, color = BioTokens.TextSecondary, modifier = Modifier.testTag("atlas_loading")) }
                p.bitmaps.isNotEmpty() -> {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(if (animate) "Ruch: faza ${frame + 1} z ${p.bitmaps.size}" else "Faza 1 i faza 2 obok siebie", fontSize = BioTokens.Helper, color = BioTokens.Warn)
                        if (p.bitmaps.size >= 2) BioChip(if (animate) "Animacja: WŁ" else "Pokaż obok siebie", { animate = !animate }, Modifier.testTag("atlas_photo_toggle"), tone = BioTone.NEUTRAL)
                    }
                    if (animate || p.bitmaps.size == 1) Image(p.bitmaps[frame.coerceIn(0, p.bitmaps.size - 1)].asImageBitmap(), contentDescription = p.ref.name, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(12.dp)).background(Color.Black).testTag("atlas_photo"))
                    else Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        p.bitmaps.take(2).forEachIndexed { i, b -> Image(b.asImageBitmap(), contentDescription = "Faza ${i + 1}", contentScale = ContentScale.Crop, modifier = Modifier.weight(1f).height(160.dp).clip(RoundedCornerShape(10.dp))) }
                    }
                }
            }
            p.onEdit?.let { BioButton("Edytuj ćwiczenie", it, Modifier.fillMaxWidth(), kind = BioButtonKind.OUTLINED) }
            BioButton("Wideo (YT)", { actions.onVideo(p.ref) }, Modifier.fillMaxWidth().testTag("atlas_video"), kind = BioButtonKind.OUTLINED, height = BioTokens.ActionHeight)
            if (p.exercise != null) {
                BioSectionLabel("3 wskazówki")
                Column { p.exercise.cues.forEachIndexed { i, c -> Text("${i + 1}. $c", fontSize = 14.sp, color = BioTokens.Text, modifier = Modifier.padding(top = 2.dp).testTag("atlas_cue_$i")) } }
                BioSectionLabel("Jak wykonać")
                Column { p.exercise.steps.forEach { Text(it, fontSize = BioTokens.Small, color = BioTokens.Text, modifier = Modifier.padding(top = 2.dp)) } }
                Text("Ból, uraz lub choroba: skonsultuj się z lekarzem lub fizjoterapeutą. Opisy techniki nie są poradą medyczną.", fontSize = BioTokens.Helper, color = BioTokens.TextSecondary)
                if (p.alternatives.isNotEmpty()) {
                    BioSectionLabel("Zamienniki")
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        p.alternatives.forEach { a -> BioChip(a.namePl, { actions.onSelectCatalog(a) }, Modifier.testTag("atlas_alt_${a.id}"), tone = BioTone.NEUTRAL) }
                    }
                }
            } else if (p.ownDefinition == null || p.englishSteps.isNotEmpty()) {
                // ćwiczenie spoza katalogu (z pełnej bazy): opis po angielsku z bazy, bez zgadywania polskiego
                BioSectionLabel("Opis (angielski, z bazy)")
                if (p.englishSteps.isEmpty()) Text("Brak opisu dla tego ćwiczenia.", fontSize = BioTokens.Small, color = BioTokens.TextSecondary, modifier = Modifier.testTag("atlas_no_description"))
                p.englishSteps.forEachIndexed { i, s -> Text("${i + 1}. $s", fontSize = BioTokens.Small, color = BioTokens.Text, modifier = Modifier.padding(top = 2.dp)) }
            }
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = { actions.onToggleFavorite(p.ref) },
                    modifier = Modifier.size(BioTokens.PrimaryActionHeight).clip(RoundedCornerShape(20.dp)).border(1.dp, BioTokens.Outline, RoundedCornerShape(20.dp)).testTag("atlas_fav").semantics { contentDescription = if (p.favorite) "Usuń z ulubionych" else "Dodaj do ulubionych" }
                ) { Icon(if (p.favorite) Icons.Default.Star else Icons.Default.StarBorder, contentDescription = null, tint = BioTokens.Warn) }
                BioButton("Użyj w treningu", { actions.onUse(p.ref) }, Modifier.weight(1f).testTag("atlas_use"), height = BioTokens.PrimaryActionHeight)
            }
        }
    }
}
