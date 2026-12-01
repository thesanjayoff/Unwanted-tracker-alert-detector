package org.nizhal.bleparsers.parsers

import kotlin.random.Random
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.nizhal.bleparsers.RawAdvertisement
import org.nizhal.bleparsers.TrackerFamily

class ParserRegistryTest {
    @Test
    fun `dult generic matches uuid`() {
        val identifier = ByteArray(6) { it.toByte() }
        val data = byteArrayOf(0xB2.toByte(), 0xFC.toByte()) + identifier + byteArrayOf(0x00)
        val adv = RawAdvertisement(0.0, "00:00:00:00:00:00", -70, mapOf(0x16 to data))
        val result = ParserRegistry.parse(adv)
        assertNotNull(result)
        assertEquals(TrackerFamily.DULT_GENERIC, result!!.family)
    }

    @Test
    fun `samsung company id heuristic`() {
        val data = byteArrayOf(0x75, 0x00) + ByteArray(10)
        val adv = RawAdvertisement(0.0, "00:00:00:00:00:00", -70, mapOf(0xFF to data))
        val result = ParserRegistry.parse(adv)
        assertNotNull(result)
        assertEquals(TrackerFamily.SAMSUNG_SMARTTAG, result!!.family)
        assertTrue(result.experimentalFields.contains("no_public_byte_spec"))
    }

    @Test
    fun `tile name heuristic and brand hint overlay`() {
        val chipoloAdv = RawAdvertisement(0.0, "00:00:00:00:00:00", -70, emptyMap(), localName = "Chipolo ONE")
        // Chipolo alone (no Apple/Google header) should not be misidentified as Tile.
        assertNull(ParserRegistry.parse(chipoloAdv))

        val tileAdv = RawAdvertisement(0.0, "00:00:00:00:00:00", -70, emptyMap(), localName = "My Tile")
        val result = ParserRegistry.parse(tileAdv)
        assertNotNull(result)
        assertEquals(TrackerFamily.TILE, result!!.family)
    }

    @Test
    fun `unrecognized advertisement returns null`() {
        val adv = RawAdvertisement(0.0, "00:00:00:00:00:00", -70, mapOf(0x09 to "MyPhone".toByteArray()))
        assertNull(ParserRegistry.parse(adv))
    }

    @Test
    fun `oversized advertisement rejected`() {
        val data = byteArrayOf(0x4C, 0x00, 0x12, 0x19) + ByteArray(500)
        val adv = RawAdvertisement(0.0, "00:00:00:00:00:00", -70, mapOf(0xFF to data))
        assertNull(ParserRegistry.parse(adv))
    }

    // --- Fuzzing: malformed/hostile advertisements must never crash the
    // registry. Equivalent in spirit to the Python Hypothesis property
    // test (test_registry_and_misc_parsers.py), implemented here as a
    // large seeded-random sweep to avoid adding a new test dependency. ---
    @Test
    fun `registry never throws on arbitrary input`() {
        val rng = Random(42)
        repeat(5000) {
            val structCount = rng.nextInt(0, 6)
            val adStructures = (0 until structCount).associate {
                rng.nextInt(0, 256) to ByteArray(rng.nextInt(0, 65)) { rng.nextInt(0, 256).toByte() }
            }
            val localName = if (rng.nextBoolean()) {
                String(CharArray(rng.nextInt(0, 33)) { rng.nextInt(32, 127).toChar() })
            } else {
                null
            }
            val adv = RawAdvertisement(
                timestamp = 0.0,
                address = "DE:AD:BE:EF:00:00",
                rssi = rng.nextInt(-120, 1),
                adStructures = adStructures,
                localName = localName,
            )
            ParserRegistry.parse(adv) // must not throw
        }
    }
}
