package com.sysadmindoc.alarmclock.service

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.sysadmindoc.alarmclock.data.preferences.PreferencesManager
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

/** YouTube engine updates end up in the file the library runs. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = Application::class)
class YtDlpEngineTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val preferences = PreferencesManager(context)

    // Asked of the library itself, so a path we get wrong can't agree with itself.
    private val libraryFile = File(
        ReflectionHelpers.callInstanceMethod<File>(
            ReflectionHelpers.getStaticField<Any>(
                Class.forName("com.yausername.youtubedl_android.YoutubeDLUpdater"),
                "INSTANCE"
            ),
            "getYoutubeDLDir",
            ClassParameter.from(Context::class.java, context)
        ),
        "yt-dlp"
    )

    private val requested = mutableListOf<String>()
    private val latest = engineBytes("2026.12.12")
    private var publishedSum = sha256(latest)

    private val downloader = PlayYouTubeAudioDownloader(context, preferences).apply {
        engine = YtDlpEngine(context) { releaseServer() }
        markInitialized()
    }

    @Before
    fun installOldEngine() {
        libraryFile.parentFile!!.mkdirs()
        libraryFile.writeBytes(engineBytes("2025.11.12"))
    }

    @After
    fun removeEngine() {
        libraryFile.parentFile!!.deleteRecursively()
    }

    @Test
    fun `an update replaces the engine the library runs`() {
        runBlocking {
            val result = downloader.updateEngine().getOrThrow()

            assertArrayEquals(latest, libraryFile.readBytes())
            assertEquals(YouTubeEngineUpdateState.Updated, result.state)
            assertEquals("2025.11.12", result.beforeVersionName)
            assertEquals("2026.12.12", result.afterVersionName)
            assertEquals("2026.12.12", downloader.engineVersionName())
            val saved = preferences.settings.first()
            assertEquals("2026.12.12", saved.ytEngineActiveVersion)
            assertEquals("updated", saved.ytEngineLastUpdateStatus)
            assertEquals("", saved.ytEngineLastFailureReason)
            assertEquals(
                "no half-written download left",
                listOf("yt-dlp"),
                libraryFile.parentFile!!.list()!!.toList()
            )
        }
    }

    @Test
    fun `a download that doesn't match its checksum changes nothing`() {
        runBlocking {
            val before = libraryFile.readBytes()
            publishedSum = sha256("something else".toByteArray())

            val result = downloader.updateEngine()

            assertTrue(result.exceptionOrNull() is SecurityException)
            assertArrayEquals(before, libraryFile.readBytes())
            assertEquals("2025.11.12", downloader.engineVersionName())
            assertEquals("failed", preferences.settings.first().ytEngineLastUpdateStatus)
        }
    }

    @Test
    fun `the release already installed isn't downloaded again`() {
        runBlocking {
            libraryFile.writeBytes(latest)

            val result = downloader.updateEngine().getOrThrow()

            assertEquals(YouTubeEngineUpdateState.AlreadyCurrent, result.state)
            assertEquals(listOf("latest"), requested)
        }
    }

    @Test
    fun `reset brings back the engine that came with the app`() {
        runBlocking {
            downloader.updateEngine().getOrThrow()

            downloader.resetEngine().getOrThrow()

            val bundled = context.resources
                .openRawResource(com.yausername.youtubedl_android.R.raw.ytdlp)
                .use { it.readBytes() }
            assertArrayEquals(bundled, libraryFile.readBytes())
            val version = downloader.engineVersionName().orEmpty()
            assertTrue("version was \"$version\"", Regex("""\d{4}\.\d{2}\.\d{2}""").matches(version))
            assertEquals(version, preferences.settings.first().ytEngineActiveVersion)
        }
    }

    @Test
    fun `an engine that can't be read has no version`() {
        libraryFile.writeBytes("not a zip".toByteArray())

        assertNull(downloader.engineVersionName())
    }

    @Test
    fun `updates saved in the old unread folder are cleared away`() {
        val unread = File(context.getDir("youtubedl-android", Context.MODE_PRIVATE), "yt-dlp/yt-dlp")
        unread.parentFile!!.mkdirs()
        unread.writeBytes(latest)

        downloader.engine.deleteUnreadCopies()

        assertFalse(unread.exists())
        assertTrue(libraryFile.exists())
    }

    private fun releaseServer() = OkHttpClient.Builder().addInterceptor { chain ->
        val name = chain.request().url.pathSegments.last()
        requested += name
        val body = when (name) {
            "latest" -> """{"tag_name":"2026.12.12","assets":[${asset("yt-dlp")},${asset("SHA2-256SUMS")}]}"""
                .toByteArray()
            "SHA2-256SUMS" -> "$publishedSum  yt-dlp\n".toByteArray()
            "yt-dlp" -> latest
            else -> error("unexpected request for $name")
        }
        Response.Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(body.toResponseBody())
            .build()
    }.build()

    private fun asset(name: String) =
        """{"name":"$name","browser_download_url":"https://github.com/yt-dlp/yt-dlp/releases/download/2026.12.12/$name"}"""

    /** Laid out like the real one: an interpreter line, then a zip. */
    private fun engineBytes(version: String): ByteArray {
        val zip = ByteArrayOutputStream()
        ZipOutputStream(zip).use {
            it.putNextEntry(ZipEntry("__main__.py"))
            it.write("import yt_dlp\n".toByteArray())
            it.putNextEntry(ZipEntry("yt_dlp/version.py"))
            it.write("# Autogenerated\n\n__version__ = '$version'\n\nCHANNEL = 'stable'\n".toByteArray())
        }
        return "#!/usr/bin/env python3\n".toByteArray() + zip.toByteArray()
    }

    private fun sha256(bytes: ByteArray) =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
