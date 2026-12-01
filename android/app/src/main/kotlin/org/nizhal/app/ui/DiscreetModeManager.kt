package org.nizhal.app.ui

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import org.nizhal.app.data.SettingsStore

/**
 * Flips which launcher identity is visible: the real app name/icon, or
 * the neutral "Device utility" alias (product rule: discreet mode with a
 * neutral name/icon option). Both components point at the same
 * MainActivity -- only which one Android shows in the launcher/app list
 * changes. This takes effect the next time the launcher refreshes its
 * icon cache, which on stock Android is immediate but can lag on some
 * OEM launchers -- the settings screen explains that.
 */
object DiscreetModeManager {
    private const val DEFAULT_ALIAS = "org.nizhal.app.ui.DefaultLauncherAlias"
    private const val DISCREET_ALIAS = "org.nizhal.app.ui.DiscreetLauncherAlias"

    fun apply(context: Context, settings: SettingsStore) {
        val pm = context.packageManager
        val discreet = settings.discreetModeEnabled
        pm.setComponentEnabledSetting(
            ComponentName(context, DEFAULT_ALIAS),
            if (discreet) PackageManager.COMPONENT_ENABLED_STATE_DISABLED else PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            PackageManager.DONT_KILL_APP,
        )
        pm.setComponentEnabledSetting(
            ComponentName(context, DISCREET_ALIAS),
            if (discreet) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP,
        )
    }
}
