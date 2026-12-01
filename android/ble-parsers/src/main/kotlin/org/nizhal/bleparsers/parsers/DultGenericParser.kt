package org.nizhal.bleparsers.parsers

import java.security.MessageDigest
import org.nizhal.bleparsers.AccessoryState
import org.nizhal.bleparsers.ParseConfidence
import org.nizhal.bleparsers.ParsedAdvertisement
import org.nizhal.bleparsers.RawAdvertisement
import org.nizhal.bleparsers.TrackerFamily

/**
 * Generic "unwanted tracker" advertisement, per the joint Apple/Google
 * IETF draft (draft-ledvina-apple-google-unwanted-trackers) that the DULT
 * working group's drafts build on.
 *
 * EXPERIMENTAL: the 0xFCB2 service UUID and byte layout below come from
 * secondary research during this project (not a verbatim read of the
 * draft's own text in this session), and the IETF accessory-protocol
 * draft itself is explicitly a work-in-progress (IETF Internet-Draft,
 * expires 2027-04-30 as of this writing; cite as
 * draft-ietf-dult-accessory-protocol). Treat any match from this parser
 * as a low-confidence signal pending verification against a real
 * conforming accessory or a direct read of the ratified spec.
 */
class DultGenericParser : BaseTrackerParser {
    override val family = TrackerFamily.DULT_GENERIC

    override fun matches(adv: RawAdvertisement): Boolean {
        val data = adv.adStructures[0x16] ?: return false
        if (data.size < 2) return false
        return data[0] == SERVICE_UUID_LE[0] && data[1] == SERVICE_UUID_LE[1]
    }

    override fun parse(adv: RawAdvertisement): ParsedAdvertisement? {
        val data = adv.adStructures[0x16] ?: return null
        if (data.size < 2 || data[0] != SERVICE_UUID_LE[0] || data[1] != SERVICE_UUID_LE[1]) return null

        val remainder = data.copyOfRange(2, data.size)
        if (remainder.size < MIN_IDENTIFIER_LEN) return null

        val identifier = remainder.copyOfRange(0, MIN_IDENTIFIER_LEN)
        val statusByte: Int? = if (remainder.size > MIN_IDENTIFIER_LEN) remainder[MIN_IDENTIFIER_LEN].toInt() and 0xFF else null

        var state = AccessoryState.UNKNOWN
        val experimental = mutableListOf("uuid_and_layout_unverified")
        if (statusByte != null) {
            val nearOwner = (statusByte and 0x01) != 0
            state = if (nearOwner) AccessoryState.UNKNOWN else AccessoryState.SEPARATED
            experimental.add("status_bit_semantics")
        }

        val fingerprint = sha256Hex(identifier).take(32)

        return ParsedAdvertisement(
            family = family,
            state = state,
            confidence = ParseConfidence.EXPERIMENTAL,
            fingerprint = fingerprint,
            stableAddressHint = null,
            experimentalFields = experimental,
            notes = "Generic DULT-track advertisement (IETF draft, work in progress)",
        )
    }

    companion object {
        private val SERVICE_UUID_LE = byteArrayOf(0xB2.toByte(), 0xFC.toByte()) // 0xFCB2, little-endian
        private const val MIN_IDENTIFIER_LEN = 6

        private fun sha256Hex(bytes: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            return digest.joinToString("") { "%02x".format(it) }
        }
    }
}
