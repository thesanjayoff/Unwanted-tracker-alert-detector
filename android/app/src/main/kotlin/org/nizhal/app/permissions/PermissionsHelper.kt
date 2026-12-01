package org.nizhal.app.permissions

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * Centralizes the permission/radio checks the rest of the app needs, so
 * the onboarding UI, the foreground service, and manual sweep mode all
 * agree on what "ready to scan" means. Actual permission *requests*
 * (with rationale screens) live in the UI layer; this object only
 * answers "is X currently true".
 */
object PermissionsHelper {
    fun bleScanPermissionGranted(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            granted(context, "android.permission.BLUETOOTH_SCAN")
        } else {
            true // legacy BLUETOOTH/BLUETOOTH_ADMIN are install-time normal permissions
        }

    fun bleConnectPermissionGranted(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            granted(context, "android.permission.BLUETOOTH_CONNECT")
        } else {
            true
        }

    fun foregroundLocationGranted(context: Context): Boolean =
        granted(context, "android.permission.ACCESS_FINE_LOCATION") ||
            granted(context, "android.permission.ACCESS_COARSE_LOCATION")

    fun backgroundLocationGranted(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            granted(context, "android.permission.ACCESS_BACKGROUND_LOCATION")
        } else {
            true // pre-Q: foreground grant covers background use too
        }

    fun notificationsPermissionGranted(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            granted(context, "android.permission.POST_NOTIFICATIONS")
        } else {
            true
        }

    fun bluetoothEnabled(context: Context): Boolean {
        val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter: BluetoothAdapter? = manager?.adapter
        return adapter?.isEnabled == true
    }

    fun locationServicesEnabled(context: Context): Boolean {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        return runCatching {
            lm.isProviderEnabled(LocationManager.GPS_PROVIDER) || lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        }.getOrDefault(false)
    }

    /** Scanning can start in a reduced mode (no location attached to
     * sightings) without location permission -- this is the minimum
     * needed to scan at all. */
    fun canScanAtAll(context: Context): Boolean = bleScanPermissionGranted(context) && bluetoothEnabled(context)

    /** Everything the product spec asks for: scanning, play-sound (needs
     * CONNECT), and location-tagged sightings, in the background. */
    fun fullyReady(context: Context): Boolean =
        bleScanPermissionGranted(context) &&
            bleConnectPermissionGranted(context) &&
            foregroundLocationGranted(context) &&
            backgroundLocationGranted(context) &&
            notificationsPermissionGranted(context) &&
            bluetoothEnabled(context)

    private fun granted(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
}
