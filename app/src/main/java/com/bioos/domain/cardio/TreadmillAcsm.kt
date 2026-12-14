package com.bioos.domain.cardio

import java.util.Locale
import kotlin.math.roundToInt

enum class TreadmillGait { AUTO, WALK, RUN }

/** Wynik obliczeń metabolicznych ACSM dla bieżni. */
data class AcsmResult(
    val vo2MlKgMin: Double,
    val mets: Double,
    val usedRunningFormula: Boolean,
    val kcalPerMin: Double?,
    val vo2PerBeat: Double?
)

/** Zapisana lub wprowadzona sesja bieżni do wyliczania zaleceń prędkości i nachylenia. */
data class TreadmillSessionLog(
    val dayKey: String,
    val speedKmh: Double,
    val inclinePct: Double,
    val avgBpm: Int,
    val durationMin: Int = 30
)

/** Rekomendacja prędkości i nachylenia na następną sesję na bieżni (sekcja 4 planu). */
data class TreadmillTarget(
    val speedKmh: Double,
    val inclinePct: Double,
    val expectedVo2MlKgMin: Double,
    val targetBpm: Int,
    val summary: String,
    val reason: String
)

/**
 * Równania metaboliczne ACSM (chód i bieg) oraz autopilot prędkości i nachylenia na bieżni (czysty Kotlin).
 * Pozwalają porównać np. marsz 5 km/h pod górę 8% z biegiem 9 km/h po płaskim i automatycznie dobrać nastawy
 * na kolejną sesję pod Strefę 2 z ostatnich sesji (zależność tętno ↔ koszt tlenowy VO₂).
 */
object TreadmillAcsm {
    const val WALK_RUN_TRANSITION_KMH = 6.5
    const val RESTING_VO2_ML_KG_MIN = 3.5
    private val PL = Locale.forLanguageTag("pl-PL")

    /**
     * Koszt tlenowy VO₂ (ml/kg/min) wg równań ACSM:
     * - Chód: VO₂ = 0,1·v + 1,8·v·G + 3,5
     * - Bieg: VO₂ = 0,2·v + 0,9·v·G + 3,5
     * gdzie v = prędkość w m/min (km/h × 1000 / 60), G = nachylenie jako ułamek dziesiętny (np. 8% → 0,08).
     */
    fun compute(
        speedKmh: Double,
        inclinePct: Double,
        weightKg: Double? = null,
        avgBpm: Int? = null,
        gait: TreadmillGait = TreadmillGait.AUTO
    ): AcsmResult {
        val vKmh = speedKmh.coerceIn(0.0, 25.0)
        val grade = (inclinePct / 100.0).coerceIn(0.0, 0.30)
        val vMPerMin = vKmh * 1000.0 / 60.0
        val run = when (gait) {
            TreadmillGait.RUN -> true
            TreadmillGait.WALK -> false
            TreadmillGait.AUTO -> vKmh > WALK_RUN_TRANSITION_KMH
        }
        val vo2 = if (vMPerMin <= 0.0) {
            RESTING_VO2_ML_KG_MIN
        } else if (run) {
            0.2 * vMPerMin + 0.9 * vMPerMin * grade + RESTING_VO2_ML_KG_MIN
        } else {
            0.1 * vMPerMin + 1.8 * vMPerMin * grade + RESTING_VO2_ML_KG_MIN
        }
        val mets = vo2 / RESTING_VO2_ML_KG_MIN
        val kcalPerMin = weightKg?.takeIf { it > 20.0 }?.let { (vo2 * it) / 200.0 }
        val vo2PerBeat = avgBpm?.takeIf { it in 40..230 }?.let { vo2 / it.toDouble() }
        return AcsmResult(
            vo2MlKgMin = round2(vo2),
            mets = round2(mets),
            usedRunningFormula = run,
            kcalPerMin = kcalPerMin?.let(::round2),
            vo2PerBeat = vo2PerBeat?.let { (it * 1000.0).roundToInt() / 1000.0 }
        )
    }

    /**
     * Wyznacza prędkość i nachylenie na następną sesję Strefy 2 na podstawie ostatnich sesji bieżni
     * (zależność tętno ↔ koszt O₂) z ograniczeniem kroku bezpieczeństwa (max ±15% kosztu O₂ na sesję).
     */
    fun recommendNext(
        recentLogs: List<TreadmillSessionLog>,
        zone2Target: IntRange,
        restingBpm: Int = 60
    ): TreadmillTarget? {
        // Nierealna strefa 2 (literówka w ustawieniach, odwrócony zakres): brak rekomendacji zamiast wyjątku w coerceIn (E3)
        if (zone2Target.first < 60 || zone2Target.last <= zone2Target.first || zone2Target.last > 230) return null
        val valid = recentLogs.filter { it.speedKmh > 0.5 && it.avgBpm in 50..220 }
        if (valid.isEmpty()) return null

        val last = valid.first()
        val targetMidBpm = (zone2Target.first + zone2Target.last) / 2
        val effectiveRest = restingBpm.coerceIn(35, maxOf(35, zone2Target.first - 15))

        // Estymacja kosztu O₂ (ponad spoczynkowe 3,5) na 1 bpm rezerwy tętna z ostatnich maks. 3 sesji
        val sampleLogs = valid.take(3)
        val ratios = sampleLogs.mapNotNull { log ->
            val hrAboveRest = (log.avgBpm - effectiveRest).toDouble()
            if (hrAboveRest < 10.0) return@mapNotNull null
            val netVo2 = (compute(log.speedKmh, log.inclinePct).vo2MlKgMin - RESTING_VO2_ML_KG_MIN).coerceAtLeast(1.0)
            netVo2 / hrAboveRest
        }
        if (ratios.isEmpty()) return null

        val avgNetVo2PerHr = ratios.average()
        val lastAcsm = compute(last.speedKmh, last.inclinePct)
        val rawDesiredVo2 = RESTING_VO2_ML_KG_MIN + avgNetVo2PerHr * (targetMidBpm - effectiveRest).coerceAtLeast(15)
        // Krok bezpieczeństwa: maks. ±15% zmiany kosztu O₂ względem ostatniej sesji
        val desiredVo2 = rawDesiredVo2.coerceIn(lastAcsm.vo2MlKgMin * 0.85, lastAcsm.vo2MlKgMin * 1.15)

        val preferInclineWalk = last.speedKmh <= WALK_RUN_TRANSITION_KMH && last.inclinePct >= 1.5
        val (recSpeed, recIncline) = solveSettings(last.speedKmh, last.inclinePct, desiredVo2, preferInclineWalk)
        val recVo2 = compute(recSpeed, recIncline).vo2MlKgMin

        val directionNote = when {
            last.avgBpm > zone2Target.last -> "Ostatnie śr. tętno (${last.avgBpm} bpm) było powyżej Strefy 2 (${zone2Target.first}–${zone2Target.last} bpm) — lekko obniżam obciążenie."
            last.avgBpm < zone2Target.first -> "Ostatnie śr. tętno (${last.avgBpm} bpm) było poniżej Strefy 2 — lekko podnoszę obciążenie, żeby trafić w ~${targetMidBpm} bpm."
            else -> "Ostatnia sesja (${last.avgBpm} bpm) trafiła w Strefę 2 — stabilny progres przy koszcie ${n1(recVo2)} ml/kg/min."
        }
        val summary = "Następna sesja: ${n1(recSpeed)} km/h · nachylenie ${n1(recIncline)}% (ok. ${n1(recVo2)} ml O₂/kg/min)"
        return TreadmillTarget(
            speedKmh = recSpeed,
            inclinePct = recIncline,
            expectedVo2MlKgMin = recVo2,
            targetBpm = targetMidBpm,
            summary = summary,
            reason = directionNote
        )
    }

    private fun solveSettings(
        baseSpeedKmh: Double,
        baseInclinePct: Double,
        targetVo2: Double,
        preferInclineWalk: Boolean
    ): Pair<Double, Double> {
        return if (preferInclineWalk) {
            // Marsz pod górę: trzymamy wygodną prędkość marszu, dobieramy nachylenie w kroku 0,5% (0..15%)
            val speed = roundStep(baseSpeedKmh.coerceIn(3.5, 6.2), 0.1)
            val vMPerMin = speed * 1000.0 / 60.0
            val rawGrade = ((targetVo2 - RESTING_VO2_ML_KG_MIN) - 0.1 * vMPerMin) / (1.8 * vMPerMin)
            val clampedIncline = roundStep((rawGrade * 100.0).coerceIn(0.0, 15.0), 0.5)
            // Jeśli nachylenie dobiło do granicy (0% lub 15%), skoryguj prędkość
            val achieved = compute(speed, clampedIncline, gait = TreadmillGait.WALK).vo2MlKgMin
            if (kotlin.math.abs(achieved - targetVo2) > 1.2) {
                val g = clampedIncline / 100.0
                val neededV = (targetVo2 - RESTING_VO2_ML_KG_MIN) / (0.1 + 1.8 * g)
                val adjustedSpeed = roundStep((neededV * 60.0 / 1000.0).coerceIn(3.0, 6.5), 0.1)
                adjustedSpeed to clampedIncline
            } else {
                speed to clampedIncline
            }
        } else {
            // Bieg lub płaski marsz: trzymamy obecne nachylenie, dobieramy prędkość w kroku 0,1 km/h
            val incline = roundStep(baseInclinePct.coerceIn(0.0, 12.0), 0.5)
            val g = incline / 100.0
            val run = baseSpeedKmh > WALK_RUN_TRANSITION_KMH
            val denom = if (run) (0.2 + 0.9 * g) else (0.1 + 1.8 * g)
            val neededV = ((targetVo2 - RESTING_VO2_ML_KG_MIN) / denom).coerceAtLeast(30.0)
            val rawSpeed = neededV * 60.0 / 1000.0
            val clampedSpeed = if (run) {
                roundStep(rawSpeed.coerceIn(6.6, 16.0), 0.1)
            } else {
                roundStep(rawSpeed.coerceIn(3.0, 6.5), 0.1)
            }
            clampedSpeed to incline
        }
    }

    /** Prosta serializacja ostatnich 10 sesji bieżni do SharedPreferences: `2026-12-09|5.5|8.0|132|35;...`. */
    fun encodeLogs(logs: List<TreadmillSessionLog>): String =
        logs.take(10).joinToString(";") { l ->
            String.format(Locale.US, "%s|%.1f|%.1f|%d|%d", l.dayKey, l.speedKmh, l.inclinePct, l.avgBpm, l.durationMin)
        }

    fun decodeLogs(raw: String?): List<TreadmillSessionLog> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split(';').mapNotNull { row ->
            val c = row.split('|')
            if (c.size < 4) return@mapNotNull null
            val day = c[0].trim()
            val speed = c[1].toDoubleOrNull()?.takeIf { it > 0.0 } ?: return@mapNotNull null
            val inc = c[2].toDoubleOrNull()?.takeIf { it >= 0.0 } ?: return@mapNotNull null
            val bpm = c[3].toIntOrNull()?.takeIf { it in 40..230 } ?: return@mapNotNull null
            val dur = c.getOrNull(4)?.toIntOrNull()?.takeIf { it > 0 } ?: 30
            TreadmillSessionLog(day, speed, inc, bpm, dur)
        }
    }

    private fun round2(v: Double) = (v * 100.0).roundToInt() / 100.0
    private fun roundStep(v: Double, step: Double) = (v / step).roundToInt() * step
    private fun n1(v: Double) = String.format(PL, "%.1f", v)
}

/** Czysta walidacja pól formularza bieżni — puste nachylenie = 0,0%, natomiast niepoprawny tekst (np. „6,,0”) zwraca null zamiast cichego 0,0%. */
object TreadmillInput {
    fun parseSpeed(text: String): Double? =
        text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }

    fun parseIncline(text: String): Double? =
        if (text.isBlank()) 0.0 else text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }
}
