package com.sysadmindoc.alarmclock.data.repository

import android.content.Context
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.remote.HolidayApi
import com.sysadmindoc.alarmclock.data.remote.HolidayDto
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/**
 * F13: Caches public holiday data locally, one holiday per line in filesDir.
 * TTL: 7 days. Country and region come from the user's settings.
 *
 * Nager.Date lists every holiday any part of the country has. Only a public
 * holiday for the whole country counts, plus those of the region the user
 * picked. A day off for banks, schools or offices alone isn't one: an alarm
 * that stays silent on a working day is the worse mistake.
 *
 * Concurrency:
 * - All file reads/writes happen inside [mutex] so concurrent calls do not race
 *   on the cache file.
 * - An in-memory snapshot of the parsed rows is reused so that repeating
 *   alarms which probe many candidate dates (see [com.sysadmindoc.alarmclock.domain.AlarmScheduler.schedule])
 *   don't hit the disk on every iteration.
 */
@Singleton
class HolidayRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val holidayApi: HolidayApi,
    private val preferencesManager: PreferencesManager
) {
    // "v2" keeps regions and names. The first files held bare dates, with the
    // holidays of every region mixed in.
    private val cacheFile get() = File(context.filesDir, "holiday_cache_v2.txt")
    private val metaFile get() = File(context.filesDir, "holiday_cache_v2_meta.txt")
    private val cacheTtlMs = 7L * 24 * 60 * 60 * 1000  // 7 days
    private val mutex = Mutex()

    @Volatile private var memoryCacheCountry: String? = null
    @Volatile private var memoryCacheLoadedAt: Long = 0L
    @Volatile private var memoryCacheRows: List<CachedHoliday> = emptyList()
    // Which calendar years the in-memory snapshot actually covers. Without this
    // the fast path would answer "not a holiday" for a year that was never
    // fetched (the scheduler probes up to a year ahead), silently firing alarms
    // on holidays the user asked to skip.
    @Volatile private var memoryCacheYears: Set<Int> = emptySet()

    private data class CacheMeta(
        val countryCode: String = "",
        val fetchedAtMillis: Long = 0L,
        val coveredYears: Set<Int> = emptySet()
    )

    /** [regions] is empty for a holiday the whole country has. */
    private data class CachedHoliday(val date: String, val regions: Set<String>, val name: String)

    /** Returns true if [date] is a public holiday for the configured country and region. */
    suspend fun isHoliday(date: LocalDate): Boolean = holidayName(date) != null

    /** The local name of the public holiday on [date], or null on any other day. */
    suspend fun holidayName(date: LocalDate): String? {
        val settings = preferencesManager.getCurrentSettings()
        if (!settings.holidayAutoSkipEnabled || settings.holidayCountryCode.isBlank()) return null

        val country = settings.holidayCountryCode
        val region = settings.holidayRegionCode.takeIf { it.isNotBlank() }?.let { "$country-$it" }
        // Fast path: in-memory cache for the right country, not stale, AND the
        // queried year is actually covered by that snapshot.
        val now = System.currentTimeMillis()
        if (memoryCacheCountry == country &&
            (now - memoryCacheLoadedAt) <= cacheTtlMs &&
            date.year in memoryCacheYears
        ) {
            return memoryCacheRows.nameOn(date, region)
        }

        return mutex.withLock {
            ensureCacheValidLocked(country, date.year)
            // Reload memory snapshot from disk while still holding the lock.
            loadMemoryLocked(country)
            memoryCacheRows.nameOn(date, region)
        }
    }

    private fun List<CachedHoliday>.nameOn(date: LocalDate, region: String?): String? {
        val day = date.toString()
        return filter { it.date == day && (it.regions.isEmpty() || region in it.regions) }
            .minByOrNull { it.regions.size }
            ?.name
    }

    /**
     * Takes the files into memory. They still hold the country picked before
     * when fetching [country] failed, and those holidays aren't this one's.
     */
    private fun loadMemoryLocked(country: String) {
        val meta = readMetaLocked()
        val current = meta.countryCode == country
        memoryCacheRows = if (current) readCacheRowsLocked() else emptyList()
        memoryCacheYears = if (current) meta.coveredYears else emptySet()
        memoryCacheCountry = country
        memoryCacheLoadedAt = System.currentTimeMillis()
    }

    /** Refresh holiday data for the current year. Called by HolidaySyncWorker. */
    suspend fun refresh() {
        val settings = preferencesManager.getCurrentSettings()
        val countryCode = settings.holidayCountryCode
        if (countryCode.isBlank()) return

        val year = LocalDate.now().year
        mutex.withLock {
            fetchAndCacheLocked(countryCode, year)
            // Also pre-fetch next year in December
            if (LocalDate.now().monthValue == 12) {
                fetchAndCacheLocked(
                    countryCode = countryCode,
                    year = year + 1,
                    append = true,
                    coveredYears = setOf(year)
                )
            }
            loadMemoryLocked(countryCode)
        }
    }

    private suspend fun ensureCacheValidLocked(countryCode: String, year: Int) {
        val meta = readMetaLocked()
        val expired = System.currentTimeMillis() - meta.fetchedAtMillis > cacheTtlMs
        if (meta.countryCode != countryCode || expired || !cacheFile.exists()) {
            fetchAndCacheLocked(countryCode, year)
        } else if (year !in meta.coveredYears) {
            fetchAndCacheLocked(
                countryCode = countryCode,
                year = year,
                append = true,
                coveredYears = meta.coveredYears
            )
        }
    }

    private suspend fun fetchAndCacheLocked(
        countryCode: String,
        year: Int,
        append: Boolean = false,
        coveredYears: Set<Int> = emptySet()
    ) {
        try {
            val holidays = holidayApi.getPublicHolidays(year, countryCode)
            // The UK's New Year's Day names all four of its nations instead of
            // being marked as nationwide.
            val everyRegion = holidays.flatMap { it.counties.orEmpty() }.toSet().takeIf { it.size >= 3 }
            val fetched = holidays.filter { it.isPublic() }.map { it.toCached(everyRegion) }
            val rows = if (append && cacheFile.exists()) readCacheRowsLocked() + fetched else fetched
            cacheFile.writeText(
                rows.distinct().sortedBy { it.date }
                    .joinToString("\n") { "${it.date}\t${it.regions.sorted().joinToString(",")}\t${it.name}" }
            )
            deleteFirstCacheFiles()
            writeMetaLocked(
                CacheMeta(
                    countryCode = countryCode,
                    fetchedAtMillis = System.currentTimeMillis(),
                    coveredYears = coveredYears + year
                )
            )
        } catch (_: Exception) {
            // Keep stale cache on network failure — do not update meta timestamp
        }
    }

    private fun readMetaLocked(): CacheMeta {
        val raw = if (metaFile.exists()) runCatching { metaFile.readText() }.getOrDefault("") else ""
        val parts = raw.split("|")
        return CacheMeta(
            countryCode = parts.getOrNull(0).orEmpty(),
            fetchedAtMillis = parts.getOrNull(1)?.toLongOrNull() ?: 0L,
            coveredYears = parts.getOrNull(2)
                ?.split(",")
                ?.mapNotNull { it.trim().toIntOrNull() }
                ?.toSet()
                ?: emptySet()
        )
    }

    private fun writeMetaLocked(meta: CacheMeta) {
        metaFile.writeText(
            "${meta.countryCode}|${meta.fetchedAtMillis}|${meta.coveredYears.sorted().joinToString(",")}"
        )
    }

    /** A row without types comes from a source that lists public holidays only. */
    private fun HolidayDto.isPublic() = types == null || types.any { it.equals("Public", ignoreCase = true) }

    private fun HolidayDto.toCached(everyRegion: Set<String>?) = CachedHoliday(
        date = date,
        regions = counties.orEmpty().toSet().takeUnless { global == true || it == everyRegion }.orEmpty(),
        name = localName.ifBlank { name }.replace(Regex("\\s+"), " ").trim()
    )

    private fun readCacheRowsLocked(): List<CachedHoliday> = try {
        if (!cacheFile.exists()) emptyList()
        else cacheFile.readLines().mapNotNull { line ->
            val parts = line.split('\t')
            if (parts.size != 3) return@mapNotNull null
            CachedHoliday(
                date = parts[0],
                regions = parts[1].split(',').filter { it.isNotBlank() }.toSet(),
                name = parts[2]
            )
        }
    } catch (_: Exception) {
        emptyList()
    }

    private fun deleteFirstCacheFiles() {
        File(context.filesDir, "holiday_cache.txt").delete()
        File(context.filesDir, "holiday_cache_meta.txt").delete()
    }
}
