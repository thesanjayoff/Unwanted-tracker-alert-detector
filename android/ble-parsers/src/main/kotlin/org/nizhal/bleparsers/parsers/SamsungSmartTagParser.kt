package org.nizhal.bleparsers.parsers

import java.security.MessageDigest
import org.nizhal.bleparsers.AccessoryState
import org.nizhal.bleparsers.ParseConfidence
import org.nizhal.bleparsers.ParsedAdvertisement
import org.nizhal.bleparsers.RawAdvertisement
import org.nizhal.bleparsers.TrackerFamily

/**
 * Samsung SmartTag / SmartTag+ / SmartTag2 -- EXPERIMENTAL.
 *
 * Research during this project found no publicly available byte-level
 * advertisement spec for Samsung's "Galaxy Find Network" offline-finding
 * beacon. The closest available source is Yu et al., "Security and
 * Privacy Analysis of Samsung's Crowd-Sourced Bluetooth Location Tracking
 * System" (USENIX Security 2024), which reverse-engineered the beacon
 * format but whose exact byte offsets were not read directly in this
 * session.
 *
 * This parser therefore only flags "a BLE manufacturer-data advert using
 * Samsung's Bluetooth SIG company identifier (0x0075)" as a *possible*
 * SmartTag sighting, at EXPERIMENTAL confidence. It must never, by
 * itself, be allowed to drive more than a low-severity "note" in the
 * detection engine, and should be verified against a real device before
 * being trusted further.
 */
class SamsungSmartTagParser : BaseTrackerParser {
    override val family = TrackerFamily.SAMSUNG_SMARTTAG

    override fun matches(adv: RawAdvertisement): Boolean {
        val data = adv.adStructures[0xFF] ?: return false
        return data.size >= 2 && data[0] == SAMSUNG_COMPANY_ID[0] && data[1] == SAMSUNG_COMPANY_ID[1]
    }

    override fun parse(adv: RawAdvertisement): ParsedAdvertisement? {
        val data = adv.adStructures[0xFF] ?: return null
        if (data.size < 2 || data[0] != SAMSUNG_COMPANY_ID[0] || data[1] != SAMSUNG_COMPANY_ID[1]) return null

        val fingerprint = sha256Hex(data).take(32)
        return ParsedAdvertisement(
            family = family,
            state = AccessoryState.UNKNOWN,
            confidence = ParseConfidence.EXPERIMENTAL,
            fingerprint = fingerprint,
            stableAddressHint = null,
            experimentalFields = listOf("family_signature_unverified", "no_public_byte_spec"),
            notes = "Possible Samsung Galaxy Find Network accessory (unverified byte layout)",
        )
    }

    companion object {
        private val SAMSUNG_COMPANY_ID = byteArrayOf(0x75, 0x00) // Bluetooth SIG-assigned, 0x0075 LE

        private fun sha256Hex(bytes: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            return digest.joinToString("") { "%02x".format(it) }
        }
    }
}
