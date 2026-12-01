package org.nizhal.bleparsers.parsers

import java.security.MessageDigest
import org.nizhal.bleparsers.AccessoryState
import org.nizhal.bleparsers.ParseConfidence
import org.nizhal.bleparsers.ParsedAdvertisement
import org.nizhal.bleparsers.RawAdvertisement
import org.nizhal.bleparsers.TrackerFamily

/**
 * Tile trackers -- EXPERIMENTAL / placeholder.
 *
 * Research during this project found no publicly confirmed, byte-level
 * BLE advertisement spec for Tile's own protocol that generalizes across
 * models. The one academic reverse-engineering source found (Kumar et
 * al., "Security and Privacy Analysis of Tile's Location Tracking
 * Protocol," USENIX Security 2026 prepublication) is explicitly scoped to
 * a single model generation (Tile Mate, 2022) and its byte layout was not
 * read directly in this session.
 *
 * This parser is therefore a placeholder: it only matches a BLE local
 * name containing "tile" (a weak, easily-absent signal), and is marked
 * EXPERIMENTAL. Chipolo and Pebblebee are NOT separate parsers: their
 * current-generation hardware rides on the Apple Find My or Google Find
 * Hub Network protocols (selected by the owner at setup), so they are
 * detected by those parsers and only receive a cosmetic brand-hint
 * overlay (see ParserRegistry) when a BLE local name confirms the brand.
 */
class TileParser : BaseTrackerParser {
    override val family = TrackerFamily.TILE

    override fun matches(adv: RawAdvertisement): Boolean {
        val name = adv.localName ?: return false
        return name.lowercase().contains("tile")
    }

    override fun parse(adv: RawAdvertisement): ParsedAdvertisement? {
        if (!matches(adv)) return null
        val fingerprint = sha256Hex(adv.address.toByteArray(Charsets.US_ASCII)).take(32)
        return ParsedAdvertisement(
            family = family,
            state = AccessoryState.UNKNOWN,
            confidence = ParseConfidence.EXPERIMENTAL,
            fingerprint = fingerprint,
            stableAddressHint = null,
            experimentalFields = listOf("family_signature_unverified", "name_based_placeholder"),
            notes = "Possible Tile tracker (local-name heuristic only, unverified)",
        )
    }

    companion object {
        private fun sha256Hex(bytes: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            return digest.joinToString("") { "%02x".format(it) }
        }
    }
}
