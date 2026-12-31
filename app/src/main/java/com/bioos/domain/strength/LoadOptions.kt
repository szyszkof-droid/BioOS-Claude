package com.bioos.domain.strength

import kotlin.math.abs
import kotlin.math.roundToInt

enum class LoadUnit(val label: String) { TOTAL("łącznie"), PER_HAND("na rękę") }

/**
 * Kilograms as entered, without implicit per-hand conversions. Empty choices on a named
 * station mean it still needs calibration. Null equipment retains the catalog convention.
 */
data class LoadOptions(
    val key: String,
    val unit: LoadUnit,
    val weights: List<Float>,
    val stepKg: Float? = null
) {
    val identity get() = "$key/${unit.name}"
    val levels = weights.distinct().sorted()
    init {
        require(key.isNotBlank() && key.length <= 60 && '/' !in key && key.none { it.isISOControl() })
        require(weights.size <= 5000 && weights.all(::validLoad))
        require(stepKg == null || validLoad(stepKg))
    }

    /** The closest available reduction. A zero load is a separate user decision. */
    fun lower(current: Float, target: Float): Float? =
        levels.asSequence().filter { it < current }.minByOrNull { abs(it - target) }

    fun increase(current: Float, nominal: Float, double: Boolean): Float? {
        if (current !in levels || !validLoad(nominal)) return null
        val first = levels.firstOrNull { it > current } ?: return null
        val step = stepKg ?: nominal
        // Do not jump a missing interval or a disproportionate gap on a small isolation.
        val next = addStep(current, step) ?: return null
        // Match the decimal arithmetic of addStep. Subtracting floats can reject exactly 20%.
        val limit = current.toString().toBigDecimal() * "1.2".toBigDecimal()
        if (first > next || first.toString().toBigDecimal() > limit) return null
        if (double && first == next) {
            val second = addStep(first, step)
            if (second != null && second in levels && second.toString().toBigDecimal() <= limit) return second
        }
        return first
    }

    companion object {
        internal fun validLoad(v: Float) = v.isFinite() && v > 0f && v <= SetEntry.MAX_WEIGHT_KG
        internal fun addStep(v: Float, step: Float): Float? {
            if (!validLoad(step) || !v.isFinite() || v < 0f) return null
            return (v.toString().toBigDecimal() + step.toString().toBigDecimal()).toFloat()
                .takeIf { validLoad(it) && it > v }
        }

        /** Each plate is counted once. Only complete pairs can be loaded on the bar. */
        fun barbell(key: String, bar: Float, plates: List<Float>): LoadOptions {
            require(validLoad(bar) && plates.size <= 200 && plates.all(::validLoad))
            val sums = mutableSetOf(bar)
            plates.groupingBy { it }.eachCount().forEach { (plate, count) ->
                repeat(count / 2) {
                    val more = sums.mapNotNull { addStep(it, 2 * plate) }
                    sums.addAll(more)
                    require(sums.size <= 5000)
                }
            }
            return LoadOptions(key, LoadUnit.TOTAL, sums.sorted())
        }

        fun ladder(key: String, unit: LoadUnit, min: Float, step: Float, max: Float): LoadOptions {
            require(validLoad(min) && validLoad(max) && validLoad(step) && min <= max)
            val levels = mutableListOf(min)
            while (levels.last() < max) {
                val n = addStep(levels.last(), step) ?: break
                if (n > max) break
                require(levels.size < 5000)
                levels.add(n)
            }
            return LoadOptions(key, unit, levels, step)
        }

        internal fun reduce(current: Float, target: Float, equipment: LoadOptions?): Float? {
            if (!validLoad(current) || !target.isFinite()) return null
            val candidate = if (equipment == null) target else equipment.lower(current, target)
            return candidate?.takeIf { validLoad(it) && it < current }
        }

        fun lighter(current: Float, factor: Float, equipment: LoadOptions?): Float? {
            if (!validLoad(current) || factor !in 0f..1f || !factor.isFinite()) return null
            return reduce(current, (current * factor * 2f).roundToInt() / 2f, equipment)
        }
    }
}
