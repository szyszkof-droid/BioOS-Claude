package com.bioos.data.nutrition

import com.bioos.data.db.IncompleteIntakeEntity
import com.bioos.data.db.NutritionLogEntity
import java.security.MessageDigest
import java.util.Base64

/** A change detector for the closed intake window. No meal descriptions in report storage. */
data class IntakeEvidence(val fingerprint: String, val duplicateDays: List<String>) {
    fun warning(): String? = duplicateDays.takeIf { it.isNotEmpty() }?.let {
        "Możliwe powielone pozycje w dzienniku (${it.joinToString()}). Sprawdź ilości przed zmianą celu. Wliczono wszystkie wpisy."
    }

    companion object {
        internal fun capture(
            start: String, end: String, logs: List<NutritionLogEntity>, marks: List<IncompleteIntakeEntity>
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
            return IntakeEvidence(Base64.getEncoder().encodeToString(digest.digest()), duplicates.toList())
        }
    }
}
