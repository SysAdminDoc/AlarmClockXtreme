package com.sysadmindoc.alarmclock.util

import android.content.Context
import com.sysadmindoc.alarmclock.data.local.AlarmDao
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import com.sysadmindoc.alarmclock.data.references.SavedReferenceType
import com.sysadmindoc.alarmclock.data.references.SavedReferences
import com.sysadmindoc.alarmclock.data.references.referenceType
import com.sysadmindoc.alarmclock.data.template.NewAlarmTemplate
import java.io.File
import java.io.IOException

/**
 * Photo challenge references used to be saved straight into filesDir. Auto
 * Backup only takes the photo_match folder, so those photos never made it
 * into a backup or a phone transfer. This moves them into the folder and
 * points every alarm, saved photo and the new-alarm template at the copy.
 *
 * Each file is copied first, every stored path is rewritten, and only then
 * are the old files deleted. A run cut short anywhere leaves each path
 * naming a file that exists, and the next start finishes the job.
 */
object LegacyPhotoMigration {

    /** Set in `app_prefs` once nothing is left to move. */
    const val DONE_KEY = "photo_refs_in_folder"

    suspend fun run(context: Context, alarmDao: AlarmDao, preferences: PreferencesManager) {
        val moved = copyIntoFolder(context)
        if (moved.isEmpty()) return

        alarmDao.getAll().forEach { alarm ->
            val to = movedPath(context, alarm.photoMatchUri, moved)
            if (to != alarm.photoMatchUri) alarmDao.replacePhotoMatchUri(alarm.photoMatchUri, to)
        }
        preferences.update { settings ->
            settings.copy(
                newAlarmTemplate = movedTemplate(context, settings.newAlarmTemplate, moved),
                savedChallengeReferences = movedSavedPhotos(context, settings.savedChallengeReferences, moved)
            )
        }
        moved.keys.forEach { name -> File(context.filesDir, name).delete() }
    }

    internal fun isReferenceName(name: String): Boolean =
        name == PhotoMatcher.TEMPLATE_PHOTO_FILE ||
            (name.endsWith(".jpg") && (name.startsWith("photo_match_") || name.startsWith("photo_ref_")))

    /**
     * Copies every old reference in filesDir into the folder. Maps each old
     * file name to its copy's path. A file that couldn't be copied is left
     * out, so nothing that names it is rewritten and it stays where it is.
     */
    internal fun copyIntoFolder(context: Context): Map<String, String> =
        context.filesDir.listFiles().orEmpty()
            .filter { it.isFile && isReferenceName(it.name) }
            .mapNotNull { old ->
                try {
                    old.name to copyOne(context, old)
                } catch (_: IOException) {
                    null
                }
            }
            .toMap()

    /** The folder copy of [old]: the same name, or a numbered one when that name holds another photo. */
    private fun copyOne(context: Context, old: File): String {
        val dir = PhotoMatcher.photoDir(context)
        val stem = old.name.removeSuffix(".jpg")
        var n = 0
        while (true) {
            val name = if (n == 0) old.name else "${stem}_$n.jpg"
            val target = File(dir, name)
            if (!target.exists()) {
                return PhotoMatcher.copyReference(context, old.absolutePath, name)
                    ?: throw IOException("${old.name} went away")
            }
            if (sameBytes(old, target)) return target.absolutePath
            n++
        }
    }

    private fun sameBytes(a: File, b: File): Boolean =
        a.length() == b.length() && a.readBytes().contentEquals(b.readBytes())

    /** [path] pointed at its folder copy, or unchanged when it names nothing that moved. */
    internal fun movedPath(context: Context, path: String, moved: Map<String, String>): String {
        if (path.isBlank()) return path
        val file = File(path)
        val copy = moved[file.name] ?: return path
        val inRoot = try {
            file.parentFile?.canonicalPath == context.filesDir.canonicalPath
        } catch (_: IOException) {
            false
        }
        return if (inRoot) copy else path
    }

    private fun movedTemplate(context: Context, json: String, moved: Map<String, String>): String {
        val template = NewAlarmTemplate.decode(json) ?: return json
        val to = movedPath(context, template.photoMatchUri, moved)
        return if (to == template.photoMatchUri) json else NewAlarmTemplate.encode(template.copy(photoMatchUri = to))
    }

    private fun movedSavedPhotos(context: Context, json: String, moved: Map<String, String>): String {
        val saved = SavedReferences.decode(json)
        var changed = false
        val updated = saved.map { entry ->
            if (entry.referenceType != SavedReferenceType.PHOTO) return@map entry
            val to = movedPath(context, entry.value, moved)
            if (to == entry.value) entry else entry.copy(value = to).also { changed = true }
        }
        return if (changed) SavedReferences.encode(updated) else json
    }
}
