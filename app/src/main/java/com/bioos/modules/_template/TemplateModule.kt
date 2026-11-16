package com.bioos.modules._template

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.bioos.core.bus.BioEventBus
import com.bioos.core.config.ConfigRepository
import com.bioos.core.module.BioModule
import com.bioos.core.module.ModuleDeps
import com.bioos.data.db.BioDao
import com.bioos.data.nutrition.CalorieTargetService
import com.bioos.data.profile.ProfileRepository
import com.bioos.data.strength.TrainingService

class TemplateModule : BioModule {
    override val id = "template_example"
    override val title = "Szablon"

    private lateinit var bus: BioEventBus
    private lateinit var dao: BioDao
    private lateinit var configRepo: ConfigRepository

    override fun bind(deps: ModuleDeps) = attach(deps.bus, deps.dao, deps.configRepo, deps.profileRepo, deps.calorieTargets, deps.trainingService)

    private fun attach(bus: BioEventBus, dao: BioDao, configRepo: ConfigRepository, profileRepo: ProfileRepository, calorieTargets: CalorieTargetService, trainingService: TrainingService) {
        this.bus = bus
        this.dao = dao
        this.configRepo = configRepo
    }

    @Composable
    override fun RenderScreen() {
        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
            Text("Szablon nowego modułu", style = MaterialTheme.typography.titleLarge)
            Text("Skopiuj ten pakiet i zarejestruj go w ModuleRegistry.")
        }
    }
}