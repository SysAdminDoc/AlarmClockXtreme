package com.sysadmindoc.alarmclock.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * F16: Simple photo similarity comparison using pixel histogram matching.
 *
 * Both bitmaps are scaled to 64x64 and compared per-channel histogram.
 * Returns a score from 0.0 (completely different) to 1.0 (identical).
 * No external library required.
 */
object PhotoMatcher {

    private const val THUMB_SIZE = 64
    private const val HISTOGRAM_BINS = 16

    /**
     * A picked photo's long side is decoded between this and twice this, or
     * at its own size when it's smaller.
     */
    private const val PICKED_TARGET_SIDE = 1024

    /**
     * Compare [captured] bitmap against the reference photo stored at [referenceUri].
     * @return similarity score 0.0–1.0
     */
    fun compare(context: Context, captured: Bitmap, referenceUri: String): Float {
        if (referenceUri.isBlank()) return 1f // No reference registered — always pass

        val refBitmap = loadReference(context, referenceUri) ?: return 1f

        val capturedThumb = Bitmap.createScaledBitmap(captured, THUMB_SIZE, THUMB_SIZE, true)
        val refThumb = Bitmap.createScaledBitmap(refBitmap, THUMB_SIZE, THUMB_SIZE, true)

        val score = try {
            val capturedHist = buildHistogram(capturedThumb)
            val refHist = buildHistogram(refThumb)
            histogramIntersection(capturedHist, refHist)
        } finally {
            // Free the intermediate thumbs and the loaded reference promptly so
            // a sequence of failed photo-match attempts doesn't accumulate large
            // bitmaps in the GC roots.
            if (capturedThumb !== captured) capturedThumb.recycle()
            if (refThumb !== refBitmap) refThumb.recycle()
            refBitmap.recycle()
        }
        return score
    }

    /**
     * Save a reference bitmap to filesDir for later retrieval. It's written
     * to its own temp file, synced, and moved over the old one in one step,
     * so a failed or interrupted replace keeps the alarm's previous reference
     * intact and two saves at once can't write into the same file.
     * @return absolute file path (URI) of the saved file
     */
    fun saveReference(context: Context, alarmId: Long, bitmap: Bitmap): String =
        saveNamedReference(context, "photo_match_$alarmId.jpg", bitmap)

    /** A photo saved in Settings for any alarm to pick lives here. */
    fun savedPhotoName(id: String): String = "$SAVED_PHOTO_PREFIX$id.jpg"

    /**
     * Dedicated subdirectory inside `filesDir` for all Photo Match reference
     * photos. Android Auto Backup (`data_extraction_rules.xml` / `backup_rules.xml`)
     * matches exact file or directory names (not filename prefixes), so keeping
     * references inside a single directory allows `<include domain="file" path="photo_match" />`
     * to actually back up and transfer them.
     */
    const val PHOTO_DIR_NAME = "photo_match"

    fun photoDir(context: Context): File =
        File(context.filesDir, PHOTO_DIR_NAME).apply { mkdirs() }

    /**
     * Deletes saved-photo files nothing names any more: the Settings list,
     * the template and every alarm are passed in [inUse]. Deleting an entry
     * keeps its file so Undo can bring it back, and this clears it later.
     */
    fun pruneSavedPhotos(context: Context, inUse: Set<String>) {
        val keep = inUse.filter { it.isNotBlank() }.map { File(it).name }.toSet()
        listOf(photoDir(context), context.filesDir).forEach { dir ->
            dir.listFiles()
                ?.filter { it.isFile && it.name.startsWith(SAVED_PHOTO_PREFIX) && it.name !in keep }
                ?.forEach { it.delete() }
        }
    }

    /** Deletes the template reference photo from both the current and legacy locations. */
    fun deleteTemplatePhoto(context: Context) {
        File(photoDir(context), TEMPLATE_PHOTO_FILE).delete()
        File(context.filesDir, TEMPLATE_PHOTO_FILE).delete()
    }

    /** [saveReference] for any file name in [photoDir]. */
    fun saveNamedReference(context: Context, name: String, bitmap: Bitmap): String {
        val dir = photoDir(context)
        val file = File(dir, name)
        val temp = File.createTempFile(name.substringBeforeLast('.'), ".tmp", dir)
        try {
            val written = FileOutputStream(temp).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out).also { if (it) out.fd.sync() }
            }
            check(written) { "JPEG compress failed" }
            Files.move(
                temp.toPath(), file.toPath(),
                StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE
            )
        } finally {
            temp.delete()
        }
        return file.absolutePath
    }

    /** The template for new alarms keeps its reference photo here, apart from any alarm's. */
    const val TEMPLATE_PHOTO_FILE = "photo_template.jpg"

    private const val SAVED_PHOTO_PREFIX = "photo_ref_"

    /**
     * Copies a reference photo in app storage to [name] in [photoDir], written
     * the same safe way [saveReference] writes. Null when [source] isn't a
     * file there.
     */
    fun copyReference(context: Context, source: String, name: String): String? {
        val from = File(source)
        if (!from.isFile) return null
        val dir = photoDir(context)
        val file = File(dir, name)
        if (from.canonicalPath == file.canonicalPath) return file.absolutePath
        val temp = File.createTempFile(name.substringBeforeLast('.'), ".tmp", dir)
        try {
            from.inputStream().use { input ->
                FileOutputStream(temp).use { out ->
                    input.copyTo(out)
                    out.fd.sync()
                }
            }
            Files.move(
                temp.toPath(), file.toPath(),
                StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE
            )
        } finally {
            temp.delete()
        }
        return file.absolutePath
    }

    /**
     * True when [uri] is a photo the alarm shares with something else, so
     * saving the alarm has to give it a copy of its own. Retaking that photo
     * or clearing the template would otherwise change or break this alarm,
     * and [compare] passes any photo when its reference is gone.
     */
    fun isSharedReference(context: Context, uri: String): Boolean {
        if (uri.isBlank()) return false
        val file = File(uri)
        val parentPath = file.parentFile?.canonicalPath ?: return false
        val inPhotoDir = parentPath == photoDir(context).canonicalPath ||
            parentPath == context.filesDir.canonicalPath
        if (!inPhotoDir) return false
        return file.name == TEMPLATE_PHOTO_FILE || file.name.startsWith(SAVED_PHOTO_PREFIX)
    }

    /** The alarm's own copy of a shared reference photo, or [uri] unchanged. */
    fun adoptForAlarm(context: Context, uri: String, alarmKey: Long): String {
        if (!isSharedReference(context, uri)) return uri
        return copyReference(context, uri, "photo_match_$alarmKey.jpg") ?: uri
    }

    /**
     * Reads a picked image for use as a reference: decoded at a fraction of
     * its size, so a huge photo can't run the app out of memory, and turned
     * upright from its EXIF orientation. Null when it can't be read.
     */
    fun decodePicked(context: Context, uri: Uri, targetSide: Int = PICKED_TARGET_SIDE): Bitmap? = try {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val longSide = maxOf(bounds.outWidth, bounds.outHeight)
        if (longSide <= 0) {
            null
        } else {
            var sample = 1
            while (longSide / (sample * 2) >= targetSide) sample *= 2
            val decoded = resolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
            }
            val orientation = runCatching {
                resolver.openInputStream(uri)?.use {
                    ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
                }
            }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL
            decoded?.let { upright(it, orientation) }
        }
    } catch (_: Exception) {
        null
    }

    private fun upright(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> matrix.apply { postRotate(90f); postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> matrix.apply { postRotate(270f); postScale(-1f, 1f) }
            else -> return bitmap
        }
        val turned = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (turned !== bitmap) bitmap.recycle()
        return turned
    }

    private fun loadReference(context: Context, referenceUri: String): Bitmap? {
        return try {
            // referenceUri is an absolute file path saved by saveReference()
            val file = File(referenceUri)
            if (file.exists()) {
                BitmapFactory.decodeFile(file.absolutePath)
            } else {
                BitmapFactory.decodeStream(context.contentResolver.openInputStream(Uri.parse(referenceUri)))
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun buildHistogram(bitmap: Bitmap): FloatArray {
        // 3 channels × HISTOGRAM_BINS bins each
        val hist = FloatArray(3 * HISTOGRAM_BINS)
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        val total = pixels.size.toFloat()

        for (pixel in pixels) {
            val r = (pixel shr 16 and 0xFF) * HISTOGRAM_BINS / 256
            val g = (pixel shr 8 and 0xFF) * HISTOGRAM_BINS / 256
            val b = (pixel and 0xFF) * HISTOGRAM_BINS / 256
            hist[r]++
            hist[HISTOGRAM_BINS + g]++
            hist[2 * HISTOGRAM_BINS + b]++
        }

        // Normalize
        for (i in hist.indices) hist[i] /= total
        return hist
    }

    /** Histogram intersection similarity: sum of min(a,b) per bin, normalized to [0,1] */
    private fun histogramIntersection(a: FloatArray, b: FloatArray): Float {
        var intersection = 0f
        for (i in a.indices) {
            intersection += minOf(a[i], b[i])
        }
        // Each channel sums to 1.0 when normalized, so 3 channels → max intersection = 3.0
        return (intersection / 3f).coerceIn(0f, 1f)
    }
}
