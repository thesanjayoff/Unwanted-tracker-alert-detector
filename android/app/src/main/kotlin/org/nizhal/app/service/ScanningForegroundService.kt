package org.nizhal.app.service

import android.annotation.SuppressLint
import android.app.Service
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.ParcelUuid
import androidx.core.app.ServiceCompat
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.nizhal.app.NizhalApplication
import org.nizhal.app.data.toRawAdvertisement
import org.nizhal.app.permissions.PermissionsHelper
import org.nizhal.app.data.LocationTracker
import org.nizhal.detection.AlertLevel

/**
 * The always-on (while enabled) foreground service that does the actual
 * passive BLE scanning, as required by Android for any background BLE
 * scan: a persistent, user-visible notification (see
 * [NotificationHelper]), requested only with the permissions it actually
 * needs, and degrading gracefully when Bluetooth or location is off
 * rather than crashing.
 *
 * Scan strategy (product rule: respect Android's BLE scan limits, use
 * scan filters where possible, batch results):
 *   - ONE long-running scan session stays active for as long as the
 *     service runs, instead of repeated start/stop cycles, which is what
 *     actually trips the platform's scan-start throttling.
 *   - Hardware [ScanFilter]s are applied for the families whose company
 *     ID / service UUID we know (Apple, Samsung, Google Find Hub
 *     Network, generic DULT), which lets the BLE radio itself discard
 *     non-matching adverts before they ever reach app code -- the
 *     biggest lever Android gives apps for scan battery cost. Manual
 *     sweep mode (triggered from the UI, not here) additionally scans
 *     unfiltered for a short, bounded time, since it also wants to catch
 *     name-based heuristics like the Tile placeholder.
 *   - [ScanSettings.setReportDelay] batches results instead of waking
 *     app code for every single advertisement.
 */
class ScanningForegroundService : Service() {
    private var scanner: BluetoothLeScanner? = null
    private lateinit var locationTracker: LocationTracker
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var assessJob: Job? = null
    private val lastNotifiedLevel = mutableMapOf<String, AlertLevel>()
    private val lastNotifiedAt = mutableMapOf<String, Double>()
    private val notificationIdFor = mutableMapOf<String, Int>()
    private var nextNotificationId = NOTIFICATION_ID_BASE

    private val app get() = application as NizhalApplication

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            handleResult(result)
        }

        override fun onBatchScanResults(results: MutableList<ScanResult>) {
            results.forEach { handleResult(it) }
        }

        override fun onScanFailed(errorCode: Int) {
            // Degrade gracefully: keep the service alive (the persistent
            // notification already says scanning is active) and simply
            // retry on the next settings-driven restart rather than crash.
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        locationTracker = LocationTracker(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = NotificationHelper.scanningNotification(this, app.settings, "Starting...")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this, NOTIFICATION_ID_SCANNING, notification,
                android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION or
                    android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
            )
        } else {
            startForeground(NOTIFICATION_ID_SCANNING, notification)
        }

        app.settings.scanningEnabled = true
        startScanningIfPossible()
        startPeriodicAssessment()
        return START_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun startScanningIfPossible() {
        if (!PermissionsHelper.canScanAtAll(this)) return

        if (PermissionsHelper.foregroundLocationGranted(this)) {
            locationTracker.start(minIntervalMs = LOCATION_UPDATE_INTERVAL_MS, minDistanceM = 25f)
        }

        val adapter = (getSystemService(BLUETOOTH_SERVICE) as BluetoothManager).adapter
        scanner = adapter?.bluetoothLeScanner ?: return

        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_POWER)
            .setReportDelay(BATCH_REPORT_DELAY_MS)
            .build()

        runCatching { scanner?.startScan(buildFilteredScanFilters(), settings, scanCallback) }
    }

    private fun handleResult(result: ScanResult) {
        val raw = result.toRawAdvertisement(System.currentTimeMillis() / 1000.0)
        val location = locationTracker.currentLocation()
        val motion = locationTracker.currentMotionState()
        serviceScope.launch {
            app.repository.ingest(raw, location, motion)
        }
    }

    private fun startPeriodicAssessment() {
        if (assessJob?.isActive == true) return
        assessJob = serviceScope.launch {
            while (true) {
                runCatching { runAssessmentCycle() }
                delay(ASSESSMENT_INTERVAL_MS)
            }
        }
    }

    private suspend fun runAssessmentCycle() {
        val results = app.repository.assessAll(app.settings.sensitivity)
        val now = System.currentTimeMillis() / 1000.0
        for (result in results) {
            if (result.alertLevel == AlertLevel.NONE) continue

            val previousLevel = lastNotifiedLevel[result.identityKey]
            val escalated = previousLevel == null || levelRank(result.alertLevel) > levelRank(previousLevel)
            val repeatDue = result.alertLevel == AlertLevel.URGENT &&
                (lastNotifiedAt[result.identityKey] ?: 0.0) < now - URGENT_REPEAT_INTERVAL_S

            if (escalated || repeatDue) {
                postAlertNotification(result.identityKey, result.alertLevel, result.explanation.firstOrNull() ?: "")
                lastNotifiedLevel[result.identityKey] = result.alertLevel
                lastNotifiedAt[result.identityKey] = now
            }
        }
    }

    private fun postAlertNotification(identityKey: String, level: AlertLevel, explanation: String) {
        val manager = getSystemService(NOTIFICATION_SERVICE) as android.app.NotificationManager
        val id = notificationIdFor.getOrPut(identityKey) { nextNotificationId++ }
        val (notifId, notification) = NotificationHelper.alertNotification(
            this, app.settings, level, identitySummaryFor(identityKey), explanation, id,
        )
        manager.notify(notifId, notification)
    }

    private fun identitySummaryFor(identityKey: String): String = identityKey.substringBefore(":")

    private fun levelRank(level: AlertLevel): Int = when (level) {
        AlertLevel.NONE -> 0
        AlertLevel.NOTE -> 1
        AlertLevel.WARNING -> 2
        AlertLevel.URGENT -> 3
    }

    private fun buildFilteredScanFilters(): List<ScanFilter> {
        fun shortUuid(value: Int): ParcelUuid =
            ParcelUuid(UUID.fromString(String.format("%08x-0000-1000-8000-00805f9b34fb", value)))

        return listOf(
            ScanFilter.Builder().setManufacturerData(0x004C, byteArrayOf()).build(), // Apple
            ScanFilter.Builder().setManufacturerData(0x0075, byteArrayOf()).build(), // Samsung
            ScanFilter.Builder().setServiceUuid(shortUuid(0xFEAA)).build(), // Google Find Hub Network
            ScanFilter.Builder().setServiceUuid(shortUuid(0xFCB2)).build(), // Generic DULT
        )
    }

    @SuppressLint("MissingPermission")
    override fun onDestroy() {
        runCatching { scanner?.stopScan(scanCallback) }
        locationTracker.stop()
        serviceScope.cancel()
        app.settings.scanningEnabled = false
        super.onDestroy()
    }

    companion object {
        private const val NOTIFICATION_ID_SCANNING = 1
        private const val NOTIFICATION_ID_BASE = 1000
        private const val BATCH_REPORT_DELAY_MS = 10_000L
        private const val LOCATION_UPDATE_INTERVAL_MS = 2 * 60_000L
        private const val ASSESSMENT_INTERVAL_MS = 2 * 60_000L
        private const val URGENT_REPEAT_INTERVAL_S = 15 * 60.0
    }
}
