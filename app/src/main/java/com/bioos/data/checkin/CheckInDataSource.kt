package com.bioos.data.checkin

import com.bioos.core.log.BioLog
import com.bioos.data.db.BioDao
import com.bioos.data.db.CheckInReportEntity
import com.bioos.domain.checkin.ChangeDecision
import com.bioos.domain.checkin.ReportCodec
import com.bioos.domain.checkin.StoredReport
import com.bioos.domain.nutrition.Estimates

data class ProteinEvidence(val grams: Map<String, Int>, val estimatedDays: List<String> = emptyList())

/** Dane Tygodniowej Korekty: raporty (jeden na tydzień) i białko dzienne do adherence. Room w aplikacji, pamięć w testach. */
interface CheckInDataSource {
    /** Suma białka z dnia ("yyyy-MM-dd" → g) od podanego dnia. */
    suspend fun proteinPerDay(fromDayKey: String): Map<String, Int>
    suspend fun proteinEvidence(days: List<String>): ProteinEvidence =
        ProteinEvidence(proteinPerDay(days.min()).filterKeys { it in days })
    suspend fun getReport(weekKey: String): StoredReport?
    /** Zapisuje raport tygodnia (zastępuje istniejący z tym samym weekKey) i zwraca go z nadanym id. */
    suspend fun saveReport(report: StoredReport): StoredReport
    suspend fun updateDecisions(id: Long, decisions: List<ChangeDecision>)
    suspend fun recentReports(limit: Int): List<StoredReport>
}

class RoomCheckInDataSource(private val dao: BioDao) : CheckInDataSource {

    override suspend fun proteinPerDay(fromDayKey: String): Map<String, Int> =
        dao.getDailyProteinSince(fromDayKey).associate { it.dayKey to it.proteinG }

    override suspend fun proteinEvidence(days: List<String>): ProteinEvidence {
        val byDay = dao.proteinBySource(days).groupBy { it.dayKey }
        return ProteinEvidence(
            grams = byDay.mapValues { (_, rows) -> rows.sumOf { it.proteinG } },
            estimatedDays = days.filter { day ->
                byDay[day].orEmpty().any { Estimates.needsConfirmation(it.estimateSource, it.estimateConfirmed) }
            }
        )
    }

    override suspend fun getReport(weekKey: String): StoredReport? = dao.getCheckInReport(weekKey)?.let(::toDomain)

    override suspend fun saveReport(report: StoredReport): StoredReport {
        val id = dao.upsertCheckInReport(
            CheckInReportEntity(
                weekKey = report.weekKey, dayKey = report.dayKey, createdAtMs = report.createdAtMs,
                goal = report.report.goal.name, verdictKind = report.report.verdictKind.name, verdict = report.report.verdict,
                reportJson = ReportCodec.encodeReport(report.report), decisionsJson = ReportCodec.encodeDecisions(report.decisions),
                sleepHours = report.sleepHours?.toFloat()
            )
        )
        return report.copy(id = id)
    }

    override suspend fun updateDecisions(id: Long, decisions: List<ChangeDecision>) =
        dao.updateCheckInDecisions(id, ReportCodec.encodeDecisions(decisions))

    override suspend fun recentReports(limit: Int): List<StoredReport> = dao.getCheckInReports(limit).mapNotNull(::toDomain)

    /** Uszkodzony JSON jednego raportu nie może zablokować całej historii: pomijamy go i zgłaszamy błąd. */
    private fun toDomain(e: CheckInReportEntity): StoredReport? = try {
        StoredReport(
            id = e.id, weekKey = e.weekKey, dayKey = e.dayKey, createdAtMs = e.createdAtMs, sleepHours = e.sleepHours?.toDouble(),
            report = ReportCodec.decodeReport(e.reportJson), decisions = ReportCodec.decodeDecisions(e.decisionsJson)
        )
    } catch (ex: Exception) {
        BioLog.e("Nie można odczytać raportu check-in z tygodnia ${e.weekKey}", ex)
        null
    }
}
