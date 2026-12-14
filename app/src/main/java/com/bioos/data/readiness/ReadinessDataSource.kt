package com.bioos.data.readiness

import com.bioos.data.db.BioDao
import com.bioos.data.db.HrvSessionEntity
import com.bioos.data.db.MorningReadinessEntity
import com.bioos.domain.hrv.RrCodec
import com.bioos.domain.readiness.MorningRecord

/** Sesja pomiaru HRV z surowymi R-R (1/1024 s). */
data class HrvSessionRecord(
    val id: Long = 0,
    val dayKey: String,
    val startedAtMs: Long,
    val durationSec: Int,
    val beatCount: Int,
    val validBeatCount: Int,
    val artifactFraction: Double,
    val rmssdMs: Double?,
    val restingBpm: Int?,
    val accepted: Boolean,
    val rrTicks: List<Int>
)

/** Dane porannego HRV/snu/gotowości. Room w aplikacji, pamięć w testach. */
interface ReadinessDataSource {
    suspend fun morningSince(fromDayKey: String): List<MorningRecord>
    suspend fun getMorning(dayKey: String): MorningRecord?
    suspend fun saveMorning(record: MorningRecord)
    suspend fun deleteMorning(dayKey: String)
    suspend fun saveHrvSession(session: HrvSessionRecord): Long
    suspend fun hrvSession(id: Long): HrvSessionRecord?
}

class RoomReadinessDataSource(private val dao: BioDao) : ReadinessDataSource {

    override suspend fun morningSince(fromDayKey: String): List<MorningRecord> = dao.getMorningReadinessSince(fromDayKey).map(::toDomain)

    override suspend fun getMorning(dayKey: String): MorningRecord? = dao.getMorningReadiness(dayKey)?.let(::toDomain)

    override suspend fun saveMorning(record: MorningRecord) = dao.upsertMorningReadiness(
        MorningReadinessEntity(record.dayKey, record.timestampMs, record.rmssdMs, record.restingBpm, record.hrvSessionId, record.sleepHours, record.readiness)
    )

    override suspend fun deleteMorning(dayKey: String) = dao.deleteMorningReadiness(dayKey)

    override suspend fun saveHrvSession(session: HrvSessionRecord): Long = dao.insertHrvSession(
        HrvSessionEntity(
            dayKey = session.dayKey, startedAtMs = session.startedAtMs, durationSec = session.durationSec, beatCount = session.beatCount,
            validBeatCount = session.validBeatCount, artifactFraction = session.artifactFraction, rmssdMs = session.rmssdMs,
            restingBpm = session.restingBpm, accepted = session.accepted, rrRaw = RrCodec.encode(session.rrTicks)
        )
    )

    override suspend fun hrvSession(id: Long): HrvSessionRecord? = dao.getHrvSession(id)?.let {
        HrvSessionRecord(it.id, it.dayKey, it.startedAtMs, it.durationSec, it.beatCount, it.validBeatCount, it.artifactFraction,
            it.rmssdMs, it.restingBpm, it.accepted, RrCodec.decode(it.rrRaw))
    }

    private fun toDomain(e: MorningReadinessEntity) =
        MorningRecord(e.dayKey, e.timestampMs, e.rmssdMs, e.restingBpm, e.hrvSessionId, e.sleepHours, e.readiness)
}
