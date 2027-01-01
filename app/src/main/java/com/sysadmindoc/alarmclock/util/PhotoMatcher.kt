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
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

/**
 * F16: Photo Match. Both pictures are scaled to 64x64 and scored 0.0 to 1.0 on
 * layout (where the picture gets lighter or darker) and on color (the hue
 * mix), so passing means standing at that spot, not finding something the same
 * color. Comparing color histograms alone let a beige wall pass for a beige
 * kitchen and failed the right spot in dimmer light.
 */
object PhotoMatcher {

    /** The ringing screen accepts a capture scoring at least this. */
    const val MATCH_THRESHOLD = 0.65f

    private const val THUMB_SIZE = 64

    // Layout and color settings. Tuned on synthetic rooms (PhotoMatcherTest)
    // and on the Windows stock wallpapers: 124 of 126 copies lit at half and a
    // third, warmer, shifted 4 and 8 percent or turned 3 degrees still passed,
    // and 1 of 153 pairs of different pictures did (two abstract wallpapers
    // with the same composition). The color-histogram score it replaced passed
    // 26 of those 153 pairs.
    // Through the camera on an Android 16 emulator (its virtual room), the saved
    // spot scored 0.82 to 0.83 in full, half and a third of the light and 0.70
    // under a warm lamp. The other views of that room scored 0.48 at most.
    private const val LAYOUT_WEIGHT = 0.6f
    private const val LAYOUT_GRID = 7
    private val LAYOUT_SCALES = doubleArrayOf(0.9, 1.0)
    private const val LAYOUT_MAX_SHIFT = 8
    private const val LAYOUT_SHIFT_STEP = 2
    private const val LAYOUT_CHANCE = 0.5
    private const val STEP_DEADBAND_SHARE = 0.5
    private const val MIN_STEP_DEADBAND = 1.5
    private const val HUE_BINS = 10
    private const val DARK_SUM = 24
    private const val MIN_LIT_SHARE = 0.05

    /**
     * A picked photo's long side is decoded between this and twice this, or
     * at its own size when it's smaller.
     */
    private const val PICKED_TARGET_SIDE = 1024

    /**
     * Whether the reference photo at [referenceUri] is there and opens as a
     * picture. Nothing can match one that doesn't, so the ringing screen asks
     * first and gives another challenge.
     */
    fun canRead(context: Context, referenceUri: String): Boolean {
        if (referenceUri.isBlank()) return false
        val file = File(referenceUri)
        val uri = if (file.exists()) Uri.fromFile(file) else Uri.parse(referenceUri)
        val small = decodePicked(context, uri, targetSide = THUMB_SIZE) ?: return false
        small.recycle()
        return true
    }

    /**
     * Compare [captured] bitmap against the reference photo stored at [referenceUri].
     * @return similarity score 0.0–1.0, 0 when there is no reference to match
     */
    fun compare(context: Context, captured: Bitmap, referenceUri: String): Float {
        if (referenceUri.isBlank()) return 0f

        val refBitmap = loadReference(context, referenceUri) ?: return 0f

        val capturedThumb = Bitmap.createScaledBitmap(captured, THUMB_SIZE, THUMB_SIZE, true)
        val refThumb = Bitmap.createScaledBitmap(refBitmap, THUMB_SIZE, THUMB_SIZE, true)

        val score = try {
            similarity(pixelsOf(capturedThumb), pixelsOf(refThumb))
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
     * or clearing the template would otherwise change or break this alarm.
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

    private fun pixelsOf(bitmap: Bitmap): IntArray =
        IntArray(bitmap.width * bitmap.height).also {
            bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        }

    /**
     * How alike two [THUMB_SIZE] square thumbnails (ARGB, row by row) are,
     * 0 to 1. Mostly layout, so a different spot with the same mix of colors
     * fails, and partly color. Neither part minds the light: layout compares
     * brightness steps against the picture's own contrast, and color uses
     * each pixel's hue mix, not its brightness.
     */
    internal fun similarity(captured: IntArray, reference: IntArray): Float {
        val layout = layoutSimilarity(captured, reference)
        val color = colorSimilarity(captured, reference)
        return (LAYOUT_WEIGHT * layout + (1f - LAYOUT_WEIGHT) * color).coerceIn(0f, 1f)
    }

    /**
     * Compares where the picture gets brighter or darker between neighboring
     * cells of a [LAYOUT_GRID] grid. The capture is tried at small shifts and
     * a slight zoom, since nobody holds the phone exactly where they did.
     * Scaled so a chance match reads 0.
     */
    internal fun layoutSimilarity(captured: IntArray, reference: IntArray): Float {
        val referenceSteps = brightnessSteps(luminance(reference), 0, 0, 1.0)
        val capturedLuma = luminance(captured)
        var best = 0.0
        for (scale in LAYOUT_SCALES) {
            for (dy in -LAYOUT_MAX_SHIFT..LAYOUT_MAX_SHIFT step LAYOUT_SHIFT_STEP) {
                for (dx in -LAYOUT_MAX_SHIFT..LAYOUT_MAX_SHIFT step LAYOUT_SHIFT_STEP) {
                    val agreement = stepAgreement(brightnessSteps(capturedLuma, dx, dy, scale), referenceSteps)
                    if (agreement > best) best = agreement
                }
            }
        }
        return ((best - LAYOUT_CHANCE) / (1.0 - LAYOUT_CHANCE)).coerceIn(0.0, 1.0).toFloat()
    }

    private fun luminance(pixels: IntArray): DoubleArray = DoubleArray(pixels.size) { i ->
        val p = pixels[i]
        0.299 * (p shr 16 and 0xFF) + 0.587 * (p shr 8 and 0xFF) + 0.114 * (p and 0xFF)
    }

    /**
     * +1, -1 or 0 for each step to the right and each step down between grid
     * cells, read from [luma] moved by [dx], [dy] and zoomed by [scale] about
     * the center. A step smaller than half the picture's average step is 0,
     * so flat areas and sensor noise say nothing.
     */
    private fun brightnessSteps(luma: DoubleArray, dx: Int, dy: Int, scale: Double): IntArray {
        val side = THUMB_SIZE
        val center = (side - 1) / 2.0
        val source = IntArray(side) { i -> round(center + (i - center) * scale).toInt() }
        val cells = DoubleArray(LAYOUT_GRID * LAYOUT_GRID)
        for (gy in 0 until LAYOUT_GRID) {
            val y0 = gy * side / LAYOUT_GRID
            val y1 = (gy + 1) * side / LAYOUT_GRID
            for (gx in 0 until LAYOUT_GRID) {
                val x0 = gx * side / LAYOUT_GRID
                val x1 = (gx + 1) * side / LAYOUT_GRID
                var sum = 0.0
                for (y in y0 until y1) {
                    val sy = (source[y] + dy).coerceIn(0, side - 1)
                    for (x in x0 until x1) {
                        sum += luma[sy * side + (source[x] + dx).coerceIn(0, side - 1)]
                    }
                }
                cells[gy * LAYOUT_GRID + gx] = sum / ((y1 - y0) * (x1 - x0))
            }
        }
        val steps = DoubleArray(2 * LAYOUT_GRID * (LAYOUT_GRID - 1))
        var k = 0
        for (y in 0 until LAYOUT_GRID) for (x in 0 until LAYOUT_GRID - 1) {
            steps[k++] = cells[y * LAYOUT_GRID + x + 1] - cells[y * LAYOUT_GRID + x]
        }
        for (y in 0 until LAYOUT_GRID - 1) for (x in 0 until LAYOUT_GRID) {
            steps[k++] = cells[(y + 1) * LAYOUT_GRID + x] - cells[y * LAYOUT_GRID + x]
        }
        val band = max(steps.sumOf { abs(it) } / steps.size * STEP_DEADBAND_SHARE, MIN_STEP_DEADBAND)
        return IntArray(steps.size) { i ->
            when {
                steps[i] > band -> 1
                steps[i] < -band -> -1
                else -> 0
            }
        }
    }

    /** Share of the steps either picture has that both agree on; 1 when both are flat. */
    private fun stepAgreement(a: IntArray, b: IntArray): Double {
        var counted = 0
        var agree = 0
        for (i in a.indices) {
            if (a[i] == 0 && b[i] == 0) continue
            counted++
            if (a[i] == b[i]) agree++
        }
        return if (counted == 0) 1.0 else agree.toDouble() / counted
    }

    /**
     * Overlap of the two pictures' hue mixes: each pixel's share of red and
     * green in r+g+b, so dimming changes nothing. Near-black pixels have no
     * reliable hue and are left out; a picture that's nearly all black
     * scores a neutral 0.5.
     */
    internal fun colorSimilarity(captured: IntArray, reference: IntArray): Float {
        val a = hueMix(captured) ?: return 0.5f
        val b = hueMix(reference) ?: return 0.5f
        var overlap = 0.0
        for (i in a.indices) overlap += min(a[i], b[i])
        return overlap.toFloat().coerceIn(0f, 1f)
    }

    private fun hueMix(pixels: IntArray): DoubleArray? {
        val bins = DoubleArray(HUE_BINS * HUE_BINS)
        var counted = 0
        for (p in pixels) {
            val r = p shr 16 and 0xFF
            val g = p shr 8 and 0xFF
            val sum = r + g + (p and 0xFF)
            if (sum < DARK_SUM) continue
            val rc = min(HUE_BINS - 1, r * HUE_BINS / sum)
            val gc = min(HUE_BINS - 1, g * HUE_BINS / sum)
            bins[rc * HUE_BINS + gc]++
            counted++
        }
        if (counted < pixels.size * MIN_LIT_SHARE) return null
        for (i in bins.indices) bins[i] /= counted.toDouble()
        return bins
    }
}
