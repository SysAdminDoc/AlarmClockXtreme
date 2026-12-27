package com.sysadmindoc.alarmclock.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

/**
 * Vacation days as they're picked, turned into the first and last instant the
 * settings hold. The date picker answers in UTC midnights. Those used to be
 * stored as they came, so in New York a trip from Dec 24 to 28 ran from the
 * evening of the 23rd to the evening of the 27th.
 */
object VacationDates {
    private const val DAY_MILLIS = 24 * 60 * 60 * 1000L
    private const val DEFAULT_LENGTH_DAYS = 7L

    data class Window(val startMillis: Long, val endMillis: Long)

    /** From the first moment of [first] to the last moment of [last]. */
    fun window(first: LocalDate, last: LocalDate, zone: ZoneId = ZoneId.systemDefault()) = Window(
        startMillis = first.atStartOfDay(zone).toInstant().toEpochMilli(),
        endMillis = last.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1
    )

    fun dayOf(millis: Long, zone: ZoneId = ZoneId.systemDefault()): LocalDate? =
        millis.takeIf { it > 0 }?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }

    fun toPicker(day: LocalDate): Long = day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    fun fromPicker(millis: Long): LocalDate =
        Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()

    /** A new first day moves the whole trip, so its last day can't end up before it. */
    fun withFirstDay(
        startMillis: Long,
        endMillis: Long,
        first: LocalDate,
        zone: ZoneId = ZoneId.systemDefault()
    ): Window {
        val oldFirst = dayOf(startMillis, zone)
        val oldLast = dayOf(endMillis, zone)
        val length = if (oldFirst != null && oldLast != null && !oldLast.isBefore(oldFirst)) {
            ChronoUnit.DAYS.between(oldFirst, oldLast)
        } else {
            DEFAULT_LENGTH_DAYS
        }
        return window(first, first.plusDays(length), zone)
    }

    /** Null when [last] comes before the first day. With no first day yet, the trip starts today. */
    fun withLastDay(
        startMillis: Long,
        last: LocalDate,
        zone: ZoneId = ZoneId.systemDefault(),
        today: LocalDate = LocalDate.now(zone)
    ): Window? {
        val first = dayOf(startMillis, zone) ?: today
        return if (last.isBefore(first)) null else window(first, last, zone)
    }

    /** What switching vacation on uses: the saved days, or a week from today once those are over. */
    fun forSwitchingOn(
        startMillis: Long,
        endMillis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        nowMillis: Long = System.currentTimeMillis()
    ): Window {
        if (startMillis in 1 until endMillis && endMillis >= nowMillis) return Window(startMillis, endMillis)
        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        return window(today, today.plusDays(DEFAULT_LENGTH_DAYS), zone)
    }

    /**
     * Reads a window saved, or backed up, before the picked days were turned
     * into local ones. An exact UTC midnight can only have come straight from
     * the picker: a last day saved since ends a millisecond short of midnight.
     */
    fun repair(startMillis: Long, endMillis: Long, zone: ZoneId = ZoneId.systemDefault()): Window = Window(
        startMillis = if (isPickerValue(startMillis)) {
            window(fromPicker(startMillis), fromPicker(startMillis), zone).startMillis
        } else {
            startMillis
        },
        endMillis = if (isPickerValue(endMillis)) {
            window(fromPicker(endMillis), fromPicker(endMillis), zone).endMillis
        } else {
            endMillis
        }
    )

    /**
     * The same days and times of day in [zone], for a window saved while the
     * phone was in [savedIn]. A trip picked before a flight still runs from
     * midnight to midnight at the destination. A window saved before the zone
     * was kept has no [savedIn] and stays as it is.
     */
    fun follow(
        startMillis: Long,
        endMillis: Long,
        savedIn: ZoneId?,
        zone: ZoneId = ZoneId.systemDefault()
    ): Window {
        if (savedIn == null || savedIn == zone) return Window(startMillis, endMillis)
        fun moved(millis: Long) = if (millis <= 0) {
            millis
        } else {
            Instant.ofEpochMilli(millis).atZone(savedIn).toLocalDateTime().atZone(zone).toInstant().toEpochMilli()
        }
        return Window(moved(startMillis), moved(endMillis))
    }

    private fun isPickerValue(millis: Long) = millis > 0 && millis % DAY_MILLIS == 0L
}
