package com.bioos.core.module

import androidx.compose.runtime.Composable
import com.bioos.core.bus.BioEventBus
import com.bioos.core.config.ConfigRepository
import com.bioos.data.body.BodyRepository
import com.bioos.data.checkin.CheckInService
import com.bioos.data.db.BioDao
import com.bioos.data.nutrition.CalorieTargetService
import com.bioos.data.profile.ProfileRepository
import com.bioos.data.strength.TrainingService

/** Wszystkie usługi aplikacji dostępne dla modułów (jeden obiekt zamiast rosnącej listy parametrów `bind`). */
class ModuleDeps(
    val bus: BioEventBus,
    val dao: BioDao,
    val configRepo: ConfigRepository,
    val profileRepo: ProfileRepository,
    val calorieTargets: CalorieTargetService,
    val trainingService: TrainingService,
    val bodyRepository: BodyRepository,
    val checkIn: CheckInService
)

interface BioModule {
    val id: String
    val title: String

    fun bind(deps: ModuleDeps)

    @Composable
    fun RenderScreen()
}
