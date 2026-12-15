package com.bioos.data.body

import com.bioos.data.profile.InMemoryProfileDataSource
import com.bioos.data.profile.ProfileMapper
import com.bioos.data.profile.ProfileRepository
import com.bioos.data.profile.ProfileState
import com.bioos.domain.body.BodyMeasurement
import com.bioos.domain.body.BodyPhoto
import com.bioos.domain.body.PhotoAngle
import com.bioos.domain.body.Reading
import com.bioos.domain.body.Site
import com.bioos.domain.nutrition.WeightEntry
import com.bioos.domain.profile.validProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.ZoneId
import java.time.ZonedDateTime

class InMemoryBodyDataSource : BodyDataSource {
    val rows = linkedMapOf<String, BodyMeasurement>()
    val photoRows = mutableListOf<BodyPhoto>()
    var failOnUpsert: Exception? = null
    var failOnInsertPhoto: Exception? = null
    var writeDelayMs = 0L
    private var nextId = 1L

    override suspend fun getMeasurements() = rows.values.toList()
    override suspend fun upsertMeasurement(m: BodyMeasurement) {
        if (writeDelayMs > 0) delay(writeDelayMs)
        failOnUpsert?.let { throw it }
        rows[m.dayKey] = m
    }
    override suspend fun deleteMeasurement(dayKey: String) { rows.remove(dayKey) }
    override suspend fun getPhotos() = photoRows.toList()
    override suspend fun insertPhoto(photo: BodyPhoto): Long {
        failOnInsertPhoto?.let { throw it }
        val id = nextId++
        photoRows += photo.copy(id = id)
        return id
    }
    override suspend fun deletePhoto(id: Long) { photoRows.removeAll { it.id == id } }
}

class BodyRepositoryTest {

    @get:Rule val tmp = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var profileStore: InMemoryProfileDataSource
    private lateinit var profiles: ProfileRepository
    private lateinit var source: InMemoryBodyDataSource
    private lateinit var storage: PhotoStorage
    private lateinit var repo: BodyRepository
    private var nowMs = at(2026, 3, 1)

    private fun at(y: Int, m: Int, d: Int) = ZonedDateTime.of(y, m, d, 7, 0, 0, 0, ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Before
    fun setUp() {
        profileStore = InMemoryProfileDataSource()
        profileStore.profile = ProfileMapper.toEntity(validProfile(), 1, 1, 1)
        profiles = ProfileRepository(profileStore, scope, clock = { nowMs })
        source = InMemoryBodyDataSource()
        storage = PhotoStorage(tmp.root)
        repo = BodyRepository(source, profiles, storage, scope, clock = { nowMs })
    }

    private suspend fun ready() { withTimeout(5_000) { profiles.state.first { it is ProfileState.Ready } } }
    private fun full(waist: Double = 84.0) = mapOf(Site.WAIST to Reading(waist, waist + 0.4), Site.CHEST to Reading(100.0, 100.5), Site.BICEPS to Reading(35.0, 35.2))

    // ---------- pomiary ----------

    @Test fun `zapis pomiaru - srednie z dwoch odczytow w odczycie, dzien z zegara`() = runBlocking {
        ready()
        val out = repo.saveMeasurement(full())
        assertTrue("wynik: $out", out is BodyRepository.SaveOutcome.Saved)
        val m = repo.measurements.value.single()
        assertEquals("2026-03-01", m.dayKey)
        assertEquals(84.2, m.avg(Site.WAIST)!!, 1e-6)
        assertEquals(100.25, m.avg(Site.CHEST)!!, 1e-6)
        assertNull(m.avg(Site.THIGH)) // nie wpisano — brak, a nie zero
    }

    @Test fun `jeden pomiar na dzien - drugi tego dnia zastepuje pierwszy, nastepny dzien dopisuje`() = runBlocking {
        ready()
        repo.saveMeasurement(full(84.0))
        repo.saveMeasurement(full(83.0))
        assertEquals(1, repo.measurements.value.size)
        assertEquals(83.2, repo.measurements.value.single().avg(Site.WAIST)!!, 1e-6)
        nowMs = at(2026, 3, 8)
        repo.saveMeasurement(full(82.0))
        assertEquals(listOf("2026-03-01", "2026-03-08"), repo.measurements.value.map { it.dayKey })
    }

    @Test fun `waga z formularza trafia do serii wagi i do profilu, nie do tabeli pomiarow`() = runBlocking {
        ready()
        val out = repo.saveMeasurement(full(), weightKg = 79.4f)
        assertTrue(out is BodyRepository.SaveOutcome.Saved)
        assertEquals(listOf(WeightEntry("2026-03-01", 79.4f)), profiles.weights.value.filter { it.dayKey == "2026-03-01" })
        assertEquals(79.4f, (profiles.state.value as ProfileState.Ready).profile.weightKg)
        // BodyMeasurement w ogóle nie ma pola wagi — jedno źródło prawdy
        assertFalse(BodyMeasurement::class.java.declaredFields.any { it.name.contains("weight", ignoreCase = true) })
    }

    @Test fun `blad walidacji - nic nie zapisane, a lista bledow jawna`() = runBlocking {
        ready()
        val out = repo.saveMeasurement(mapOf(Site.WAIST to Reading(10.0, 10.0)), weightKg = 300f)
        assertTrue(out is BodyRepository.SaveOutcome.Invalid)
        val errors = (out as BodyRepository.SaveOutcome.Invalid).errors
        assertTrue(errors.joinToString(), errors.any { it.startsWith("Talia") } && errors.any { it.startsWith("Waga") })
        assertTrue(repo.measurements.value.isEmpty())
        assertTrue(source.rows.isEmpty())
    }

    @Test fun `wyjatek bazy - Failed z komunikatem, a nastepny zapis dziala`() = runBlocking {
        ready()
        source.failOnUpsert = IllegalStateException("dysk pelny")
        val out = repo.saveMeasurement(full())
        assertTrue("wynik: $out", out is BodyRepository.SaveOutcome.Failed)
        assertTrue((out as BodyRepository.SaveOutcome.Failed).message.contains("dysk pelny"))
        source.failOnUpsert = null
        assertTrue(repo.saveMeasurement(full()) is BodyRepository.SaveOutcome.Saved)
    }

    @Test fun `ostrzezenia przy roznicy odczytow sa zwracane, zapis dochodzi do skutku`() = runBlocking {
        ready()
        val out = repo.saveMeasurement(mapOf(Site.WAIST to Reading(84.0, 85.5)))
        assertTrue(out is BodyRepository.SaveOutcome.Saved)
        assertTrue((out as BodyRepository.SaveOutcome.Saved).warnings.single().contains("zmierz jeszcze raz"))
        assertEquals(1, repo.measurements.value.size)
    }

    @Test fun `poranne tetno i HRV sa zapisywane razem z pomiarem`() = runBlocking {
        ready()
        repo.saveMeasurement(full(), morningRestingBpm = 58, morningRmssdMs = 52.5f)
        val m = repo.measurements.value.single()
        assertEquals(58, m.morningRestingBpm); assertEquals(52.5f, m.morningRmssdMs)
    }

    @Test fun `wyjscie z ekranu w trakcie zapisu nie gubi pomiaru`() = runBlocking {
        ready()
        source.writeDelayMs = 150
        val screen = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val job = screen.launch { repo.saveMeasurement(full()) }
        delay(40)
        job.cancelAndJoin()
        withTimeout(2_000) { repo.measurements.first { it.isNotEmpty() } }
        assertEquals(1, source.rows.size)
    }

    // ---------- zdjęcia ----------

    @Test fun `zdjecie w prywatnym katalogu aplikacji - rejestracja po zrobieniu`() = runBlocking {
        ready()
        val file = repo.newPhotoFile(PhotoAngle.FRONT)
        assertTrue(file.parentFile!!.absolutePath.startsWith(tmp.root.absolutePath)) // poza galerią: katalog bazowy aplikacji
        assertEquals("photos", file.parentFile!!.name)
        file.writeBytes(ByteArray(2048) { 1 })
        val out = repo.registerPhoto(PhotoAngle.FRONT, file)
        assertTrue("wynik: $out", out is BodyRepository.PhotoOutcome.Saved)
        val p = repo.photos.value.single()
        assertEquals(PhotoAngle.FRONT, p.angle); assertEquals("2026-03-01", p.dayKey)
        assertTrue(repo.photoFile(p).exists())
    }

    @Test fun `anulowany aparat - brak pliku lub pusty plik to jawny blad i brak sierot`() = runBlocking {
        ready()
        val missing = repo.newPhotoFile(PhotoAngle.SIDE)
        assertTrue(repo.registerPhoto(PhotoAngle.SIDE, missing) is BodyRepository.PhotoOutcome.Failed)
        val empty = repo.newPhotoFile(PhotoAngle.BACK).also { it.createNewFile() }
        val out = repo.registerPhoto(PhotoAngle.BACK, empty)
        assertTrue(out is BodyRepository.PhotoOutcome.Failed)
        assertTrue((out as BodyRepository.PhotoOutcome.Failed).message.contains("nie zostało zapisane"))
        assertFalse(empty.exists())
        assertTrue(repo.photos.value.isEmpty())
    }

    @Test fun `blad bazy przy rejestracji zdjecia usuwa plik`() = runBlocking {
        ready()
        source.failOnInsertPhoto = IllegalStateException("blad")
        val file = repo.newPhotoFile(PhotoAngle.FRONT).also { it.writeBytes(ByteArray(10)) }
        assertTrue(repo.registerPhoto(PhotoAngle.FRONT, file) is BodyRepository.PhotoOutcome.Failed)
        assertFalse(file.exists())
    }

    @Test fun `usuniecie zdjecia kasuje wiersz i plik`() = runBlocking {
        ready()
        val file = repo.newPhotoFile(PhotoAngle.FRONT).also { it.writeBytes(ByteArray(100)) }
        repo.registerPhoto(PhotoAngle.FRONT, file)
        val p = repo.photos.value.single()
        assertTrue(repo.deletePhoto(p))
        assertTrue(repo.photos.value.isEmpty())
        assertFalse(repo.photoFile(p).exists())
    }

    @Test fun `nazwa pliku nie moze wyjsc poza katalog zdjec`() {
        val f = storage.file("../../etc/passwd")
        assertEquals("passwd", f.name)
        assertEquals(storage.dir.absolutePath, f.parentFile!!.absolutePath)
    }

    @Test fun `kazde ujecie ma osobna nazwe pliku`() {
        val names = PhotoAngle.entries.map { storage.newFile(it, "2026-03-01", 1L).name }
        assertEquals(3, names.toSet().size)
        assertNotNull(names.first { "FRONT" in it })
    }
}
