package com.sysadmindoc.alarmclock.data.references

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SavedReferencesTest {

    @Test
    fun `entries survive encode and decode in order`() {
        var list = SavedReferences.add(emptyList(), SavedReferenceType.NFC, name = "Kitchen", value = "04:A2:3B", id = "1")
        list = SavedReferences.add(list, SavedReferenceType.WIFI, name = "Home", value = "HomeNet", id = "2")
        list = SavedReferences.add(list, SavedReferenceType.BARCODE, name = "Coffee", value = "5901234123457", id = "3")

        val decoded = SavedReferences.decode(SavedReferences.encode(list))

        assertEquals(list, decoded)
        assertEquals(listOf("04a23b", "HomeNet", "5901234123457"), decoded.map { it.value })
        assertEquals(SavedReferenceType.NFC, decoded.first().referenceType)
    }

    @Test
    fun `nothing saved or a damaged value reads as an empty list`() {
        assertTrue(SavedReferences.decode("").isEmpty())
        assertTrue(SavedReferences.decode("not json").isEmpty())
        assertTrue(SavedReferences.decode("{\"type\":\"NFC\"}").isEmpty())
    }

    @Test
    fun `an empty list stores as the default`() {
        assertEquals("", SavedReferences.encode(emptyList()))
        assertEquals("", SavedReferences.encode(listOf(SavedReference(type = "NFC", value = " "))))
    }

    @Test
    fun `entries of an unknown type or with no value are dropped`() {
        val cleaned = SavedReferences.clean(
            listOf(
                SavedReference(id = "1", type = "LASER", name = "Pointer", value = "x"),
                SavedReference(id = "2", type = "BARCODE", name = "Empty", value = "   "),
                SavedReference(id = "3", type = "NFC", name = "  Front   door  ", value = "04 A1"),
                SavedReference(id = "3", type = "NFC", name = "Duplicate id", value = "04b2")
            )
        )

        assertEquals(listOf(SavedReference(id = "3", type = "NFC", name = "Front door", value = "04a1")), cleaned)
    }

    @Test
    fun `a value already saved for that type is not added twice`() {
        val list = SavedReferences.add(emptyList(), SavedReferenceType.NFC, name = "Kitchen", value = "04a1", id = "1")

        assertSame(list, SavedReferences.add(list, SavedReferenceType.NFC, name = "Again", value = "04:A1"))
        assertTrue(SavedReferences.contains(list, SavedReferenceType.NFC, "04 a1"))
        assertFalse(SavedReferences.contains(list, SavedReferenceType.BARCODE, "04a1"))
        // The same text is a different thing as another type.
        assertEquals(2, SavedReferences.add(list, SavedReferenceType.BARCODE, name = "", value = "04a1").size)
        // A blank value is never saved.
        assertSame(list, SavedReferences.add(list, SavedReferenceType.WIFI, name = "Nothing", value = " "))
    }

    @Test
    fun `new entries get distinct ids and capped names`() {
        var list = SavedReferences.add(emptyList(), SavedReferenceType.BARCODE, name = "n".repeat(200), value = "a")
        list = SavedReferences.add(list, SavedReferenceType.BARCODE, name = "", value = "b")

        assertEquals(2, list.map { it.id }.distinct().size)
        assertEquals(SavedReferences.MAX_NAME_CHARS, list.first().name.length)
        assertEquals("", list.last().name)
    }

    @Test
    fun `rename changes only the named entry`() {
        var list = SavedReferences.add(emptyList(), SavedReferenceType.NFC, name = "Kitchen", value = "04a1", id = "1")
        list = SavedReferences.add(list, SavedReferenceType.NFC, name = "Hall", value = "04b2", id = "2")

        val renamed = SavedReferences.rename(list, id = "2", name = "  Front hall ")

        assertEquals(listOf("Kitchen", "Front hall"), renamed.map { it.name })
        assertEquals(list.map { it.value }, renamed.map { it.value })
    }

    @Test
    fun `a removed entry can be put back where it was`() {
        var list = SavedReferences.add(emptyList(), SavedReferenceType.NFC, name = "A", value = "04a1", id = "1")
        list = SavedReferences.add(list, SavedReferenceType.NFC, name = "B", value = "04b2", id = "2")
        list = SavedReferences.add(list, SavedReferenceType.NFC, name = "C", value = "04c3", id = "3")

        val removal = requireNotNull(SavedReferences.remove(list, id = "2"))
        assertEquals(listOf("1", "3"), removal.remaining.map { it.id })

        val restored = SavedReferences.restore(removal.remaining, removal.entry, removal.index)
        assertEquals(list, restored)
        assertNull(SavedReferences.remove(list, id = "missing"))
        // Restoring something that is back already changes nothing.
        assertSame(restored, SavedReferences.restore(restored, removal.entry, removal.index))
    }

    @Test
    fun `entries are listed by type`() {
        var list = SavedReferences.add(emptyList(), SavedReferenceType.NFC, name = "A", value = "04a1")
        list = SavedReferences.add(list, SavedReferenceType.WIFI, name = "Home", value = "HomeNet")
        list = SavedReferences.add(list, SavedReferenceType.NFC, name = "B", value = "04b2")

        assertEquals(listOf("A", "B"), SavedReferences.ofType(list, SavedReferenceType.NFC).map { it.name })
        assertEquals(SavedReferenceType.WIFI, SavedReferenceType.forChallenge("WIFI_CONNECT"))
        assertNull(SavedReferenceType.forChallenge("MATH_EASY"))
    }
}
