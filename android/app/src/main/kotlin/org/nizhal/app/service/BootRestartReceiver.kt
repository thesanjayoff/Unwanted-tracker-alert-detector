package org.nizhal.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import org.nizhal.app.NizhalApplication

/**
 * Resumes scanning after a reboot, if the user had it enabled (product
 * evaluation plan explicitly calls out "phone reboot" as a robustness
 * scenario to test).
 */
class BootRestartReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val app = context.applicationContext as NizhalApplication
        if (app.settings.scanningEnabled) {
            ContextCompat.startForegroundService(context, Intent(context, ScanningForegroundService::class.java))
        }
    }
}
