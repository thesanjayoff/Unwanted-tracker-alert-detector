package org.nizhal.bleparsers.parsers

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.nizhal.bleparsers.AccessoryState
import org.nizhal.bleparsers.ParseConfidence
import org.nizhal.bleparsers.RawAdvertisement

class AppleFindMyParserTest {
    private val parser = AppleFindMyParser()

    private fun adv(data: ByteArray, address: String = "AA:BB:CC:DD:EE:FF") =
        RawAdvertisement(timestamp = 0.0, address = address, rssi = -60, adStructures = mapOf(0xFF to data))

    @Test
    fun `matches header and parses`() {
        val key = ByteArray(22) { it.toByte() }
        val data = byteArrayOf(0x4C, 0x00, 0x12, 0x19, 0x10) + key + byteArrayOf(0x00)
        val a = adv(data)
        assertTrue(parser.matches(a))
        val result = parser.parse(a)
        assertNotNull(result)
        assertEquals(AccessoryState.SEPARATED, result!!.state)
        assertEquals(ParseConfidence.CONFIRMED, result.confidence)
        assertEquals(32, result.fingerprint.length)
    }

    @Test
    fun `key address consistency detected`() {
        val key = byteArrayOf(0x12, 0x34, 0x56, 0x78, 0x9A.toByte(), 0xBC.toByte()) + ByteArray(16) { it.toByte() }
        val maskedMac0 = ((key[0].toInt() and 0xFF) or 0b1100_0000)
        val address = (listOf(maskedMac0) + (1..5).map { key[it].toInt() and 0xFF })
            .joinToString(":") { "%02X".format(it) }
        val status = 0x10
        val data = byteArrayOf(0x4C, 0x00, 0x12, 0x19, status.toByte()) + key + byteArrayOf(0x00)
        val result = parser.parse(adv(data, address = address))
        assertNotNull(result)
        assertFalse(result!!.experimentalFields.contains("key_address_cross_check_failed"))
    }

    @Test
    fun `rejects wrong company id`() {
        val data = byteArrayOf(0x00, 0x00, 0x12, 0x19) + ByteArray(24)
        val a = adv(data)
        assertFalse(parser.matches(a))
        assertNull(parser.parse(a))
    }

    @Test
    fun `rejects truncated payload`() {
        val data = byteArrayOf(0x4C, 0x00, 0x12, 0x19, 0x10) + ByteArray(5)
        val a = adv(data)
        assertTrue(parser.matches(a)) // header alone matches
        assertNull(parser.parse(a)) // but parse must reject, not crash
    }

    @Test
    fun `never throws on garbage`() {
        listOf(byteArrayOf(), byteArrayOf(0x4C, 0x00), byteArrayOf(0x4C, 0x00, 0x12), ByteArray(300)).forEach {
            val a = adv(it)
            parser.matches(a)
            parser.parse(a) // must not throw
        }
    }
}
