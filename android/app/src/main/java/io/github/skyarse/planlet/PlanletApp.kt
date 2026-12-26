package io.github.skyarse.planlet

import android.app.Application
import io.github.skyarse.planlet.data.AppPreferences
import io.github.skyarse.planlet.data.CredentialStore
import io.github.skyarse.planlet.data.PlanletDatabase
import io.github.skyarse.planlet.notifications.ReminderScheduler
import io.github.skyarse.planlet.sync.SyncRepository
import io.github.skyarse.planlet.sync.SyncWorker
import io.github.skyarse.planlet.util.SoundPlayer

class PlanletApp : Application() {
    lateinit var database: PlanletDatabase
        private set
    lateinit var preferences: AppPreferences
        private set
    lateinit var credentialStore: CredentialStore
        private set
    lateinit var reminderScheduler: ReminderScheduler
        private set
    lateinit var soundPlayer: SoundPlayer
        private set
    lateinit var repository: SyncRepository
        private set

    override fun onCreate() {
        super.onCreate()
        database = PlanletDatabase.get(this)
        preferences = AppPreferences(this)
        credentialStore = CredentialStore(this)
        reminderScheduler = ReminderScheduler(this, preferences)
        reminderScheduler.ensureChannel()
        soundPlayer = SoundPlayer(this)
        repository = SyncRepository(this, database.dao(), credentialStore, reminderScheduler, preferences)
        SyncWorker.schedulePeriodicSync(this, preferences.settings.value.syncIntervalMinutes)
    }
}
