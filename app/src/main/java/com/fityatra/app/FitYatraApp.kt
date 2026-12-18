package com.fityatra.app

import android.app.Application
import com.fityatra.app.ai.ApiKeyStore
import com.fityatra.app.ai.CoachService
import com.fityatra.app.data.AppRepository
import com.fityatra.app.data.AssetExerciseLibrary
import com.fityatra.app.data.BackupManager
import com.fityatra.app.data.FitYatraDatabase
import com.fityatra.app.health.HealthConnectManager
import com.fityatra.app.health.ReadinessService
import com.fityatra.app.health.ReadinessWorker

/** Holds app-wide singletons (simple manual dependency injection). */
class AppContainer(app: Application) {
    val database = FitYatraDatabase.getDatabase(app)
    val repository = AppRepository(database, AssetExerciseLibrary(app))
    val apiKeys = ApiKeyStore(app)
    val coach = CoachService(repository, apiKeys)
    val backup = BackupManager(database)
    val health = HealthConnectManager(app)
    val readiness = ReadinessService(repository, health, coach)
    val recordingsDir = java.io.File(app.filesDir, "form_recordings").apply { mkdirs() }
    val snapshots = com.fityatra.app.pose.FormSnapshotStore(java.io.File(app.filesDir, "form_snapshots").apply { mkdirs() })
    /** Aesthetic mode photos: encrypted, on-device only. */
    val physique = com.fityatra.app.physique.PhysiqueStore(app)
}

class FitYatraApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        ReadinessWorker.schedule(this)
    }
}
