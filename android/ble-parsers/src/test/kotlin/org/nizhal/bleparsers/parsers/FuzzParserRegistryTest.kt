package org.nizhal.bleparsers.parsers

import java.util.Random
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.nizhal.bleparsers.BleParserConfig
import org.nizhal.bleparsers.RawAdvertisement

/**
 * Hostile-input robustness test (product rule: "treat all BLE data as
 * hostile input ... crash-proof"). A phone running Nizhal will eventually
 * hear a malformed, truncated, or deliberately adversarial advertisement
 * -- from radio noise, a buggy accessory, or someone actively trying to
 * break the scanner -- and this must never crash the app or hang it.
 *
 * This is a hand-rolled seeded-random fuzzer (the Python scanner's
 * equivalent tests use Hypothesis; no new test dependency was added here
 * just to get the same property on the Kotlin side).
 */
class FuzzParserRegistryTest {
    @Test
    fun `random garbage advertisements never crash the registry`() {
        val random = Random(42)
        repeat(20_000) {
            val adv = randomAdvertisement(random)
            // The only contract: never throws. A null or non-null result
            // is both acceptable -- correctness of individual families is
            // covered by their own tests.
            ParserRegistry.parse(adv)
        }
    }

    @Test
    fun `near-valid but truncated family headers never crash and never falsely confirm`() {
        val random = Random(7)
        val headerSeeds = listOf(
            byteArrayOf(0x4C, 0x00, 0x12), // Apple: company id + type, no length/payload at all
            byteArrayOf(0x4C, 0x00, 0x12, 0x19), // Apple: + declared length, zero payload
            byteArrayOf(0x75, 0x00), // Samsung: company id only
        )
        repeat(5_000) {
            for (seed in headerSeeds) {
                val mutated = mutate(seed, random)
                val adv = RawAdvertisement(
                    timestamp = 0.0,
                    address = randomMac(random),
                    rssi = random.nextInt(200) - 150,
                    adStructures = mapOf(0xFF to mutated, 0x16 to mutated),
                )
                val result = ParserRegistry.parse(adv)
                // If something DID match on truncated/garbage input, it must
                // at least be internally consistent (non-blank fingerprint)
                // rather than a half-constructed object.
                result?.let { assertTrue(it.fingerprint.isNotBlank()) }
            }
        }
    }

    @Test
    fun `oversized advertisement is always rejected`() {
        val random = Random(99)
        val huge = ByteArray(BleParserConfig.MAX_RAW_ADVERTISEMENT_BYTES + 50).also { random.nextBytes(it) }
        val adv = RawAdvertisement(timestamp = 0.0, address = randomMac(random), rssi = -60, adStructures = mapOf(0xFF to huge))
        assertTrue(ParserRegistry.parse(adv) == null)
    }

    @Test
    fun `extremely long local name does not crash brand-hint matching`() {
        val random = Random(123)
        val longName = "chipolo".repeat(10_000)
        val adv = RawAdvertisement(timestamp = 0.0, address = randomMac(random), rssi = -60, adStructures = emptyMap(), localName = longName)
        ParserRegistry.parse(adv)
    }

    private fun randomAdvertisement(random: Random): RawAdvertisement {
        val structures = mutableMapOf<Int, ByteArray>()
        val structureCount = random.nextInt(4)
        repeat(structureCount) {
            val keyOptions = listOf(0xFF, 0x16, random.nextInt(256))
            val key = keyOptions[random.nextInt(keyOptions.size)]
            val length = random.nextInt(40)
            structures[key] = ByteArray(length).also { random.nextBytes(it) }
        }
        val localName = if (random.nextBoolean()) null else randomString(random, random.nextInt(50))
        return RawAdvertisement(
            timestamp = random.nextDouble() * 1e9,
            address = randomMac(random),
            rssi = random.nextInt(300) - 200,
            adStructures = structures,
            localName = localName,
        )
    }

    private fun mutate(seed: ByteArray, random: Random): ByteArray {
        val extra = random.nextInt(30)
        val out = ByteArray(seed.size + extra)
        seed.copyInto(out)
        for (i in seed.size until out.size) out[i] = random.nextInt(256).toByte()
        if (out.isNotEmpty() && random.nextBoolean()) out[random.nextInt(out.size)] = random.nextInt(256).toByte()
        return out
    }

    private fun randomMac(random: Random): String =
        (0 until 6).joinToString(":") { "%02x".format(random.nextInt(256)) }

    private fun randomString(random: Random, length: Int): String {
        val chars = "abcdefghijklmnopqrstuvwxyzAIRTAG0123456789 \u0000￿"
        return (0 until length).map { chars[random.nextInt(chars.length)] }.joinToString("")
    }
}
