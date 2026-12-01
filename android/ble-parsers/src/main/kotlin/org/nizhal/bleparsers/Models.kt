package org.nizhal.bleparsers

/** One of the tracker families this app can recognize. */
enum class TrackerFamily(val id: String) {
    APPLE_FINDMY("apple_findmy"),
    GOOGLE_FINDHUB("google_findhub"),
    DULT_GENERIC("dult_generic"),
    SAMSUNG_SMARTTAG("samsung_smarttag"),
    TILE("tile"),
}

/**
 * What the advertisement itself tells us about owner-proximity.
 *
 * Research note: for Apple Find My accessories, only the "separated from
 * owner" broadcast is ever visible to a third-party scanner at all (an
 * accessory near its owner's phone talks to it over an encrypted, paired
 * GATT connection instead of broadcasting this payload), so Apple adverts
 * are always SEPARATED. Google Find Hub Network accessories signal this
 * explicitly with a frame-type byte.
 */
enum class AccessoryState(val id: String) {
    SEPARATED("separated"),
    UNWANTED_TRACKING_PROTECTION("utp"),
    UNKNOWN("unknown"),
}

/**
 * Confidence that THIS FAMILY was correctly identified.
 *
 * Per product rule: "mark any family I could not verify as experimental."
 * CONFIRMED means multiple independent public sources agree on the header
 * bytes used to recognize the family. EXPERIMENTAL means the signature is
 * a best-effort heuristic from a single or inconclusive source and must
 * not, by itself, drive a high-severity alert.
 */
enum class ParseConfidence(val id: String) {
    CONFIRMED("confirmed"),
    EXPERIMENTAL("experimental"),
}

/**
 * One BLE advertisement/scan-response event, as observed.
 *
 * [adStructures] maps AD type -> raw bytes *of that structure's value*
 * (i.e. with the length/type prefix already stripped), exactly as seen
 * over the air. Treat every field here as untrusted/hostile input.
 */
data class RawAdvertisement(
    val timestamp: Double,
    val address: String,
    val rssi: Int,
    val adStructures: Map<Int, ByteArray> = emptyMap(),
    val localName: String? = null,
) {
    fun totalBytes(): Int = adStructures.values.sumOf { it.size }

    // Data classes auto-generate equals/hashCode from all properties, but
    // ByteArray uses reference equality by default; override so tests and
    // dedup logic behave sanely. Not security-relevant (these are transient
    // in-memory objects only).
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RawAdvertisement) return false
        if (timestamp != other.timestamp) return false
        if (address != other.address) return false
        if (rssi != other.rssi) return false
        if (localName != other.localName) return false
        if (adStructures.keys != other.adStructures.keys) return false
        return adStructures.all { (k, v) -> other.adStructures[k]?.contentEquals(v) == true }
    }

    override fun hashCode(): Int {
        var result = timestamp.hashCode()
        result = 31 * result + address.hashCode()
        result = 31 * result + rssi
        result = 31 * result + (localName?.hashCode() ?: 0)
        return result
    }
}

/** The result of successfully recognizing a tracker-family advertisement. */
data class ParsedAdvertisement(
    val family: TrackerFamily,
    val state: AccessoryState,
    val confidence: ParseConfidence,
    /** Stable identity string *within one identifier-rotation epoch*. */
    val fingerprint: String,
    /**
     * If set, the BLE address itself is known (for this family/state) to
     * stay fixed across the usual rotation period, so it can be used as a
     * higher-confidence cross-sighting link (see IdentityLinker).
     */
    val stableAddressHint: String? = null,
    val batteryLevel: String? = null, // "unknown" | "normal" | "low" | "critical"
    val experimentalFields: List<String> = emptyList(),
    val brandHint: String? = null,
    val notes: String = "",
)
