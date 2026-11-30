package com.sysadmindoc.alarmclock.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NfcTagListTest {

    @Test
    fun `a single id saved before tag lists existed reads as a one tag list`() {
        assertEquals(listOf(NfcTag("04a23b1c5d8000")), NfcTagList.parse("04:A2:3B:1C:5D:80:00"))
        assertEquals(listOf(NfcTag("04a1b2c3")), NfcTagList.parse("  04A1B2C3 "))
        assertEquals(emptyList<NfcTag>(), NfcTagList.parse(""))
        assertEquals(emptyList<NfcTag>(), NfcTagList.parse("   "))
    }

    @Test
    fun `an ordered list with names survives encode and parse`() {
        val tags = listOf(
            NfcTag("04a23b1c5d8000", "Kitchen"),
            NfcTag("0011223344", ""),
            NfcTag("04a23b1c5d8000", "Kitchen again")
        )

        val encoded = NfcTagList.encode(tags)

        assertEquals(tags, NfcTagList.parse(encoded))
        // A one tag list without a name is stored exactly like a legacy id.
        assertEquals("04a1b2c3", NfcTagList.encode(listOf(NfcTag("04:A1:B2:C3"))))
    }

    @Test
    fun `ids are normalized and names cleaned when a list is made canonical`() {
        val raw = "04:A2:3B\tKitchen\n00 11 22\n\t  only a name  \n04-a2-3b\t  Hall\twith a tab  "

        val tags = NfcTagList.parse(raw)

        assertEquals(
            listOf(NfcTag("04a23b", "Kitchen"), NfcTag("001122"), NfcTag("04a23b", "Hall with a tab")),
            tags
        )
        assertEquals(NfcTagList.encode(tags), NfcTagList.canonical(raw))
        assertEquals(NfcTagList.canonical(raw), NfcTagList.canonical(NfcTagList.canonical(raw)))
    }

    @Test
    fun `a name can never break the list apart`() {
        val name = "Front\ndoor\twith\r\nbreaks"
        val encoded = NfcTagList.encode(listOf(NfcTag("04a1", name), NfcTag("04b2")))

        val parsed = NfcTagList.parse(encoded)

        assertEquals(2, parsed.size)
        assertEquals("Front door with breaks", parsed[0].name)
        assertEquals("04b2", parsed[1].id)
    }

    @Test
    fun `lists and names are capped`() {
        val many = (1..NfcTagList.MAX_TAGS + 5).map { NfcTag("%02x".format(it)) }
        assertEquals(NfcTagList.MAX_TAGS, NfcTagList.parse(NfcTagList.encode(many)).size)

        val longName = "n".repeat(200)
        val parsed = NfcTagList.parse(NfcTagList.encode(listOf(NfcTag("04a1", longName))))
        assertEquals(NfcTagList.MAX_NAME_CHARS, parsed.single().name.length)
    }

    @Test
    fun `a list with names but no ids has no tags`() {
        assertFalse(NfcTagList.hasTags("\tKitchen"))
        assertFalse(NfcTagList.hasTags(""))
        assertTrue(NfcTagList.hasTags("04a1"))
        assertTrue(NfcTagList.hasTags("04a1\tKitchen\n04b2"))
    }

    @Test
    fun `tags are added, removed and moved in place`() {
        var raw = NfcTagList.add("", NfcTag("04:A1", "Kitchen"))
        raw = NfcTagList.add(raw, NfcTag("04 B2", "Hall"))
        raw = NfcTagList.add(raw, NfcTag("04c3"))
        assertEquals(listOf("04a1", "04b2", "04c3"), NfcTagList.parse(raw).map { it.id })

        raw = NfcTagList.move(raw, from = 2, to = 0)
        assertEquals(listOf("04c3", "04a1", "04b2"), NfcTagList.parse(raw).map { it.id })

        raw = NfcTagList.remove(raw, index = 1)
        assertEquals(listOf(NfcTag("04c3"), NfcTag("04b2", "Hall")), NfcTagList.parse(raw))

        // Out of range requests change nothing, and a blank id is never added.
        assertEquals(raw, NfcTagList.remove(raw, index = 9))
        assertEquals(raw, NfcTagList.move(raw, from = 0, to = 9))
        assertEquals(raw, NfcTagList.add(raw, NfcTag("  :: ")))
    }

    @Test
    fun `scanning walks the list in order`() {
        val tags = listOf(NfcTag("04a1"), NfcTag("04b2"), NfcTag("04c3"))

        assertEquals(NfcScanStep.Next(1), NfcTagList.scan(tags, scanned = 0, tagId = "04a1"))
        assertEquals(NfcScanStep.Next(2), NfcTagList.scan(tags, scanned = 1, tagId = "04B2"))
        assertEquals(NfcScanStep.Done, NfcTagList.scan(tags, scanned = 2, tagId = "04c3"))
    }

    @Test
    fun `a tag out of order is wrong and the one just scanned is only a repeat`() {
        val tags = listOf(NfcTag("04a1"), NfcTag("04b2"), NfcTag("04c3"))

        assertEquals(NfcScanStep.Wrong, NfcTagList.scan(tags, scanned = 0, tagId = "04b2"))
        // Holding the phone on a tag reads it again; that's not a mistake.
        assertEquals(NfcScanStep.Repeat, NfcTagList.scan(tags, scanned = 1, tagId = "04a1"))
        // An earlier tag that isn't the last one scanned is a real mistake.
        assertEquals(NfcScanStep.Wrong, NfcTagList.scan(tags, scanned = 2, tagId = "04a1"))
        assertEquals(NfcScanStep.Wrong, NfcTagList.scan(emptyList(), scanned = 0, tagId = "04a1"))
    }

    @Test
    fun `the same tag twice in a row counts twice`() {
        val tags = listOf(NfcTag("04a1"), NfcTag("04a1"))

        assertEquals(NfcScanStep.Next(1), NfcTagList.scan(tags, scanned = 0, tagId = "04a1"))
        assertEquals(NfcScanStep.Done, NfcTagList.scan(tags, scanned = 1, tagId = "04a1"))
    }

    @Test
    fun `a scanned tag matches its list entry in reversed byte order too`() {
        val tags = listOf(NfcTag(NfcTagIds.normalize("00:80:5D:1C:3B:A2:04")))

        assertEquals(NfcScanStep.Done, NfcTagList.scan(tags, scanned = 0, tagId = "04a23b1c5d8000"))
    }
}
