package com.fityatra.app

import android.app.Application
import com.fityatra.app.ai.ApiKeyStore
import com.fityatra.app.ai.CoachService
import com.fityatra.app.data.AppRepository
import com.fityatra.app.data.BackupManager
import com.fityatra.app.data.FitYatraDatabase

/** Holds app-wide singletons (simple manual dependency injection). */
class AppContainer(app: Application) {
    val database = FitYatraDatabase.getDatabase(app)
    val repository = AppRepository(database)
    val apiKeys = ApiKeyStore(app)
    val coach = CoachService(repository, apiKeys)
    val backup = BackupManager(database)
    val recordingsDir = java.io.File(app.filesDir, "form_recordings").apply { mkdirs() }
    val snapshots = com.fityatra.app.pose.FormSnapshotStore(java.io.File(app.filesDir, "form_snapshots").apply { mkdirs() })
}

class FitYatraApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
