package com.bioos.data.micro

import com.bioos.data.db.BioDao
import com.bioos.data.db.NutritionLogEntity
import com.bioos.domain.micro.LoggedMicros
import com.bioos.domain.micro.LowFlag
import com.bioos.domain.micro.LowIntakeParams
import com.bioos.domain.micro.Micro
import com.bioos.domain.micro.MicroCodec
import com.bioos.domain.micro.MicroReport
import com.bioos.domain.nutrition.DayKeys
import com.bioos.domain.nutrition.MicroNormTable
import com.bioos.domain.profile.Sex

/** Wpis dziennika (Room) → mikro w postaci domenowej. Jedyne miejsce, które czyta kolumny mikro z `nutrition_logs`. */
object LogMicroMapper {
    fun toLogged(e: NutritionLogEntity) = LoggedMicros(
        legacy = mapOf(
            Micro.FIBER to e.fiberG.toDouble(), Micro.SODIUM to e.sodiumMg.toDouble(), Micro.POTASSIUM to e.potassiumMg.toDouble(),
            Micro.MAGNESIUM to e.magnesiumMg.toDouble(), Micro.ZINC to e.zincMg.toDouble(), Micro.SELENIUM to e.seleniumMcg.toDouble(),
            Micro.VITAMIN_D to e.vitaminDIu.toDouble(), Micro.OMEGA3 to e.omega3Mg.toDouble()
        ),
        extra = MicroCodec.decodeValues(e.microExtra),
        missing = MicroCodec.decodeSet(e.microMissing),
        ai = MicroCodec.decodeSet(e.microAi),
        legacyIncomplete = e.microIncomplete,
        estimateSource = e.estimateSource
    )

    /** Flagi „nisko od N dni” z ostatnich N pełnych dni (bez dzisiejszego), liczone z dziennika. */
    suspend fun lowFlags(dao: BioDao, todayKey: String, norms: MicroNormTable, sex: Sex?, ageYears: Int, params: LowIntakeParams = LowIntakeParams()): Map<Micro, LowFlag> {
        val from = DayKeys.plusDays(todayKey, -params.days.toLong()); val to = DayKeys.plusDays(todayKey, -1)
        val byDay = dao.getNutritionBetween(from, to).groupBy { it.dayKey }
        val days = (1..params.days).map { n -> byDay[DayKeys.plusDays(todayKey, -n.toLong())].orEmpty().map(::toLogged) }
        return MicroReport.lowFlags(days, norms, sex, ageYears, params)
    }
}
