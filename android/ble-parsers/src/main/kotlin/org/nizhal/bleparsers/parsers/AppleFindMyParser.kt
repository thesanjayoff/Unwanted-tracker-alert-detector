package org.nizhal.bleparsers.parsers

import java.security.MessageDigest
import org.nizhal.bleparsers.AccessoryState
import org.nizhal.bleparsers.ParseConfidence
import org.nizhal.bleparsers.ParsedAdvertisement
import org.nizhal.bleparsers.RawAdvertisement
import org.nizhal.bleparsers.TrackerFamily

/**
 * Apple Find My / "Offline Finding" advertisement parser.
 *
 * Covers AirTags and any accessory certified for the Find My network, in
 * the state where they are separated from their owner and broadcasting
 * publicly (the only state a third-party scanner can ever observe for
 * this family -- see [AccessoryState.SEPARATED]).
 *
 * Header bytes (CONFIRMED by multiple independent public sources: the
 * OpenHaystack project, the PoPETS 2021 "Who Can Find My Devices?" paper,
 * and the PETS 2023 "Track You" paper on AirTag safety alerts):
 *
 *     AD type 0xFF (Manufacturer Specific Data)
 *       companyId  = 0x004C little-endian  -> bytes 4C 00   (Apple)
 *       appleType  = 0x12                                   (Offline Finding)
 *       appleLen   = 0x19 (commonly cited; treated permissively, see below)
 *       status     = 1 byte
 *       publicKey  = 22 bytes (of a 28-byte rotating EC public key; the
 *                    remaining 6 bytes of the key are broadcast as the BLE
 *                    device address itself, per OpenHaystack's firmware
 *                    and Advertisement.swift)
 *       hint       = 1 byte
 *
 * Sources disagree on the exact bit semantics of `status` (battery bits)
 * and on the precise TLV length accounting (see EXPERIMENTAL fields
 * below) and on the identifier-rotation interval (15 min vs ~24h reported
 * in different sources) -- those specifics are therefore treated as
 * best-effort and never used alone to drive a high-severity alert. The
 * core family identification (company id + type byte + plausible length)
 * is treated as CONFIRMED.
 */
class AppleFindMyParser : BaseTrackerParser {
    override val family = TrackerFamily.APPLE_FINDMY

    override fun matches(adv: RawAdvertisement): Boolean {
        val data = adv.adStructures[0xFF] ?: return false
        if (data.size < 4) return false
        return data[0] == APPLE_COMPANY_ID[0] && data[1] == APPLE_COMPANY_ID[1] &&
            (data[2].toInt() and 0xFF) == OFFLINE_FINDING_TYPE
    }

    override fun parse(adv: RawAdvertisement): ParsedAdvertisement? {
        val data = adv.adStructures[0xFF] ?: return null
        if (data.size < 4) return null
        if (data[0] != APPLE_COMPANY_ID[0] || data[1] != APPLE_COMPANY_ID[1]) return null
        if ((data[2].toInt() and 0xFF) != OFFLINE_FINDING_TYPE) return null

        val declaredLen = data[3].toInt() and 0xFF
        val payload = data.copyOfRange(4, data.size)
        if (payload.size < MIN_PAYLOAD_LEN) return null // too short to contain status+key

        val experimental = mutableListOf<String>()
        // Sources disagree by ~1 byte on how `declaredLen` is accounted
        // for; accept a small window rather than hard-failing on it.
        if (declaredLen < MIN_PAYLOAD_LEN - 1 || declaredLen > MIN_PAYLOAD_LEN + 2) {
            experimental.add("declared_length_mismatch")
        }

        val statusByte = payload[0].toInt() and 0xFF
        val keyBytes = payload.copyOfRange(1, 1 + KEY_LEN)
        val hintByte: Int? = if (payload.size > 1 + KEY_LEN) payload[1 + KEY_LEN].toInt() and 0xFF else null
        if (hintByte == null) {
            experimental.add("hint_byte_missing")
        }

        // Battery bits: commercial sources place a 2-bit level in the top
        // bits of the status byte (0=full,1=medium,2=low,3=critical); not
        // independently confirmed against Apple's own documentation.
        val batteryBits = (statusByte shr 6) and 0b11
        val batteryLevel = when (batteryBits) {
            0, 1 -> "normal"
            2 -> "low"
            3 -> "critical"
            else -> "unknown"
        }
        experimental.add("battery_bit_semantics")

        // Cross-check: the first 6 key bytes should equal the BLE address
        // (with the 2 top bits forced for a random-static address). Not
        // required to accept the parse, but strengthens fingerprint
        // confidence when it holds.
        val mac = macBytes(adv.address)
        var keyAddressConsistent = false
        if (mac != null) {
            val maskedMac0 = (mac[0].toInt() and 0xFF) or 0b1100_0000
            val maskedKey0 = (keyBytes[0].toInt() and 0xFF) or 0b1100_0000
            keyAddressConsistent = maskedMac0 == maskedKey0 &&
                (1..5).all { i -> mac[i] == keyBytes[i] }
        }
        if (!keyAddressConsistent) {
            experimental.add("key_address_cross_check_failed")
        }

        val fingerprint = sha256Hex(keyBytes).take(32)

        return ParsedAdvertisement(
            family = family,
            // Only the separated/lost broadcast is ever visible to a
            // third-party scanner for this family (see class doc).
            state = AccessoryState.SEPARATED,
            confidence = ParseConfidence.CONFIRMED,
            fingerprint = fingerprint,
            stableAddressHint = null, // address rotates with the key; not stable
            batteryLevel = batteryLevel,
            experimentalFields = experimental,
            notes = "Apple Find My / Offline Finding (separated-from-owner broadcast)",
        )
    }

    companion object {
        private val APPLE_COMPANY_ID = byteArrayOf(0x4C, 0x00)
        private const val OFFLINE_FINDING_TYPE = 0x12
        private const val KEY_LEN = 22
        private const val MIN_PAYLOAD_LEN = 1 + KEY_LEN // status + key; hint byte is optional/best-effort

        private fun macBytes(address: String): ByteArray? {
            val parts = address.split(":")
            if (parts.size != 6) return null
            return try {
                ByteArray(6) { i -> parts[i].toInt(16).toByte() }
            } catch (e: NumberFormatException) {
                null
            }
        }

        private fun sha256Hex(bytes: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            return digest.joinToString("") { "%02x".format(it) }
        }
    }
}
