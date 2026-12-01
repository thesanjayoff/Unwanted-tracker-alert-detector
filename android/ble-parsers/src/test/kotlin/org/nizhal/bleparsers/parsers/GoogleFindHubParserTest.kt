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

class GoogleFindHubParserTest {
    private val parser = GoogleFindHubParser()

    private fun adv(data: ByteArray, address: String = "11:22:33:44:55:66") =
        RawAdvertisement(timestamp = 0.0, address = address, rssi = -55, adStructures = mapOf(0x16 to data))

    @Test
    fun `normal mode 160 bit`() {
        val eid = ByteArray(20) { it.toByte() }
        val data = byteArrayOf(0xAA.toByte(), 0xFE.toByte(), 0x40) + eid
        val a = adv(data)
        assertTrue(parser.matches(a))
        val result = parser.parse(a)
        assertNotNull(result)
        assertEquals(AccessoryState.UNKNOWN, result!!.state)
        assertNull(result.stableAddressHint) // address rotates in normal mode
    }

    @Test
    fun `utp mode is stable identity`() {
        val eid = ByteArray(20) { it.toByte() }
        val data = byteArrayOf(0xAA.toByte(), 0xFE.toByte(), 0x41) + eid
        val address = "99:88:77:66:55:44"
        val result = parser.parse(adv(data, address = address))
        assertNotNull(result)
        assertEquals(AccessoryState.UNWANTED_TRACKING_PROTECTION, result!!.state)
        assertEquals(ParseConfidence.CONFIRMED, result.confidence)
        assertEquals(address, result.stableAddressHint)
    }

    @Test
    fun `256 bit curve with hashed flags`() {
        val eid = ByteArray(32) { it.toByte() }
        val hashedFlags = 0b0_00_00001
        val data = byteArrayOf(0xAA.toByte(), 0xFE.toByte(), 0x41) + eid + byteArrayOf(hashedFlags.toByte())
        val result = parser.parse(adv(data))
        assertNotNull(result)
        assertTrue(result!!.experimentalFields.contains("hashed_flags_battery_bits"))
    }

    @Test
    fun `rejects bad uuid`() {
        val data = byteArrayOf(0x00, 0x00, 0x40) + ByteArray(20)
        assertFalse(parser.matches(adv(data)))
    }

    @Test
    fun `never throws on garbage`() {
        listOf(byteArrayOf(), byteArrayOf(0xAA.toByte(), 0xFE.toByte()), ByteArray(300)).forEach {
            val a = adv(it)
            parser.matches(a)
            parser.parse(a)
        }
    }
}
