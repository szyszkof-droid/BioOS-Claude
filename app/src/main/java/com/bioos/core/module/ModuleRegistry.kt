package com.bioos.core.module

import com.bioos.modules.body_eval.BodyEvalModule
import com.bioos.modules.cardio_gps.CardioGpsModule
import com.bioos.modules.checkin.CheckInModule
import com.bioos.modules.kitchen.KitchenLiveModule
import com.bioos.modules.nutrition.NutritionModule
import com.bioos.modules.strength.StrengthModule
import com.bioos.modules.today.TodayModule

object ModuleRegistry {
    /** Kolejność = kolejność zakładek; „Dziś” jest pierwsze (ekran startowy). */
    fun createModules(): List<BioModule> = listOf(
        TodayModule(),
        StrengthModule(),
        CardioGpsModule(),
        NutritionModule(),
        KitchenLiveModule(),
        BodyEvalModule(),
        CheckInModule()
    )
}
