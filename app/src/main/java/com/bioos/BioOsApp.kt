package com.bioos

import android.app.Application
import com.bioos.core.bus.BioEventBus
import com.bioos.core.config.ConfigRepository
import com.bioos.data.db.BioDatabase
import com.bioos.data.db.DbBackup
import org.osmdroid.config.Configuration

class BioOsApp : Application() {
    lateinit var eventBus: BioEventBus
        private set
    lateinit var database: BioDatabase
        private set
    lateinit var configRepository: ConfigRepository
        private set

    override fun onCreate() {
        super.onCreate()
        Configuration.getInstance().userAgentValue = packageName
        eventBus = BioEventBus()
        // Kopia JSON przed migracją schematu; wyjątek = nie migrujemy bez kopii.
        DbBackup.exportIfNeeded(this)
        database = BioDatabase.getInstance(this)
        configRepository = ConfigRepository(this)
    }
}