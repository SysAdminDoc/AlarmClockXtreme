package com.sysadmindoc.alarmclock.service

import android.content.Context
import android.util.Log
import com.sysadmindoc.alarmclock.BuildConfig
import com.yausername.youtubedl_android.YoutubeDL
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.zip.ZipInputStream
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject

/**
 * The yt-dlp file the youtubedl-android library runs.
 *
 * The library has an updater too, but GitHub often turns its bare requests
 * away and it never checks what it downloaded, so every update comes through
 * here: a release from GitHub, checked against that release's SHA-256 list and
 * put in the folder the library reads.
 */
internal class YtDlpEngine(
    private val context: Context,
    private val client: () -> OkHttpClient
) {
    // The library's own YoutubeDLUpdater.getYoutubeDLDir, which is private.
    private val dir by lazy { File(File(context.noBackupFilesDir, YoutubeDL.baseName), YoutubeDL.ytdlpDirName) }
    val file: File by lazy { File(dir, YoutubeDL.ytdlpBin) }

    @Volatile
    private var lastRead: Triple<Long, Long, String?>? = null

    /**
     * The version written in the file itself, digits only. The library only
     * knows the version of an engine it downloaded, never of the bundled one.
     */
    fun version(): String? {
        val modified = file.lastModified()
        val size = file.length()
        lastRead?.takeIf { it.first == modified && it.second == size }?.let { return it.third }
        // A Python zip app: one line that names the interpreter, then a zip. Read as
        // a stream, since a zip file reader may insist on the zip coming first.
        val version = runCatching {
            file.inputStream().buffered().use { input ->
                while (input.read().let { it != -1 && it != '\n'.code }) Unit
                val zip = ZipInputStream(input)
                generateSequence { zip.nextEntry }.first { it.name == "yt_dlp/version.py" }
                zip.bufferedReader().readText()
            }
        }.getOrNull()?.let { VERSION_LINE.find(it)?.groupValues?.get(1) }
        lastRead = Triple(modified, size, version)
        return version
    }

    /** Puts GitHub's latest stable release in place. False when it's the one already there. */
    fun update(): Boolean {
        val release = JSONObject(
            get(LATEST_RELEASE, "GitHub API", accept = "application/vnd.github.v3+json") { it.body.string() }
        )
        val tag = release.optString("tag_name", "").trim()
        val current = version()
        if (tag.isNotBlank() && tag == current) return false

        val assets = release.getJSONArray("assets")
        val urls = (0 until assets.length()).map(assets::getJSONObject)
            .associate { it.getString("name") to it.getString("browser_download_url") }
        val engineUrl = urls[ENGINE_ASSET]?.takeIf(PlayYouTubeAudioDownloader::isAllowedReleaseAssetUrl)
            ?: throw IllegalStateException("No verified yt-dlp asset found in release $tag")
        val sumsUrl = urls[SUMS_ASSET]?.takeIf(PlayYouTubeAudioDownloader::isAllowedReleaseAssetUrl)
            ?: throw IllegalStateException("No SHA2-256SUMS asset found in release $tag")

        val expected = PlayYouTubeAudioDownloader.parseSha256ForAsset(
            get(sumsUrl, "Checksum download") { it.body.string() },
            ENGINE_ASSET
        ) ?: throw IllegalStateException("SHA2-256SUMS missing yt-dlp entry for release $tag")
        val bytes = get(engineUrl, "Asset download") { response ->
            check(response.body.contentLength() <= MAX_BYTES) { "yt-dlp asset exceeds size limit" }
            response.body.bytes()
        }
        check(bytes.size <= MAX_BYTES) { "yt-dlp asset exceeds size limit" }
        if (!PlayYouTubeAudioDownloader.sha256Hex(bytes).equals(expected, ignoreCase = true)) {
            throw SecurityException("yt-dlp SHA-256 verification failed for release $tag")
        }

        replaceWith(bytes)
        Log.i(TAG, "Engine updated: $current -> $tag (${bytes.size / 1024} KB)")
        return true
    }

    /** Back to the engine that came with the app. */
    fun restoreBundled() {
        file.delete()
        YoutubeDL.getInstance().init_ytdlp(context, dir)
    }

    /** Until 1.17.0 updates were saved here, where nothing read them. */
    fun deleteUnreadCopies() {
        File(context.dataDir, "app_${YoutubeDL.baseName}").deleteRecursively()
    }

    private fun replaceWith(bytes: ByteArray) {
        dir.mkdirs()
        val temp = File.createTempFile("yt-dlp-update-", ".tmp", dir)
        try {
            temp.writeBytes(bytes)
            Files.move(
                temp.toPath(),
                file.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE
            )
        } finally {
            temp.delete()
        }
    }

    private fun <T> get(url: String, what: String, accept: String? = null, read: (Response) -> T): T {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "AlarmClockXtreme/${BuildConfig.VERSION_NAME}")
            .apply { if (accept != null) header("Accept", accept) }
            .build()
        return client().newCall(request).execute().use { response ->
            check(response.isSuccessful) { "$what returned ${response.code}" }
            read(response)
        }
    }

    private companion object {
        const val TAG = "YtDlpEngine"
        const val LATEST_RELEASE = "https://api.github.com/repos/yt-dlp/yt-dlp/releases/latest"
        const val ENGINE_ASSET = "yt-dlp"
        const val SUMS_ASSET = "SHA2-256SUMS"
        const val MAX_BYTES = 20L * 1024 * 1024
        val VERSION_LINE = Regex("""__version__ = ['"]([0-9.]+)['"]""")
    }
}
