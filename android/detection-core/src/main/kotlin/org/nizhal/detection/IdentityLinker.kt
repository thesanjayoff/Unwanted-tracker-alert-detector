package org.nizhal.detection

import java.util.ArrayDeque
import java.util.UUID
import org.nizhal.bleparsers.ParsedAdvertisement

/**
 * Cross-sighting identity linking.
 *
 * Advertisement identifiers rotate (by design -- that's the whole point
 * of the privacy-preserving protocols these accessories use), but the
 * follow-detector needs to reason about "the same physical accessory"
 * over hours or days. This class is the one place that bridges rotating
 * [ParsedAdvertisement.fingerprint] values into a stable identity key,
 * and it is honest about how confident each link is:
 *
 *   - "confirmed": either this is the very first sighting of a
 *     fingerprint, the exact same (unrotated) fingerprint reappearing
 *     after a gap, or the family/state gives us a BLE address that is
 *     cryptographically guaranteed stable for as long as the accessory
 *     stays in that state (currently only Google Find Hub Network's
 *     UTP/separated mode).
 *   - "heuristic": we linked two *different* fingerprints together
 *     because they appeared close in time and close in space for the
 *     same family. This is exactly the kind of inference the rotation
 *     schemes are designed to make hard, so it is never more than a
 *     heuristic and is surfaced to the UI as such.
 *
 * A hard cap on tracked identities and a rate limit on *new* identity
 * creation defend against an advertisement flood (accidental or a
 * deliberate attempt to bury real alerts / exhaust memory).
 */
typealias LinkConfidence = String // "confirmed" | "heuristic"

data class LinkEvent(
    val identityKey: String,
    val fromFingerprint: String,
    val toFingerprint: String,
    val confidence: LinkConfidence,
    val reason: String,
    val timestamp: Double,
)

private data class IdentityState(
    var identityKey: String,
    val family: org.nizhal.bleparsers.TrackerFamily,
    var lastFingerprint: String,
    var lastSeenTs: Double,
    var lastLocation: Location?,
    var confidence: LinkConfidence,
)

class IdentityLinker(
    // How long a fingerprint can go unseen before we stop treating it as
    // "currently active" and move it to the dangling (re-link candidate)
    // pool. Independent from, and expected to be shorter than,
    // rotationLinkWindowS (how far back we'll still accept a link).
    private val activeTimeoutS: Double = DEFAULT_ACTIVE_TIMEOUT_S,
    private val rotationLinkWindowS: Double = DEFAULT_ROTATION_LINK_WINDOW_S,
    private val rotationLinkDistanceM: Double = DEFAULT_ROTATION_LINK_DISTANCE_M,
    // How long we'll still recognize the SAME (unrotated) fingerprint
    // reappearing as a confirmed continuation of one identity, even with
    // no distance limit -- covers sparse/irregular scanning (Doze mode,
    // OS scan throttling), not key rotation. Apple's own rotation
    // interval is reported as anywhere from ~15 minutes to ~24 hours
    // depending on source, so 24h is a deliberately generous bound.
    private val exactReactivationWindowS: Double = DEFAULT_EXACT_REACTIVATION_WINDOW_S,
    private val maxIdentities: Int = DetectionConfig.MAX_TRACKED_IDENTIFIERS,
    private val maxNewPerMinute: Int = DetectionConfig.MAX_NEW_IDENTIFIERS_PER_MINUTE,
) {
    private val byFingerprint = LinkedHashMap<String, IdentityState>()
    private val dangling = mutableListOf<IdentityState>()
    private val newIdTimestamps = ArrayDeque<Double>()
    val linkEvents = mutableListOf<LinkEvent>()

    private fun migrateStaleActive(now: Double) {
        val staleFps = byFingerprint.entries
            .filter { now - it.value.lastSeenTs > activeTimeoutS }
            .map { it.key }
        for (fp in staleFps) {
            byFingerprint.remove(fp)?.let { dangling.add(it) }
        }
    }

    private fun evictIfNeeded(now: Double) {
        val retention = maxOf(rotationLinkWindowS, exactReactivationWindowS)
        dangling.removeAll { now - it.lastSeenTs > retention }
        var total = byFingerprint.size + dangling.size
        if (total <= maxIdentities) return
        dangling.sortBy { it.lastSeenTs }
        while (dangling.isNotEmpty() && byFingerprint.size + dangling.size > maxIdentities) {
            dangling.removeAt(0)
        }
    }

    private fun rateLimited(now: Double): Boolean {
        val cutoff = now - 60.0
        while (newIdTimestamps.isNotEmpty() && newIdTimestamps.peek() < cutoff) {
            newIdTimestamps.poll()
        }
        return newIdTimestamps.size >= maxNewPerMinute
    }

    private fun atCapacity(): Boolean = byFingerprint.size + dangling.size >= maxIdentities

    fun ingest(parsed: ParsedAdvertisement, timestamp: Double, location: Location?): Pair<String, LinkConfidence> {
        val now = timestamp
        migrateStaleActive(now)
        evictIfNeeded(now)

        val stableHint = parsed.stableAddressHint
        if (stableHint != null) {
            val key = "${parsed.family.id}:addr:$stableHint"
            val state = byFingerprint.getOrPut(parsed.fingerprint) {
                IdentityState(key, parsed.family, parsed.fingerprint, now, location, "confirmed")
            }
            state.identityKey = key
            state.lastSeenTs = now
            state.lastLocation = location
            byFingerprint[parsed.fingerprint] = state
            return key to "confirmed"
        }

        byFingerprint[parsed.fingerprint]?.let { existing ->
            existing.lastSeenTs = now
            existing.lastLocation = location
            return existing.identityKey to existing.confidence
        }

        // The exact same (unrotated) identifier reappearing after a gap --
        // e.g. sparse/irregular scanning, not an actual key rotation -- is
        // not a guess at all: it's the same cryptographic identifier, so
        // reactivate it as CONFIRMED regardless of how far it moved.
        for (state in dangling) {
            if (now - state.lastSeenTs > exactReactivationWindowS) continue
            if (state.family == parsed.family && state.lastFingerprint == parsed.fingerprint) {
                dangling.remove(state)
                state.lastSeenTs = now
                state.lastLocation = location
                byFingerprint[parsed.fingerprint] = state
                return state.identityKey to state.confidence
            }
        }

        for (state in dangling) {
            if (state.family != parsed.family) continue
            if (now - state.lastSeenTs > rotationLinkWindowS) continue
            if (location == null || state.lastLocation == null) continue
            if (haversineM(location, state.lastLocation!!) > rotationLinkDistanceM) continue

            dangling.remove(state)
            linkEvents.add(
                LinkEvent(
                    identityKey = state.identityKey,
                    fromFingerprint = state.lastFingerprint,
                    toFingerprint = parsed.fingerprint,
                    confidence = "heuristic",
                    reason = "same family, within time+distance window of a vanished identifier",
                    timestamp = now,
                )
            )
            state.confidence = "heuristic"
            state.lastFingerprint = parsed.fingerprint
            state.lastSeenTs = now
            state.lastLocation = location
            byFingerprint[parsed.fingerprint] = state
            return state.identityKey to "heuristic"
        }

        if (rateLimited(now) || atCapacity()) {
            // Don't mint new identities faster than the rate limit
            // allows, and never exceed the hard cap on tracked
            // identities: fold this sighting into a synthetic "overflow"
            // bucket instead of throwing, so a flood of fake/spoofed
            // trackers can't exhaust memory or crowd out real alerts.
            return "${parsed.family.id}:overflow" to "heuristic"
        }

        newIdTimestamps.add(now)
        val newKey = "${parsed.family.id}:${UUID.randomUUID().toString().take(12).replace("-", "")}"
        byFingerprint[parsed.fingerprint] = IdentityState(newKey, parsed.family, parsed.fingerprint, now, location, "confirmed")
        return newKey to "confirmed"
    }

    /** Optional periodic hygiene hook: move stale active fingerprints into
     * the dangling pool and prune dangling entries past the link window,
     * even if no new advertisement has arrived to trigger [ingest]'s own
     * (equivalent) housekeeping. Safe to call at any time. */
    fun expire(now: Double) {
        migrateStaleActive(now)
        evictIfNeeded(now)
    }

    /** Drops all in-memory linking state. Used by "clear everything now". */
    fun reset() {
        byFingerprint.clear()
        dangling.clear()
        newIdTimestamps.clear()
        linkEvents.clear()
    }

    companion object {
        const val DEFAULT_ACTIVE_TIMEOUT_S = 120.0
        const val DEFAULT_ROTATION_LINK_WINDOW_S = 20 * 60.0
        const val DEFAULT_ROTATION_LINK_DISTANCE_M = 50.0
        const val DEFAULT_EXACT_REACTIVATION_WINDOW_S = 24 * 60 * 60.0
    }
}
