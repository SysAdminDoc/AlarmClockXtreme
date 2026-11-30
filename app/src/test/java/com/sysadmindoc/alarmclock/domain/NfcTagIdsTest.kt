package com.sysadmindoc.alarmclock.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NfcTagIdsTest {

    @Test
    fun `an NFC Tools serial matches the bytes the phone reports`() {
        // Issue #67: the exact format the reporter pasted.
        assertTrue(NfcTagIds.matches("04a23b1c5d8000", "04:A2:3B:1C:5D:80:00"))
    }

    @Test
    fun `spaces, dashes, dots and 0x prefixes are only formatting`() {
        val scanned = "04a23b1c5d8000"
        listOf(
            "04 A2 3B 1C 5D 80 00",
            "04-a2-3b-1c-5d-80-00",
            "04.A2.3B.1C.5D.80.00",
            "0x04A23B1C5D8000",
            "0x04 0xA2 0x3B 0x1C 0x5D 0x80 0x00",
            "  04A23B1C5D8000\n",
            "4:A2:3B:1C:5D:80:0"
        ).forEach { typed ->
            assertTrue(typed, NfcTagIds.matches(scanned, typed))
        }
    }

    @Test
    fun `the reversed byte order some readers print still matches`() {
        assertTrue(NfcTagIds.matches("04a23b1c5d8000", "00:80:5D:1C:3B:A2:04"))
    }

    @Test
    fun `a different tag never matches`() {
        assertFalse(NfcTagIds.matches("04a23b1c5d8001", "04:A2:3B:1C:5D:80:00"))
        // Reversing only works byte for byte, never digit for digit.
        assertFalse(NfcTagIds.matches("04a23b", "b3:2a:40"))
        assertFalse(NfcTagIds.matches("04a23b", ""))
        assertFalse(NfcTagIds.matches("", ""))
    }

    @Test
    fun `bytes become lowercase hex with leading zeros`() {
        val bytes = byteArrayOf(0x04, 0xA2.toByte(), 0x00, 0xFF.toByte(), 0x0B)
        assertEquals("04a200ff0b", NfcTagIds.fromBytes(bytes))
    }

    @Test
    fun `display uses the NFC Tools style`() {
        assertEquals("04:A2:3B:1C", NfcTagIds.display("04a23b1c"))
        assertEquals("KITCHEN", NfcTagIds.display("kitchen"))
    }

    @Test
    fun `only whole hex bytes look like a tag id`() {
        assertTrue(NfcTagIds.looksLikeTagId("04:A2:3B"))
        assertFalse(NfcTagIds.looksLikeTagId("04A23"))
        assertFalse(NfcTagIds.looksLikeTagId("kitchen"))
        assertFalse(NfcTagIds.looksLikeTagId(""))
    }
}
