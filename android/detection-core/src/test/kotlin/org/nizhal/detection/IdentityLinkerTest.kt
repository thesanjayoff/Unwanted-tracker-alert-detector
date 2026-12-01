package org.nizhal.detection

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.nizhal.bleparsers.AccessoryState
import org.nizhal.bleparsers.ParseConfidence
import org.nizhal.bleparsers.ParsedAdvertisement
import org.nizhal.bleparsers.TrackerFamily

class IdentityLinkerTest {
    private fun appleAdv(fingerprint: String) = ParsedAdvertisement(
        family = TrackerFamily.APPLE_FINDMY, state = AccessoryState.SEPARATED,
        confidence = ParseConfidence.CONFIRMED, fingerprint = fingerprint, stableAddressHint = null,
    )

    private fun fhnUtpAdv(fingerprint: String) = ParsedAdvertisement(
        family = TrackerFamily.GOOGLE_FINDHUB, state = AccessoryState.UNWANTED_TRACKING_PROTECTION,
        confidence = ParseConfidence.CONFIRMED, fingerprint = fingerprint, stableAddressHint = "AA:BB:CC:DD:EE:FF",
    )

    @Test
    fun `same fingerprint stays same identity`() {
        val linker = IdentityLinker()
        val (k1, c1) = linker.ingest(appleAdv("fp-1"), 0.0, Location(1.0, 1.0))
        val (k2, c2) = linker.ingest(appleAdv("fp-1"), 10.0, Location(1.0, 1.0))
        assertEquals(k1, k2)
        assertEquals("confirmed", c1)
        assertEquals("confirmed", c2)
    }

    @Test
    fun `stable address hint is always confirmed and grouped`() {
        val linker = IdentityLinker()
        val (k1, c1) = linker.ingest(fhnUtpAdv("fp-a"), 0.0, Location(1.0, 1.0))
        val (k2, c2) = linker.ingest(fhnUtpAdv("fp-b"), 5.0, Location(1.0, 1.0))
        assertEquals(k1, k2)
        assertEquals("confirmed", c1)
        assertEquals("confirmed", c2)
    }

    @Test
    fun `rotation link within window and distance is heuristic`() {
        val linker = IdentityLinker(activeTimeoutS = 10.0, rotationLinkWindowS = 600.0, rotationLinkDistanceM = 50.0)
        val (k1, _) = linker.ingest(appleAdv("fp-old"), 0.0, Location(13.0, 80.0))
        val (k2, c2) = linker.ingest(appleAdv("fp-new"), 400.0, Location(13.0003, 80.0))
        assertEquals(k1, k2)
        assertEquals("heuristic", c2)
        assertTrue(linker.linkEvents.isNotEmpty())
        assertEquals("heuristic", linker.linkEvents[0].confidence)
    }

    @Test
    fun `rotation link rejected when too far`() {
        val linker = IdentityLinker(activeTimeoutS = 10.0, rotationLinkWindowS = 600.0, rotationLinkDistanceM = 50.0)
        val (k1, _) = linker.ingest(appleAdv("fp-old"), 0.0, Location(13.0, 80.0))
        val (k2, c2) = linker.ingest(appleAdv("fp-new"), 400.0, Location(13.05, 80.0))
        assertNotEquals(k1, k2)
        assertEquals("confirmed", c2)
    }

    @Test
    fun `rotation link rejected without location`() {
        val linker = IdentityLinker(activeTimeoutS = 10.0, rotationLinkWindowS = 600.0, rotationLinkDistanceM = 50.0)
        val (k1, _) = linker.ingest(appleAdv("fp-old"), 0.0, Location(13.0, 80.0))
        val (k2, _) = linker.ingest(appleAdv("fp-new"), 400.0, null)
        assertNotEquals(k1, k2)
    }

    @Test
    fun `identity cap is enforced`() {
        val linker = IdentityLinker(maxIdentities = 5, maxNewPerMinute = 1000)
        val keys = mutableSetOf<String>()
        for (i in 0 until 50) {
            val (k, _) = linker.ingest(appleAdv("fp-$i"), i.toDouble(), Location(i.toDouble(), 0.0))
            keys.add(k)
        }
        assertTrue(keys.size <= 6, "expected at most 6 real identities, got ${keys.size}")
    }

    @Test
    fun `new identity rate limit`() {
        val linker = IdentityLinker(maxIdentities = 10_000, maxNewPerMinute = 3)
        val keys = (0 until 10).map { linker.ingest(appleAdv("fp-$it"), 1.0, null).first }
        assertTrue(keys.any { it.endsWith(":overflow") })
    }

    @Test
    fun `reset clears all state`() {
        val linker = IdentityLinker()
        linker.ingest(appleAdv("fp-1"), 0.0, Location(1.0, 1.0))
        linker.reset()
        val (k1, c1) = linker.ingest(appleAdv("fp-1"), 1000.0, Location(1.0, 1.0))
        assertEquals("confirmed", c1) // treated as brand new, not a stale reactivation
        assertTrue(linker.linkEvents.isEmpty())
    }
}
