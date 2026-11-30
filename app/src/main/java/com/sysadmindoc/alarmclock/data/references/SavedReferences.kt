package com.sysadmindoc.alarmclock.data.references

import com.squareup.moshi.JsonAdapter
import com.squareup.moshi.JsonClass
import com.squareup.moshi.JsonDataException
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.sysadmindoc.alarmclock.domain.NfcTagIds
import com.sysadmindoc.alarmclock.domain.NfcTagList
import java.io.IOException
import java.util.UUID

/** The kinds of thing a dismiss challenge checks that are worth keeping for other alarms. */
enum class SavedReferenceType(val challengeType: String) {
    NFC("NFC_SCAN"),
    BARCODE("BARCODE_SCAN"),
    WIFI("WIFI_CONNECT"),
    PHOTO("PHOTO_MATCH");

    companion object {
        fun forChallenge(challengeType: String): SavedReferenceType? =
            entries.firstOrNull { it.challengeType == challengeType }

        fun of(name: String): SavedReferenceType? = entries.firstOrNull { it.name == name }
    }
}

/**
 * A tag, code, network or photo saved under a name so any alarm can pick it.
 * [type] is a [SavedReferenceType] name, kept as text so a backup from a
 * newer build with a type this one doesn't know still reads (and drops it).
 * A PHOTO [value] is a file in app storage or a media store URI.
 */
@JsonClass(generateAdapter = true)
data class SavedReference(
    val id: String = "",
    val type: String = "",
    val name: String = "",
    val value: String = ""
)

val SavedReference.referenceType: SavedReferenceType?
    get() = SavedReferenceType.of(type)

/** The saved list, stored as JSON in one setting and carried whole in backups. */
object SavedReferences {
    const val MAX_NAME_CHARS = NfcTagList.MAX_NAME_CHARS
    const val MAX_ENTRIES = 200

    private const val MAX_BARCODE_CHARS = 512
    private const val MAX_WIFI_SSID_CHARS = 64
    private const val MAX_URI_CHARS = 2_048

    private val adapter: JsonAdapter<List<SavedReference>> = Moshi.Builder().build().adapter(
        Types.newParameterizedType(List::class.java, SavedReference::class.java)
    )

    /** What's saved, cleaned. Nothing saved or a damaged value reads as an empty list. */
    fun decode(json: String): List<SavedReference> {
        if (json.isBlank()) return emptyList()
        val parsed = try {
            adapter.fromJson(json)
        } catch (_: IOException) {
            null
        } catch (_: JsonDataException) {
            null
        }
        return clean(parsed.orEmpty())
    }

    /** An empty list stores as "", the setting's default, so an import with none leaves no trace. */
    fun encode(list: List<SavedReference>): String = clean(list).let { if (it.isEmpty()) "" else adapter.toJson(it) }

    /**
     * Drops entries of an unknown type, with no value, or repeating an id or a
     * value of the same type, and tidies the rest: names on one line and
     * capped, values trimmed and capped, tag ids in the form the app stores.
     */
    fun clean(list: List<SavedReference>): List<SavedReference> {
        val ids = HashSet<String>()
        val values = HashSet<Pair<SavedReferenceType, String>>()
        return list.mapNotNull { entry ->
            val type = entry.referenceType ?: return@mapNotNull null
            val value = cleanValue(type, entry.value)
            if (value.isEmpty()) return@mapNotNull null
            val id = entry.id.trim().ifEmpty { newId() }
            if (!ids.add(id) || !values.add(type to value)) return@mapNotNull null
            SavedReference(id = id, type = type.name, name = cleanName(entry.name), value = value)
        }.take(MAX_ENTRIES)
    }

    fun cleanName(name: String): String = NfcTagList.cleanName(name)

    fun cleanValue(type: SavedReferenceType, raw: String): String = when (type) {
        SavedReferenceType.NFC -> NfcTagIds.normalize(raw)
        SavedReferenceType.BARCODE -> raw.trim().take(MAX_BARCODE_CHARS)
        SavedReferenceType.WIFI -> raw.trim().take(MAX_WIFI_SSID_CHARS)
        SavedReferenceType.PHOTO -> raw.trim().take(MAX_URI_CHARS)
    }

    fun contains(list: List<SavedReference>, type: SavedReferenceType, value: String): Boolean {
        val cleaned = cleanValue(type, value)
        return cleaned.isNotEmpty() && list.any { it.type == type.name && it.value == cleaned }
    }

    /**
     * [list] with a new entry at the end, or [list] itself when the value is
     * blank, already saved for that type, or the list is full.
     */
    fun add(
        list: List<SavedReference>,
        type: SavedReferenceType,
        name: String,
        value: String,
        id: String = newId()
    ): List<SavedReference> {
        val cleaned = cleanValue(type, value)
        if (cleaned.isEmpty() || list.size >= MAX_ENTRIES || contains(list, type, cleaned)) return list
        return list + SavedReference(id = id, type = type.name, name = cleanName(name), value = cleaned)
    }

    fun rename(list: List<SavedReference>, id: String, name: String): List<SavedReference> =
        list.map { if (it.id == id) it.copy(name = cleanName(name)) else it }

    /** What [remove] took out, and where it was, so Undo can put it back. */
    data class Removal(val remaining: List<SavedReference>, val entry: SavedReference, val index: Int)

    fun remove(list: List<SavedReference>, id: String): Removal? {
        val index = list.indexOfFirst { it.id == id }
        if (index < 0) return null
        return Removal(remaining = list.filterIndexed { i, _ -> i != index }, entry = list[index], index = index)
    }

    /** [list] with [entry] back at [index], or [list] itself when it's there already. */
    fun restore(list: List<SavedReference>, entry: SavedReference, index: Int): List<SavedReference> {
        if (list.any { it.id == entry.id }) return list
        val at = index.coerceIn(0, list.size)
        return list.subList(0, at) + entry + list.subList(at, list.size)
    }

    fun ofType(list: List<SavedReference>, type: SavedReferenceType): List<SavedReference> =
        list.filter { it.type == type.name }

    private fun newId(): String = UUID.randomUUID().toString()
}
