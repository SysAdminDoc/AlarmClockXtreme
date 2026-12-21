package com.sysadmindoc.alarmclock.service

import com.sysadmindoc.alarmclock.service.PlayYouTubeAudioDownloader.Companion.isLikelyYouTubeUrl
import com.sysadmindoc.alarmclock.service.PlayYouTubeAudioDownloader.Companion.sanitizeName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayYouTubeAudioDownloaderTest {

    @Test
    fun urlValidatorAcceptsCanonicalForms() {
        assertTrue(isLikelyYouTubeUrl("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertTrue(isLikelyYouTubeUrl("https://youtube.com/watch?v=abc"))
        assertTrue(isLikelyYouTubeUrl("https://m.youtube.com/watch?v=abc"))
        assertTrue(isLikelyYouTubeUrl("https://music.youtube.com/watch?v=abc"))
        assertTrue(isLikelyYouTubeUrl("https://youtu.be/dQw4w9WgXcQ"))
        assertTrue(isLikelyYouTubeUrl("https://youtube.com/shorts/abc"))
        assertTrue(isLikelyYouTubeUrl("http://youtube.com/watch?v=abc"))
        assertTrue(isLikelyYouTubeUrl("https://www.youtube-nocookie.com/embed/abc"))
    }

    @Test
    fun urlValidatorRejectsObviouslyHostileInput() {
        assertFalse(isLikelyYouTubeUrl(""))
        assertFalse(isLikelyYouTubeUrl("youtube.com/watch?v=abc")) // no scheme
        assertFalse(isLikelyYouTubeUrl("javascript:alert(1)"))
        assertFalse(isLikelyYouTubeUrl("https://evil.com/watch?v=abc"))
        assertFalse(isLikelyYouTubeUrl("ftp://youtube.com/watch?v=abc"))
        assertFalse(isLikelyYouTubeUrl("https://youtube.com.evil.com/x"))
        assertFalse(isLikelyYouTubeUrl("https://youtube.com/watch?v=abc --netrc-cmd=calc"))
        assertFalse(isLikelyYouTubeUrl("https://youtube.com/watch?v=abc\n--netrc-cmd=calc"))
    }

    @Test
    fun nameSanitizerReplacesUnsafeChars() {
        assertEquals("morning-rain", sanitizeName("Morning Rain"))
        assertEquals("track-1-best-of-2024", sanitizeName("Track #1: Best of 2024!"))
    }

    @Test
    fun nameSanitizerCollapsesWhitespaceAndDrops() {
        assertEquals("a-b", sanitizeName("a   b"))
        assertEquals("a-b", sanitizeName("  a / b  "))
    }

    @Test
    fun nameSanitizerCapsLength() {
        val long = "a".repeat(200)
        assertTrue(sanitizeName(long).length <= 80)
    }

    @Test
    fun nameSanitizerLowercases() {
        assertEquals("loud-bell", sanitizeName("LOUD BELL"))
    }

    @Test
    fun releaseAssetUrlValidatorAllowsOnlyTrustedHttpsHosts() {
        assertTrue(
            PlayYouTubeAudioDownloader.isAllowedReleaseAssetUrl(
                "https://github.com/yt-dlp/yt-dlp/releases/download/2026.11.01/yt-dlp"
            )
        )
        assertTrue(
            PlayYouTubeAudioDownloader.isAllowedReleaseAssetUrl(
                "https://objects.githubusercontent.com/github-production-release-asset/yt-dlp"
            )
        )
        assertFalse(
            PlayYouTubeAudioDownloader.isAllowedReleaseAssetUrl(
                "http://github.com/yt-dlp/yt-dlp/releases/download/2026.11.01/yt-dlp"
            )
        )
        assertFalse(
            PlayYouTubeAudioDownloader.isAllowedReleaseAssetUrl(
                "https://evil.example/yt-dlp"
            )
        )
    }

    @Test
    fun sha256ParserMatchesAssetEntryAndComputesDigest() {
        val sample = "hello-yt-dlp".toByteArray()
        val expected = PlayYouTubeAudioDownloader.sha256Hex(sample)
        val sums = """
            0000000000000000000000000000000000000000000000000000000000000000  yt-dlp.exe
            $expected  yt-dlp
        """.trimIndent()

        assertEquals(expected, PlayYouTubeAudioDownloader.parseSha256ForAsset(sums, "yt-dlp"))
        assertEquals(null, PlayYouTubeAudioDownloader.parseSha256ForAsset(sums, "missing"))
    }

    @Test
    fun rhino193SafeSandboxAndNewPipeYouTubeServiceInitializeCleanly() {
        val service = org.schabi.newpipe.extractor.ServiceList.YouTube
        assertEquals("YouTube", service.serviceInfo.name)

        val contextClass = Class.forName("org.mozilla.javascript.Context")
        val scriptableClass = Class.forName("org.mozilla.javascript.Scriptable")
        val enter = contextClass.getMethod("enter")
        val exit = contextClass.getMethod("exit")
        val initSafe = contextClass.getMethod("initSafeStandardObjects")
        val evaluateString = contextClass.getMethod(
            "evaluateString",
            scriptableClass,
            String::class.java,
            String::class.java,
            Int::class.javaPrimitiveType,
            Any::class.java
        )
        val toStringMethod = contextClass.getMethod("toString", Any::class.java)
        val getVersion = contextClass.getMethod("getImplementationVersion")

        val ctx = enter.invoke(null)
        try {
            val implVersion = getVersion.invoke(ctx) as String
            assertTrue("Expected Rhino 1.9.3, got $implVersion", implVersion.contains("1.9.3"))
            val scope = initSafe.invoke(ctx)
            val result = evaluateString.invoke(
                ctx,
                scope,
                "['a','b','c'].reverse().join('-')",
                "test",
                1,
                null
            )
            assertEquals("c-b-a", toStringMethod.invoke(null, result))
        } finally {
            exit.invoke(null)
        }
    }
}
