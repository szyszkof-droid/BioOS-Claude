package com.bioos.ui.newui

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModelProvider
import com.bioos.core.config.ConfigRepository
import com.bioos.data.atlas.MovementPhase
import com.bioos.data.atlas.ExerciseAtlasRepository
import com.bioos.data.atlas.ExerciseAtlasViewModel
import com.bioos.domain.strength.AtlasList
import com.bioos.domain.strength.ExerciseRef
import com.bioos.sensors.VoiceCueHelper
import kotlinx.coroutines.flow.MutableStateFlow

private val atlasRefSaver = androidx.compose.runtime.saveable.Saver<ExerciseRef?, Array<String>>(
    save = { ref -> ref?.let { arrayOf(it.id.orEmpty(), it.name) } },
    restore = { parts -> ExerciseRef(parts[0].ifEmpty { null }, parts[1]) }
)

private tailrec fun Context.findComponentActivity(): ComponentActivity? = when (this) {
    is ComponentActivity -> this
    is ContextWrapper -> baseContext.findComponentActivity()
    else -> null
}

/**
 * Trasa `trening:atlas` (3.2): ten sam [ExerciseAtlasViewModel] i repozytorium co dotychczasowy Atlas (baza 870+, dopasowanie po nazwach z katalogu, zdjęcia z cache i downsamplingiem),
 * nowy układ planszy. [openRequest] — ćwiczenie do otwarcia w panelu (jednorazowo); [onBack] dostaje ćwiczenie, z którym wchodzono (do przywrócenia bieżącego ćwiczenia w Sile), [onUse] = „Użyj w treningu”.
 */
@Composable
fun NewAtlasRoute(configRepo: ConfigRepository, openRequest: MutableStateFlow<ExerciseRef?>, onBack: (restore: ExerciseRef?) -> Unit, onUse: (ExerciseRef) -> Unit) {
    val context = LocalContext.current
    val activity = remember(context) { context.findComponentActivity() }
    val vm = remember(activity) {
        ViewModelProvider(checkNotNull(activity) { "Atlas wymaga ComponentActivity" }, ExerciseAtlasViewModel.Factory(ExerciseAtlasRepository.get(context)))[ExerciseAtlasViewModel::class.java]
    }
    val ui by vm.state.collectAsState()
    val favorites by configRepo.favoriteExercises.collectAsState()
    val voice = remember { VoiceCueHelper(context) }
    DisposableEffect(Unit) { onDispose { voice.shutdown() } }

    var query by rememberSaveable { mutableStateOf("") }
    var panelOpen by rememberSaveable { mutableStateOf(false) }
    var openedFor by rememberSaveable(stateSaver = atlasRefSaver) { mutableStateOf<ExerciseRef?>(null) }
    var panelRef by rememberSaveable(stateSaver = atlasRefSaver) { mutableStateOf<ExerciseRef?>(null) }
    fun show(ref: ExerciseRef) {
        panelRef = ref
        panelOpen = true
        vm.show(ref)
    }

    // ćwiczenie z Siły („Atlas ćwiczeń”, ikona „i”): otwierane jednorazowo w panelu
    LaunchedEffect(Unit) {
        val request = openRequest.value
        if (request != null) {
            show(request)
            openedFor = request
            openRequest.value = null
        } else if (panelOpen && vm.state.value.selected == null) {
            panelRef?.let(::show)
        }
    }

    val library = configRepo.customExerciseLibrary
    val definitions by library.definitions.collectAsState()
    val selected = ui.selected
    val own = definitions.firstOrNull { it.ref.key == selected?.key }
    val photoKey = own?.ref?.key?.takeIf { panelOpen }
    val startPhoto = rememberExercisePhoto(photoKey, MovementPhase.START)
    val endPhoto = rememberExercisePhoto(photoKey, MovementPhase.END)
    var editKey by rememberSaveable { mutableStateOf<String?>(null) }
    definitions.firstOrNull { it.ref.key == editKey }?.let { existing ->
        val app = context.applicationContext as com.bioos.BioOsApp
        EditCustomExercise(app.database.bioDao(), library, existing, onDeleted = { editKey = null; panelOpen = false }) { editKey = null }
        return
    }
    val app = context.applicationContext as com.bioos.BioOsApp
    val plan by app.trainingService.plan.collectAsState()
    val storedPlan = (plan as? com.bioos.data.strength.PlanState.Ready)?.stored
    val lastSet = if (panelOpen && own != null) key(own.ref.key) {
        val dao = app.database.bioDao()
        produceState<com.bioos.data.db.StrengthSetEntity?>(null, dao, own.historyName) {
            value = dao.getRecentSetsForCustomName(own.historyName, limit = 1).firstOrNull()
        }.value
    } else null
    val panelRoles = selected?.let { exerciseMuscleRoles(it, own, ui.matched) }.orEmpty()
    val completedSets = if (panelOpen && selected != null && panelRoles.isNotEmpty()) {
        val dao = (context.applicationContext as com.bioos.BioOsApp).database.bioDao()
        weeklyExerciseSets(dao)?.let { it[selected.key]?.sets ?: 0 }
    } else null
    var parentKeys by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    fun closeCard() {
        val previous = parentKeys.lastOrNull()
        if (previous == null) panelOpen = false else {
            parentKeys = ArrayList(parentKeys.dropLast(1))
            show(atlasLink(previous, definitions)?.ref ?: ExerciseRef.fromKey(previous))
        }
    }
    androidx.activity.compose.BackHandler(enabled = panelOpen && (parentKeys.isNotEmpty() || openedFor == null), onBack = ::closeCard)
    val speechState by voice.polishSpeechState.collectAsState()
    var reading by remember(selected?.key) { mutableStateOf(false) }
    DisposableEffect(selected?.key, panelOpen) { onDispose { voice.stopSpeaking(); reading = false } }
    val panel = if (panelOpen && selected != null) AtlasPanelUi(
        ref = selected, exercise = selected.exercise,
        matchedLine = ui.matched?.let { "Baza Free-Exercise-DB: ${it.name} • Sprzęt: ${it.equipment}" },
        message = ui.message, loading = ui.loadingDb || ui.loadingImages, bitmaps = ui.bitmaps,
        englishSteps = ui.matched?.instructionsEn.orEmpty().take(4),
        alternatives = selected.exercise?.let { AtlasList.alternativesOf(it) }.orEmpty(), favorite = selected.key in favorites,
        muscleRoles = panelRoles, completedSets = completedSets,
        ownLinks = own?.substitutes.orEmpty().mapNotNull { atlasLink(it, definitions) },
        planDays = storedPlan?.plan?.days?.filter { day -> day.items.any { it.exerciseId == selected.key } }?.joinToString { it.name }.orEmpty(),
        onOpenLink = { ref ->
            val index = parentKeys.indexOf(ref.key)
            parentKeys = if (index >= 0) ArrayList(parentKeys.take(index)) else ArrayList(parentKeys + selected.key)
            show(ref)
        },
        readNotes = if (speechState == com.bioos.sensors.PolishSpeechState.AVAILABLE) { text ->
            reading = true
            voice.speakReply(text, {}, { reading = false })
        } else null, readingNotes = reading, stopNotes = { voice.stopSpeaking(); reading = false },
        ownDefinition = own, lastKg = lastSet?.weightKg, lastSet = lastSet?.let { "${setKg(it.weightKg)} kg × ${it.reps}" }, startPhoto = startPhoto, endPhoto = endPhoto, displayName = own?.name ?: selected.name, onEdit = own?.let { { editKey = it.ref.key } }
    ) else null

    val dbHint = when {
        ui.loadingDb -> "Wczytuję bazę ćwiczeń…"
        ui.db.isEmpty() -> ui.message ?: "Baza ćwiczeń jest niedostępna (brak internetu?). Katalog i opisy działają offline."
        else -> null
    }

    NewAtlasView(
        query = query, catalog = remember(query) { AtlasList.catalog(null, query) }, db = ui.db, dbHint = dbHint,
        favorites = favorites, selectedKey = if (panelOpen) selected?.key else null, panel = panel,
        thumbPath = { e -> vm.thumbPathFor(e.freeDbNames) }, loadThumb = { vm.thumbnail(it) },
        ownExercises = remember(definitions, query) {
            val search = AtlasList.fold(query.trim())
            definitions.filter { AtlasList.fold(it.name).contains(search) || AtlasList.fold(it.englishName).contains(search) }
        },
        onSelectOwn = ::show,
        actions = AtlasActions(
            onBack = { onBack(openedFor) }, onQuery = { query = it },
            onSelectCatalog = { show(ExerciseRef.of(it)) },
            onSelectDb = { d -> vm.showDbEntry(d); panelRef = vm.state.value.selected; panelOpen = true },
            onClosePanel = ::closeCard,
            onToggleFavorite = { r -> configRepo.toggleFavoriteExercise(r.key) },
            onUse = onUse,
            onVideo = { r ->
                runCatching {
                    val qv = Uri.encode(r.exercise?.videoQuery ?: "${r.name} technika")
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=$qv")))
                }
            },
            onSpeak = { e -> voice.testSpeakNow("${e.namePl}. ${e.steps.joinToString(" ")} ${e.cues.joinToString(" ")}") }
        )
    )
}
