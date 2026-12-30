package com.bioos.data.nutrition

import com.bioos.data.db.IncompleteIntakeEntity
import com.bioos.data.db.NutritionLogEntity
import com.bioos.data.body.BodyMapper
import com.bioos.data.db.BodyMeasurementRowEntity
import com.bioos.data.db.WeightEntryEntity
import com.bioos.domain.body.BodyMeasurement
import com.bioos.domain.nutrition.WeightEntry
import java.security.MessageDigest
import java.util.Base64

/** One Room snapshot. Reports persist the digest, never the source measurements or meal text. */
data class IntakeEvidence(
    val fingerprint: String,
    val duplicateDays: List<String>,
    val weights: List<WeightEntry>? = null,
    val measurements: List<BodyMeasurement>? = null
) {
    fun warning(): String? = duplicateDays.takeIf { it.isNotEmpty() }?.let {
        "Możliwe powielone pozycje w dzienniku (${it.joinToString()}). Sprawdź ilości przed zmianą celu. Wliczono wszystkie wpisy."
    }

    companion object {
        internal fun capture(
            start: String, end: String, logs: List<NutritionLogEntity>, marks: List<IncompleteIntakeEntity>,
            weights: List<WeightEntryEntity>? = null, measurements: List<BodyMeasurementRowEntity>? = null
        ): IntakeEvidence {
            val digest = MessageDigest.getInstance("SHA-256")
            fun field(value: Any?) {
                val data = value.toString().toByteArray(Charsets.UTF_8)
                digest.update("${data.size}:".toByteArray(Charsets.US_ASCII))
                digest.update(data)
            }
            field(start)
            field(end)
            val omitted = marks.mapTo(sortedSetOf()) { it.dayKey }
            for (day in omitted) field(day)
            val duplicates = sortedSetOf<String>()
            val known = HashSet<List<Any?>>()
            for (row in logs.sortedBy { it.id }) {
                if (row.dayKey in omitted) continue
                val meal = listOf(row.dayKey, row.mealType, row.mealDescription.trim().lowercase(),
                    row.calories, row.proteinG, row.fatG, row.carbsG)
                if (row.calories > 0 && !known.add(meal)) duplicates.add(row.dayKey)
                field(row.id)
                meal.forEach(::field)
                field(row.estimateSource)
                field(row.estimateConfirmed)
                field(row.ingredientsJson)
            }
            // Equal timestamps and counts do not imply equal readings after editing a day.
            field("weights")
            val mass = weights?.map {
                field(it.dayKey)
                field(it.weightKg)
                WeightEntry(it.dayKey, it.weightKg)
            }
            field("measurements")
            val body = measurements?.map { row ->
                val m = BodyMapper.toDomain(row)
                field(m.dayKey)
                m.readings.toSortedMap().forEach { (site, value) ->
                    field(site.name)
                    field(value.a)
                    field(value.b)
                }
                m
            }
            return IntakeEvidence(Base64.getEncoder().encodeToString(digest.digest()), duplicates.toList(), mass, body)
        }
    }
}
