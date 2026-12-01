package org.nizhal.app.data

import android.annotation.SuppressLint
import android.bluetooth.le.ScanResult
import org.nizhal.bleparsers.RawAdvertisement
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Converts Android's native [ScanResult] into our own [RawAdvertisement],
 * the same role scanner/nizhal_scanner/ble/bleak_adapter.py plays for the
 * Python scanner. Android's `ScanRecord` already strips the AD type/
 * length framing for manufacturer and service data (like bleak does), so
 * we reconstruct the AD structure *value* bytes our parsers expect
 * (company id or UUID bytes back in front of the payload).
 */
@SuppressLint("MissingPermission") // caller is required to have checked BLUETOOTH_CONNECT first
fun ScanResult.toRawAdvertisement(timestampSeconds: Double): RawAdvertisement {
    val record = scanRecord
    val adStructures = mutableMapOf<Int, ByteArray>()

    record?.manufacturerSpecificData?.let { sparse ->
        for (i in 0 until sparse.size()) {
            val companyId = sparse.keyAt(i)
            val payload = sparse.valueAt(i) ?: continue
            val companyIdBytes = ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort(companyId.toShort()).array()
            adStructures.putIfAbsent(0xFF, companyIdBytes + payload)
        }
    }

    record?.serviceData?.let { map ->
        for ((parcelUuid, payload) in map) {
            if (payload == null) continue
            val shortUuid = shortUuidBytesLe(parcelUuid.uuid.toString()) ?: continue
            adStructures.putIfAbsent(0x16, shortUuid + payload)
        }
    }

    return RawAdvertisement(
        timestamp = timestampSeconds,
        address = device.address ?: "00:00:00:00:00:00",
        rssi = rssi,
        adStructures = adStructures,
        localName = record?.deviceName,
    )
}

private val SHORT_UUID_REGEX = Regex("^0000([0-9a-fA-F]{4})-0000-1000-8000-00805f9b34fb$")

private fun shortUuidBytesLe(uuidString: String): ByteArray? {
    val match = SHORT_UUID_REGEX.find(uuidString) ?: return null
    val value = match.groupValues[1].toInt(16)
    return ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort(value.toShort()).array()
}
