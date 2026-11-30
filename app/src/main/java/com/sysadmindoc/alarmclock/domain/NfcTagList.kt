package com.sysadmindoc.alarmclock.domain

/** One tag in an alarm's scan order. [id] is normalized; [name] is what the user calls it, or blank. */
data class NfcTag(val id: String, val name: String = "")

/** What one tag read means for an alarm that wants several tags in order. */
sealed interface NfcScanStep {
    /** The expected tag. [scanned] tags are done and more remain. */
    data class Next(val scanned: Int) : NfcScanStep

    /** The last tag in the list. */
    data object Done : NfcScanStep

    /** The tag accepted a moment ago, read again while the phone is still on it. */
    data object Repeat : NfcScanStep

    data object Wrong : NfcScanStep
}

/**
 * An alarm's NFC tags as an ordered list, kept in the existing `nfcTagId`
 * column so the database schema doesn't change.
 *
 * One entry per line, each `id` or `id<TAB>name`. A normalized id is letters
 * and digits only, and names are cleaned to a single line without tabs, so
 * neither separator can turn up inside an entry. A value saved before lists
 * existed is a single id on one line, which reads as a one tag list.
 */
object NfcTagList {
    const val MAX_TAGS = 10
    const val MAX_NAME_CHARS = 40

    private const val ENTRY_SEPARATOR = '\n'
    private const val NAME_SEPARATOR = '\t'
    private val CONTROL_OR_SPACE_RUN = Regex("[\\p{Cntrl}\\s]+")

    fun parse(raw: String): List<NfcTag> = raw.split(ENTRY_SEPARATOR)
        .mapNotNull { entry ->
            val id = NfcTagIds.normalize(entry.substringBefore(NAME_SEPARATOR))
            if (id.isEmpty()) {
                null
            } else {
                val name = if (NAME_SEPARATOR in entry) entry.substringAfter(NAME_SEPARATOR) else ""
                NfcTag(id, cleanName(name))
            }
        }
        .take(MAX_TAGS)

    fun encode(tags: List<NfcTag>): String = tags
        .mapNotNull { tag ->
            val id = NfcTagIds.normalize(tag.id)
            if (id.isEmpty()) return@mapNotNull null
            val name = cleanName(tag.name)
            if (name.isEmpty()) id else "$id$NAME_SEPARATOR$name"
        }
        .take(MAX_TAGS)
        .joinToString(ENTRY_SEPARATOR.toString())

    /** The stored form of [raw]: ids normalized, names cleaned, empty entries gone. */
    fun canonical(raw: String): String = encode(parse(raw))

    fun hasTags(raw: String): Boolean = parse(raw).isNotEmpty()

    /** One line, no tabs, runs of whitespace collapsed, capped. */
    fun cleanName(name: String): String =
        name.replace(CONTROL_OR_SPACE_RUN, " ").trim().take(MAX_NAME_CHARS).trim()

    /** [raw] with [tag] added at the end, or [raw] unchanged when the id is blank or the list is full. */
    fun add(raw: String, tag: NfcTag): String {
        val tags = parse(raw)
        if (NfcTagIds.normalize(tag.id).isEmpty() || tags.size >= MAX_TAGS) return raw
        return encode(tags + tag)
    }

    fun remove(raw: String, index: Int): String {
        val tags = parse(raw)
        if (index !in tags.indices) return raw
        return encode(tags.filterIndexed { i, _ -> i != index })
    }

    fun move(raw: String, from: Int, to: Int): String {
        val tags = parse(raw)
        if (from !in tags.indices || to !in tags.indices || from == to) return raw
        val reordered = tags.toMutableList()
        reordered.add(to, reordered.removeAt(from))
        return encode(reordered)
    }

    /**
     * Checks [tagId] against the next tag in [tags] after [scanned] have
     * been accepted. Only the next tag counts, so a list is walked in order.
     */
    fun scan(tags: List<NfcTag>, scanned: Int, tagId: String): NfcScanStep {
        val expected = tags.getOrNull(scanned) ?: return NfcScanStep.Wrong
        if (NfcTagIds.matches(tagId, expected.id)) {
            return if (scanned + 1 >= tags.size) NfcScanStep.Done else NfcScanStep.Next(scanned + 1)
        }
        val previous = tags.getOrNull(scanned - 1)
        if (previous != null && NfcTagIds.matches(tagId, previous.id)) return NfcScanStep.Repeat
        return NfcScanStep.Wrong
    }
}
