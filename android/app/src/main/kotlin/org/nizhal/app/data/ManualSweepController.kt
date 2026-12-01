package org.nizhal.app.data

import android.annotation.SuppressLint
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import java.util.UUID
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withTimeout
import org.nizhal.bleparsers.TrackerFamily
import org.nizhal.bleparsers.parsers.ParserRegistry
import org.nizhal.detection.IdentityLinker

/**
 * Live "warmer/colder" manual sweep: a short, user-initiated, UNFILTERED,
 * high-duty-cycle scan (product rule: low power by default, low latency
 * only for a manual sweep the user explicitly started). Unlike the
 * background service, this also tries name-based heuristics (e.g. the
 * Tile placeholder), since catching those is the whole point of letting
 * the user run a focused, short, battery-costly scan.
 *
 * The raw BLE address a sighting came from is kept only in memory, only
 * for the duration of the sweep, and only so "play sound" has something
 * to connect to -- it is never written to the database (product rule:
 * never log more than needed).
 */
class ManualSweepController(private val context: Context, private val linker: IdentityLinker, private val repository: TrackerRepository) {
    data class Proximity(val identityKey: String, val rssi: Int, val smoothedRssi: Double)

    private var scanner: android.bluetooth.le.BluetoothLeScanner? = null
    private var scanCallback: ScanCallback? = null
    private val smoothed = mutableMapOf<String, Double>()
    private val lastKnownAddress = mutableMapOf<String, String>()

    private val _targetProximity = MutableStateFlow<Proximity?>(null)
    val targetProximity: StateFlow<Proximity?> = _targetProximity

    /** The identity key the user is currently sweeping for (set from the
     * alert they opened manual sweep from), or null to just observe
     * everything heard without a specific target. */
    var targetIdentityKey: String? = null

    @SuppressLint("MissingPermission")
    fun start() {
        val adapter = (context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
        scanner = adapter?.bluetoothLeScanner ?: return

        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                handle(result)
            }

            override fun onBatchScanResults(results: MutableList<ScanResult>) {
                results.forEach { handle(it) }
            }
        }
        scanCallback = callback

        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .setReportDelay(0)
            .build()
        runCatching { scanner?.startScan(null, settings, callback) }
    }

    @SuppressLint("MissingPermission")
    private fun handle(result: ScanResult) {
        val raw = result.toRawAdvertisement(System.currentTimeMillis() / 1000.0)
        val parsed = ParserRegistry.parse(raw) ?: return
        val (identityKey, _) = linker.ingest(parsed, raw.timestamp, null)
        lastKnownAddress[identityKey] = result.device.address

        val alpha = 0.3
        val previous = smoothed[identityKey] ?: result.rssi.toDouble()
        val next = previous + alpha * (result.rssi - previous)
        smoothed[identityKey] = next

        val target = targetIdentityKey
        if (target == null || identityKey == target) {
            _targetProximity.value = Proximity(identityKey, result.rssi, next)
        }
    }

    @SuppressLint("MissingPermission")
    fun stop() {
        runCatching { scanCallback?.let { scanner?.stopScan(it) } }
        scanCallback = null
    }

    enum class PlaySoundResult { SUCCEEDED, NOT_SUPPORTED_FOR_FAMILY, DEVICE_NOT_IN_RANGE, FAILED }

    /**
     * Best-effort, standards-only "play sound" as a non-owner.
     *
     * Only attempted for Google Find Hub Network accessories, whose
     * "Beacon Actions" GATT characteristic is publicly documented
     * (Google's Fast Pair / FMDN accessory specification,
     * FE2C1238-8366-4814-8EB0-01DE32100BEA, ring request = data ID 0x05).
     * For every other family there is no publicly documented non-owner
     * ring protocol this app could verify, so it deliberately does NOT
     * attempt an undocumented/reverse-engineered write -- it tells the
     * user to use that manufacturer's own official detector app instead
     * (e.g. Apple's Tracker Detect for AirTags).
     *
     * NOTE (evaluation honesty): this has not been tested against real
     * hardware in this environment; the spec's "non-owner" authorization
     * rules for this characteristic are not fully public either, so this
     * may simply fail against some or all real accessories. See README.
     */
    @SuppressLint("MissingPermission")
    suspend fun playSound(family: TrackerFamily, identityKey: String): PlaySoundResult {
        if (family != TrackerFamily.GOOGLE_FINDHUB) return PlaySoundResult.NOT_SUPPORTED_FOR_FAMILY
        val address = lastKnownAddress[identityKey] ?: return PlaySoundResult.DEVICE_NOT_IN_RANGE
        val adapter = (context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
        val device = adapter?.getRemoteDevice(address) ?: return PlaySoundResult.DEVICE_NOT_IN_RANGE

        val flow = callbackFlow {
            val gattCallback = object : BluetoothGattCallback() {
                override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                    if (newState == BluetoothProfile.STATE_CONNECTED) {
                        gatt.discoverServices()
                    } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                        trySend(PlaySoundResult.FAILED)
                        close()
                    }
                }

                override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                    val characteristic = findBeaconActionsCharacteristic(gatt)
                    if (characteristic == null) {
                        trySend(PlaySoundResult.FAILED)
                        gatt.disconnect()
                        return
                    }
                    // Ring request: data ID 0x05, then ringing-state=1 (start),
                    // duration, volume -- see class doc for the "best effort,
                    // untested" caveat.
                    characteristic.value = byteArrayOf(0x05, 0x01, 0x1E, 0x02)
                    val written = gatt.writeCharacteristic(characteristic)
                    if (!written) trySend(PlaySoundResult.FAILED)
                }

                override fun onCharacteristicWrite(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
                    trySend(if (status == BluetoothGatt.GATT_SUCCESS) PlaySoundResult.SUCCEEDED else PlaySoundResult.FAILED)
                    gatt.disconnect()
                    close()
                }
            }
            val gatt = device.connectGatt(context, false, gattCallback)
            awaitClose { gatt.close() }
        }

        var result = PlaySoundResult.FAILED
        runCatching {
            withTimeout(10_000) { flow.collect { result = it } }
        }
        return result
    }

    private fun findBeaconActionsCharacteristic(gatt: BluetoothGatt): BluetoothGattCharacteristic? {
        val beaconActionsUuid = UUID.fromString("FE2C1238-8366-4814-8EB0-01DE32100BEA")
        for (service in gatt.services) {
            service.getCharacteristic(beaconActionsUuid)?.let { return it }
        }
        return null
    }
}

fun smoothedRssiToProximityLabel(current: Double, previous: Double?): String = when {
    previous == null -> "Searching..."
    current > previous + 1.5 -> "Warmer"
    current < previous - 1.5 -> "Colder"
    else -> "Steady"
}

/** Rough 0..1 "closeness" purely for a UI progress bar -- not a real
 * distance estimate (RSSI-to-distance is unreliable and varies by
 * device/antenna/orientation; this is only meant to roughly bias the
 * warmer/colder indicator, not promise a precise reading). */
fun rssiToProximityFraction(rssi: Double): Float {
    val clamped = rssi.coerceIn(-95.0, -40.0)
    return ((clamped + 95.0) / 55.0).toFloat()
}
