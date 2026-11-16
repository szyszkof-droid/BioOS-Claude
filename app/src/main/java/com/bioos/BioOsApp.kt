package com.bioos

import android.app.Application
import com.bioos.core.bus.BioEventBus
import com.bioos.core.config.ConfigRepository
import com.bioos.data.db.BioDatabase
import com.bioos.data.db.DbBackup
import com.bioos.data.body.BodyRepository
import com.bioos.data.body.PhotoStorage
import com.bioos.data.body.RoomBodyDataSource
import com.bioos.data.checkin.CheckInService
import com.bioos.data.checkin.RoomCheckInDataSource
import com.bioos.data.nutrition.CalorieTargetService
import com.bioos.data.nutrition.RoomCalorieDataSource
import com.bioos.data.profile.ProfileRepository
import com.bioos.data.strength.RoomTrainingDataSource
import com.bioos.data.strength.TrainingService
import com.bioos.data.profile.RoomProfileDataSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.osmdroid.config.Configuration

class BioOsApp : Application() {
    lateinit var eventBus: BioEventBus
        private set
    lateinit var database: BioDatabase
        private set
    lateinit var configRepository: ConfigRepository
        private set
    lateinit var profileRepository: ProfileRepository
        private set

    lateinit var calorieTargets: CalorieTargetService
        private set

    lateinit var trainingService: TrainingService
        private set
    lateinit var bodyRepository: BodyRepository
        private set
    lateinit var checkInService: CheckInService
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        Configuration.getInstance().userAgentValue = packageName
        eventBus = BioEventBus()
        // Kopia JSON przed migracją schematu; wyjątek = nie migrujemy bez kopii.
        DbBackup.exportIfNeeded(this)
        database = BioDatabase.getInstance(this)
        configRepository = ConfigRepository(this)
        profileRepository = ProfileRepository(RoomProfileDataSource(database), appScope)
        calorieTargets = CalorieTargetService(
            source = RoomCalorieDataSource(database.bioDao()),
            profileRepo = profileRepository,
            overrideKcal = { configRepository.config.value.calorieAdjustmentKcal }
        )
        trainingService = TrainingService(RoomTrainingDataSource(database), profileRepository, appScope)
        bodyRepository = BodyRepository(RoomBodyDataSource(database.bioDao()), profileRepository, PhotoStorage(filesDir), appScope)
        checkInService = CheckInService(
            source = RoomCheckInDataSource(database.bioDao()),
            profileRepo = profileRepository, body = bodyRepository, training = trainingService, calories = calorieTargets,
            kcalOverride = { configRepository.config.value.calorieAdjustmentKcal },
            // jedno źródło: to samo nadpisanie naddatku/deficytu czyta silnik kalorii (CalorieTargetService) i ekran Ustawienia
            setKcalOverride = { configRepository.updateConfig(configRepository.config.value.copy(calorieAdjustmentKcal = it)) },
            scope = appScope
        )
    }
}