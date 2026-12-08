package com.bioos.data.atlas

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.bioos.domain.strength.ExerciseRef
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AtlasUiState(
    val loadingDb: Boolean = true,
    val db: List<FreeDbExerciseEntry> = emptyList(),
    /** Wybrane ćwiczenie: z katalogu (stałe ID) albo własne/z wyszukiwarki bazy (id = null). */
    val selected: ExerciseRef? = null,
    val matched: FreeDbExerciseEntry? = null,
    val bitmaps: List<Bitmap> = emptyList(),
    val loadingImages: Boolean = false,
    val message: String? = null,
    val searchResults: List<FreeDbExerciseEntry> = emptyList()
)

/**
 * Cała logika ładowania Atlasu poza Composable: baza ćwiczeń, dopasowanie po ID z katalogu, zdjęcia z downsamplingiem.
 * Stan przeżywa obrót ekranu (ViewModel), a ładowania są anulowane przy zmianie wyboru.
 */
class ExerciseAtlasViewModel(private val repo: ExerciseAtlasRepository) : ViewModel() {

    private val _state = MutableStateFlow(AtlasUiState())
    val state: StateFlow<AtlasUiState> = _state.asStateFlow()
    private var imagesJob: Job? = null

    init {
        viewModelScope.launch {
            val db = repo.loadDatabase()
            _state.update {
                it.copy(
                    loadingDb = false, db = db,
                    message = if (db.isEmpty()) "Nie udało się wczytać bazy zdjęć (brak internetu?). Opisy ćwiczeń działają offline." else null
                )
            }
            _state.value.selected?.let { show(it) }
        }
    }

    /** Pokaż ćwiczenie z katalogu (po ID) lub własne. */
    fun show(ref: ExerciseRef) {
        _state.update { it.copy(selected = ref, matched = null, bitmaps = emptyList()) }
        val db = _state.value.db
        if (db.isEmpty()) return
        val exercise = ref.exercise
        val match = when {
            exercise != null -> AtlasLogic.matchFreeDb(exercise.freeDbNames, db)
            else -> AtlasLogic.matchFreeDb(listOf(ref.name), db) // własne: nazwa z wyszukiwarki bazy (angielska)
        }
        loadImages(match)
    }

    /** Wybór wyniku wyszukiwania w pełnej bazie — ćwiczenie własne o angielskiej nazwie. */
    fun showDbEntry(entry: FreeDbExerciseEntry) {
        _state.update { it.copy(selected = ExerciseRef(null, entry.name), searchResults = emptyList()) }
        loadImages(entry)
    }

    fun search(query: String) {
        _state.update { it.copy(searchResults = AtlasLogic.search(query, it.db)) }
    }

    /** Miniatura listy (z cache dyskowego, bez pobierania) pierwszego zdjęcia pozycji bazy; null = jeszcze nie ma na telefonie. */
    suspend fun thumbnail(imagePath: String?): Bitmap? = imagePath?.let { repo.thumbnailIfCached(it) }

    /** Ścieżka pierwszego zdjęcia dla ćwiczenia z katalogu (dopasowanie po nazwach z katalogu) — do miniatury w liście. */
    fun thumbPathFor(freeDbNames: List<String>): String? = AtlasLogic.matchFreeDb(freeDbNames, _state.value.db)?.imagePaths?.firstOrNull()

    private fun loadImages(match: FreeDbExerciseEntry?) {
        imagesJob?.cancel()
        _state.update { it.copy(matched = match, bitmaps = emptyList(), loadingImages = match != null && match.imagePaths.isNotEmpty()) }
        if (match == null || match.imagePaths.isEmpty()) return
        imagesJob = viewModelScope.launch {
            val result = repo.loadBitmaps(match.imagePaths)
            _state.update {
                it.copy(
                    bitmaps = result.bitmaps, loadingImages = false,
                    message = if (result.bitmaps.isEmpty() && result.failed > 0) "Nie udało się pobrać zdjęć tego ćwiczenia." else it.message
                )
            }
        }
    }

    class Factory(private val repo: ExerciseAtlasRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = ExerciseAtlasViewModel(repo) as T
    }
}
