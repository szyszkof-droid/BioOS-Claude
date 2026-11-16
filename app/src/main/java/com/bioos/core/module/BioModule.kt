package com.bioos.core.module

import androidx.compose.runtime.Composable
import com.bioos.core.bus.BioEventBus
import com.bioos.core.config.ConfigRepository
import com.bioos.data.db.BioDao
import com.bioos.data.nutrition.CalorieTargetService
import com.bioos.data.profile.ProfileRepository

interface BioModule {
    val id: String
    val title: String

    fun bind(
        bus: BioEventBus,
        dao: BioDao,
        configRepo: ConfigRepository,
        profileRepo: ProfileRepository,
        calorieTargets: CalorieTargetService
    )

    @Composable
    fun RenderScreen()
}