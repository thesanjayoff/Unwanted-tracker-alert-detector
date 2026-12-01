package org.nizhal.app.data

import android.content.Context
import androidx.core.content.edit

/**
 * Small, unencrypted settings (sensitivity, discreet mode, scan mode,
 * retention days, whether scanning should auto-resume after reboot).
 * None of these values are sightings/location data, so plain
 * SharedPreferences is an acceptable, simple choice here -- the actual
 * sensitive data (sightings, zones) lives in the encrypted Room database.
 */
class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("nizhal_settings", Context.MODE_PRIVATE)

    var sensitivity: String
        get() = prefs.getString(KEY_SENSITIVITY, "balanced") ?: "balanced"
        set(value) = prefs.edit { putString(KEY_SENSITIVITY, value) }

    var retentionDays: Int
        get() = prefs.getInt(KEY_RETENTION_DAYS, 7)
        set(value) = prefs.edit { putInt(KEY_RETENTION_DAYS, value) }

    var discreetModeEnabled: Boolean
        get() = prefs.getBoolean(KEY_DISCREET_MODE, false)
        set(value) = prefs.edit { putBoolean(KEY_DISCREET_MODE, value) }

    /** Whether the user has turned scanning on; used so BootRestartReceiver
     * knows whether to restart the foreground service after a reboot. */
    var scanningEnabled: Boolean
        get() = prefs.getBoolean(KEY_SCANNING_ENABLED, false)
        set(value) = prefs.edit { putBoolean(KEY_SCANNING_ENABLED, value) }

    var debugModeEnabled: Boolean
        get() = prefs.getBoolean(KEY_DEBUG_MODE, false)
        set(value) = prefs.edit { putBoolean(KEY_DEBUG_MODE, value) }

    /** Debug mode auto-expires (product rule: "off by default ... with
     * auto-expiry"); epoch seconds, or 0 if not set. */
    var debugModeExpiresAt: Double
        get() = prefs.getFloat(KEY_DEBUG_MODE_EXPIRES, 0f).toDouble()
        set(value) = prefs.edit { putFloat(KEY_DEBUG_MODE_EXPIRES, value.toFloat()) }

    var onboardingComplete: Boolean
        get() = prefs.getBoolean(KEY_ONBOARDING_COMPLETE, false)
        set(value) = prefs.edit { putBoolean(KEY_ONBOARDING_COMPLETE, value) }

    var appLockEnabled: Boolean
        get() = prefs.getBoolean(KEY_APP_LOCK, false)
        set(value) = prefs.edit { putBoolean(KEY_APP_LOCK, value) }

    companion object {
        private const val KEY_SENSITIVITY = "sensitivity"
        private const val KEY_RETENTION_DAYS = "retention_days"
        private const val KEY_DISCREET_MODE = "discreet_mode"
        private const val KEY_SCANNING_ENABLED = "scanning_enabled"
        private const val KEY_DEBUG_MODE = "debug_mode"
        private const val KEY_DEBUG_MODE_EXPIRES = "debug_mode_expires"
        private const val KEY_ONBOARDING_COMPLETE = "onboarding_complete"
        private const val KEY_APP_LOCK = "app_lock_enabled"
    }
}
