package com.bioos.core.module

import com.bioos.modules.body_eval.BodyEvalModule
import com.bioos.modules.cardio_gps.CardioGpsModule
import com.bioos.modules.checkin.CheckInModule
import com.bioos.modules.nutrition.NutritionModule
import com.bioos.modules.strength.StrengthModule

object ModuleRegistry {
    fun createModules(): List<BioModule> = listOf(
        StrengthModule(),
        CardioGpsModule(),
        NutritionModule(),
        BodyEvalModule(),
        CheckInModule()
    )
}