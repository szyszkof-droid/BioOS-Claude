package com.bioos.data.body

import com.bioos.data.db.BioDao
import com.bioos.data.db.BodyMeasurementRowEntity
import com.bioos.data.db.BodyPhotoEntity
import com.bioos.domain.body.BodyMeasurement
import com.bioos.domain.body.BodyPhoto
import com.bioos.domain.body.PhotoAngle
import com.bioos.domain.body.Reading
import com.bioos.domain.body.Site

/** Dane pomiarów i zdjęć (Room w aplikacji, pamięć w testach). */
interface BodyDataSource {
    suspend fun getMeasurements(): List<BodyMeasurement>
    /** Jeden pomiar na dzień: zapis tego samego dnia zastępuje poprzedni. */
    suspend fun upsertMeasurement(m: BodyMeasurement)
    suspend fun deleteMeasurement(dayKey: String) {}
    suspend fun getPhotos(): List<BodyPhoto>
    suspend fun insertPhoto(photo: BodyPhoto): Long
    suspend fun deletePhoto(id: Long)
}

object BodyMapper {
    fun toEntity(m: BodyMeasurement): BodyMeasurementRowEntity {
        fun a(s: Site) = m.readings[s]?.a?.toFloat()
        fun b(s: Site) = m.readings[s]?.b?.toFloat()
        return BodyMeasurementRowEntity(
            dayKey = m.dayKey, timestampMs = m.timestampMs,
            waistA = a(Site.WAIST), waistB = b(Site.WAIST), chestA = a(Site.CHEST), chestB = b(Site.CHEST),
            bicepsA = a(Site.BICEPS), bicepsB = b(Site.BICEPS), forearmA = a(Site.FOREARM), forearmB = b(Site.FOREARM),
            thighA = a(Site.THIGH), thighB = b(Site.THIGH), calfA = a(Site.CALF), calfB = b(Site.CALF),
            hipsA = a(Site.HIPS), hipsB = b(Site.HIPS), neckA = a(Site.NECK), neckB = b(Site.NECK),
            shouldersA = a(Site.SHOULDERS), shouldersB = b(Site.SHOULDERS),
            morningRestingBpm = m.morningRestingBpm, morningRmssdMs = m.morningRmssdMs
        )
    }

    fun toDomain(e: BodyMeasurementRowEntity): BodyMeasurement {
        fun r(a: Float?, b: Float?) = Reading(a?.toDouble(), b?.toDouble())
        val readings = mapOf(
            Site.WAIST to r(e.waistA, e.waistB), Site.CHEST to r(e.chestA, e.chestB), Site.BICEPS to r(e.bicepsA, e.bicepsB),
            Site.FOREARM to r(e.forearmA, e.forearmB), Site.THIGH to r(e.thighA, e.thighB), Site.CALF to r(e.calfA, e.calfB),
            Site.HIPS to r(e.hipsA, e.hipsB), Site.NECK to r(e.neckA, e.neckB), Site.SHOULDERS to r(e.shouldersA, e.shouldersB)
        ).filterValues { !it.isEmpty }
        return BodyMeasurement(e.dayKey, e.timestampMs, readings, e.morningRestingBpm, e.morningRmssdMs)
    }
}

class RoomBodyDataSource(private val dao: BioDao) : BodyDataSource {
    override suspend fun getMeasurements() = dao.getMeasurements().map(BodyMapper::toDomain)
    override suspend fun upsertMeasurement(m: BodyMeasurement) { dao.upsertMeasurement(BodyMapper.toEntity(m)) }
    override suspend fun deleteMeasurement(dayKey: String) { dao.deleteMeasurementByDayKey(dayKey) }
    override suspend fun getPhotos() = dao.getBodyPhotos().mapNotNull { e ->
        PhotoAngle.entries.firstOrNull { it.name == e.angle }?.let { BodyPhoto(e.id, e.dayKey, e.timestampMs, it, e.fileName) }
    }
    override suspend fun insertPhoto(photo: BodyPhoto) =
        dao.insertBodyPhoto(BodyPhotoEntity(dayKey = photo.dayKey, timestampMs = photo.timestampMs, angle = photo.angle.name, fileName = photo.fileName))
    override suspend fun deletePhoto(id: Long) = dao.deleteBodyPhoto(id)
}
