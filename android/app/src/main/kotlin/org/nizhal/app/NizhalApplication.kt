package org.nizhal.app

import android.app.Application
import org.nizhal.app.data.SettingsStore
import org.nizhal.app.data.TrackerRepository
import org.nizhal.app.service.NotificationHelper
import org.nizhal.detection.IdentityLinker

/**
 * Process-wide singletons: one [IdentityLinker] (in-memory rotation-link
 * state) and one [TrackerRepository] built on top of it, so the
 * foreground service and the UI always see the same linking state and
 * the same encrypted database connection.
 */
class NizhalApplication : Application() {
    lateinit var settings: SettingsStore
    lateinit var repository: TrackerRepository
    private lateinit var linker: IdentityLinker

    override fun onCreate() {
        super.onCreate()
        settings = SettingsStore(this)
        linker = IdentityLinker()
        repository = TrackerRepository(this, linker)
        NotificationHelper.createChannels(this)
    }
}
