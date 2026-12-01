package org.nizhal.bleparsers.parsers

import java.security.MessageDigest
import org.nizhal.bleparsers.AccessoryState
import org.nizhal.bleparsers.ParseConfidence
import org.nizhal.bleparsers.ParsedAdvertisement
import org.nizhal.bleparsers.RawAdvertisement
import org.nizhal.bleparsers.TrackerFamily

/**
 * Google "Find Hub Network" (FHN, formerly FMDN) accessory parser.
 *
 * Source: Google's own public spec page,
 * https://developers.google.com/nearby/fast-pair/specifications/extensions/fmdn
 * (fetched and quoted verbatim during this project's research; CONFIRMED,
 * primary source -- not a secondary write-up).
 *
 * Advertisement (AD type 0x16, Service Data - 16-bit UUID):
 *
 *     serviceUuid  = 0xFEAA little-endian -> bytes AA FE
 *     frameType    = 1 byte: 0x40 normal, 0x41 = Unwanted Tracking
 *                    Protection (UTP) mode -- Google's page explicitly
 *                    maps UTP mode to the DULT "separated state". CONFIRMED.
 *     eid          = 20 bytes (160-bit curve) or 32 bytes (256-bit curve)
 *                    -- an Ephemeral Identifier, rotates on a fixed
 *                    ~1024s (2^10) schedule with 1-204s of random jitter.
 *     hashedFlags  = 1 trailing byte, OPTIONAL (omitted when unsupported):
 *                    bits 0-4 reserved(0), bits 5-6 battery level
 *                    (00 unsupported / 01 normal / 10 low / 11 critical),
 *                    bit 7 = UTP flag (redundant with frameType). Byte is
 *                    XORed with the LSB of SHA256(r); decoding its
 *                    battery sub-field is treated as EXPERIMENTAL here
 *                    since it duplicates information we already get, more
 *                    reliably, from `frameType`.
 *
 * Key behavioural fact used for identifier-rotation linking: per the spec,
 * "the BLE address rotates with [the EID], except in UTP mode, when the
 * FHN address is fixed." That means once an accessory enters the
 * separated/UTP state -- i.e. exactly the state this app cares about --
 * its BLE address becomes a CONFIRMED, high-confidence stable identifier
 * for linking sightings across time, even though the EID payload itself
 * still looks different advert to advert in most captures. This is the
 * one tracker family in this codebase where cross-sighting identity
 * linking does not need to be labelled experimental.
 */
class GoogleFindHubParser : BaseTrackerParser {
    override val family = TrackerFamily.GOOGLE_FINDHUB

    override fun matches(adv: RawAdvertisement): Boolean {
        val data = adv.adStructures[0x16] ?: return false
        if (data.size < 3) return false
        val frameType = data[2].toInt() and 0xFF
        return data[0] == SERVICE_UUID_LE[0] && data[1] == SERVICE_UUID_LE[1] &&
            (frameType == FRAME_NORMAL || frameType == FRAME_UTP)
    }

    override fun parse(adv: RawAdvertisement): ParsedAdvertisement? {
        val data = adv.adStructures[0x16] ?: return null
        if (data.size < 3) return null
        if (data[0] != SERVICE_UUID_LE[0] || data[1] != SERVICE_UUID_LE[1]) return null

        val frameType = data[2].toInt() and 0xFF
        if (frameType != FRAME_NORMAL && frameType != FRAME_UTP) return null

        val remainder = data.copyOfRange(3, data.size)
        val experimental = mutableListOf<String>()
        val eid: ByteArray
        var hashedFlags: Int? = null
        when (remainder.size) {
            EID_LEN_160, EID_LEN_160 + 1 -> {
                eid = remainder.copyOfRange(0, EID_LEN_160)
                if (remainder.size == EID_LEN_160 + 1) hashedFlags = remainder[EID_LEN_160].toInt() and 0xFF
            }
            EID_LEN_256, EID_LEN_256 + 1 -> {
                eid = remainder.copyOfRange(0, EID_LEN_256)
                if (remainder.size == EID_LEN_256 + 1) hashedFlags = remainder[EID_LEN_256].toInt() and 0xFF
            }
            else -> return null // neither curve size fits; reject rather than guess
        }

        var batteryLevel = "unknown"
        if (hashedFlags != null) {
            val batteryBits = (hashedFlags shr 1) and 0b11
            batteryLevel = when (batteryBits) {
                1 -> "normal"
                2 -> "low"
                3 -> "critical"
                else -> "unknown"
            }
            experimental.add("hashed_flags_battery_bits")
        } else {
            experimental.add("hashed_flags_absent")
        }

        val isUtp = frameType == FRAME_UTP
        val state = if (isUtp) AccessoryState.UNWANTED_TRACKING_PROTECTION else AccessoryState.UNKNOWN

        val fingerprint = sha256Hex(eid).take(32)
        val stableAddressHint = if (isUtp) adv.address else null

        return ParsedAdvertisement(
            family = family,
            state = state,
            confidence = ParseConfidence.CONFIRMED,
            fingerprint = fingerprint,
            stableAddressHint = stableAddressHint,
            batteryLevel = batteryLevel,
            experimentalFields = experimental,
            notes = "Google Find Hub Network accessory" +
                if (isUtp) " (unwanted tracking protection / separated mode)" else "",
        )
    }

    companion object {
        private val SERVICE_UUID_LE = byteArrayOf(0xAA.toByte(), 0xFE.toByte())
        private const val FRAME_NORMAL = 0x40
        private const val FRAME_UTP = 0x41
        private const val EID_LEN_160 = 20
        private const val EID_LEN_256 = 32

        private fun sha256Hex(bytes: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            return digest.joinToString("") { "%02x".format(it) }
        }
    }
}
