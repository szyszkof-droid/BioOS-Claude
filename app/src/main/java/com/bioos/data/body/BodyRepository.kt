package com.bioos.data.body

import com.bioos.core.log.BioLog
import com.bioos.data.profile.ProfileRepository
import com.bioos.domain.body.BodyMeasurement
import com.bioos.domain.body.BodyPhoto
import com.bioos.domain.body.MeasurementRules
import com.bioos.domain.body.PhotoAngle
import com.bioos.domain.body.Reading
import com.bioos.domain.body.Site
import com.bioos.domain.nutrition.DayKeys
import com.bioos.domain.profile.ProfileValidation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Jedyne miejsce zapisu pomiarów obwodów i zdjęć. Waga idzie WYŁĄCZNIE przez [ProfileRepository.recordWeight] (seria `weight_log`).
 * Zapisy są nieanulowalne i serializowane; każdy wynik jest jawny dla UI.
 */
class BodyRepository(
    private val source: BodyDataSource,
    private val profileRepo: ProfileRepository,
    private val photoStorage: PhotoStorage,
    scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis
) {
    private val mutex = Mutex()

    private val _measurements = MutableStateFlow<List<BodyMeasurement>>(emptyList())
    val measurements: StateFlow<List<BodyMeasurement>> = _measurements.asStateFlow()

    private val _photos = MutableStateFlow<List<BodyPhoto>>(emptyList())
    val photos: StateFlow<List<BodyPhoto>> = _photos.asStateFlow()

    init {
        scope.launch(Dispatchers.IO) { mutex.withLock { reload() } }
    }

    sealed interface SaveOutcome {
        data class Saved(val warnings: List<String>) : SaveOutcome
        data class Invalid(val errors: List<String>) : SaveOutcome
        data class Failed(val message: String) : SaveOutcome
    }

    sealed interface PhotoOutcome {
        data class Saved(val photo: BodyPhoto) : PhotoOutcome
        data class Failed(val message: String) : PhotoOutcome
    }

    private suspend fun reload() {
        _measurements.value = source.getMeasurements().sortedBy { it.dayKey }
        _photos.value = source.getPhotos()
    }

    /** Zapis dzisiejszego pomiaru (opcjonalnie z wagą z tego samego poranka). Jeden pomiar na dzień — drugi tego dnia zastępuje pierwszy. */
    suspend fun saveMeasurement(
        readings: Map<Site, Reading>,
        weightKg: Float? = null,
        morningRestingBpm: Int? = null,
        morningRmssdMs: Float? = null
    ): SaveOutcome {
        val check = MeasurementRules.validate(readings)
        val errors = check.errors.toMutableList()
        if (weightKg != null && weightKg !in ProfileValidation.WEIGHT_MIN..ProfileValidation.WEIGHT_MAX) {
            errors += "Waga: ${ProfileValidation.WEIGHT_MIN.toInt()}–${ProfileValidation.WEIGHT_MAX.toInt()} kg."
        }
        if (errors.isNotEmpty()) return SaveOutcome.Invalid(errors)

        return withContext(NonCancellable) {
            mutex.withLock {
                val now = clock()
                val measurement = BodyMeasurement(
                    dayKey = DayKeys.of(now), timestampMs = now,
                    readings = readings.filterValues { !it.isEmpty },
                    morningRestingBpm = morningRestingBpm, morningRmssdMs = morningRmssdMs
                )
                try {
                    source.upsertMeasurement(measurement)
                    reload()
                } catch (e: Exception) {
                    BioLog.e("Zapis pomiarów ciała nie powiódł się", e)
                    return@withLock SaveOutcome.Failed("Błąd zapisu pomiarów: ${e.message ?: e::class.java.simpleName}")
                }
                val warnings = check.warnings.toMutableList()
                if (weightKg != null) {
                    // Waga ma jedną serię (weight_log) — tu tylko ją wywołujemy, bez drugiej kopii w pomiarach.
                    val recorded = profileRepo.recordWeight(weightKg)
                    if (!recorded) warnings += "Pomiary zapisano, ale wagi nie udało się zapisać (brak profilu?)."
                }
                SaveOutcome.Saved(warnings)
            }
        }
    }

    /** Usuwa pomiar obwodów z podanego dnia (waga w `weight_log` pozostaje osobno). */
    suspend fun deleteMeasurement(dayKey: String): Boolean = withContext(NonCancellable) {
        mutex.withLock {
            try {
                source.deleteMeasurement(dayKey)
                reload()
                BioLog.i("Ciało: usunięto pomiar obwodów z dnia $dayKey")
                true
            } catch (e: Exception) {
                BioLog.e("Usunięcie pomiaru ciała nie powiodło się", e)
                false
            }
        }
    }

    /** Rejestruje zdjęcie zrobione aparatem do pliku z [PhotoStorage.newFile]. Pusty/nieistniejący plik = jawny błąd. */
    suspend fun registerPhoto(angle: PhotoAngle, file: File): PhotoOutcome = withContext(NonCancellable) {
        mutex.withLock {
            if (!photoStorage.isValid(file)) {
                runCatching { file.delete() }
                return@withLock PhotoOutcome.Failed("Zdjęcie nie zostało zapisane (aparat anulowany lub brak miejsca).")
            }
            val now = clock()
            val photo = BodyPhoto(0, DayKeys.of(now), now, angle, file.name)
            try {
                val id = source.insertPhoto(photo)
                reload()
                PhotoOutcome.Saved(photo.copy(id = id))
            } catch (e: Exception) {
                BioLog.e("Zapis zdjęcia nie powiódł się", e)
                runCatching { file.delete() } // nie zostawiamy plików-sierot
                PhotoOutcome.Failed("Błąd zapisu zdjęcia: ${e.message ?: e::class.java.simpleName}")
            }
        }
    }

    /** Usuwa zdjęcie z bazy i z dysku. */
    suspend fun deletePhoto(photo: BodyPhoto): Boolean = withContext(NonCancellable) {
        mutex.withLock {
            try {
                source.deletePhoto(photo.id)
                photoStorage.delete(photo.fileName)
                reload()
                true
            } catch (e: Exception) {
                BioLog.e("Usunięcie zdjęcia nie powiodło się", e)
                false
            }
        }
    }

    fun photoFile(photo: BodyPhoto): File = photoStorage.file(photo.fileName)
    fun newPhotoFile(angle: PhotoAngle): File = clock().let { photoStorage.newFile(angle, DayKeys.of(it), it) }
}
