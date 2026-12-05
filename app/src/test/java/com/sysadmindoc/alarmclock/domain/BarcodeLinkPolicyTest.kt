package com.sysadmindoc.alarmclock.domain

import com.sysadmindoc.alarmclock.data.model.Alarm
import com.sysadmindoc.alarmclock.data.share.AlarmShareCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** Opening the saved QR link after a barcode dismiss (#69). */
class BarcodeLinkPolicyTest {

    @Test
    fun `plain web addresses are openable`() {
        assertEquals("https://example.com/path?q=1", BarcodeLinkPolicy.openableUrl("https://example.com/path?q=1"))
        assertEquals("http://example.com", BarcodeLinkPolicy.openableUrl("  http://example.com  "))
        assertEquals("HTTPS://Example.com/", BarcodeLinkPolicy.openableUrl("HTTPS://Example.com/"))
    }

    @Test
    fun `anything that isn't a plain web address is refused`() {
        listOf(
            "javascript:alert(1)",
            "JavaScript:alert(1)",
            "intent://scan/#Intent;scheme=https;end",
            "file:///data/data/com.example/secret.html",
            "content://com.example.provider/item",
            "data:text/html,hello",
            "market://details?id=com.example",
            "mailto:someone@example.com",
            "tel:5551234",
            "ftp://example.com/file",
            "https://",
            "https:///path-only",
            "http//example.com",
            "example.com",
            "https://exa mple.com",
            "https://example.com/\nhttps://elsewhere.example",
            "KITCHEN-1",
            "",
            "   "
        ).forEach { value ->
            assertNull(value, BarcodeLinkPolicy.openableUrl(value))
        }
    }

    @Test
    fun `the link opens only after the saved code was scanned and the whole dismiss cleared`() {
        val alarm = Alarm(
            challengeType = "BARCODE_SCAN",
            barcodeValue = "https://example.com/morning",
            barcodeOpenLink = true
        )

        assertEquals(
            "https://example.com/morning",
            BarcodeLinkPolicy.linkToOpen(alarm, barcodeScanned = true, challengeSolved = true)
        )
        // Bypass timer or a swapped-in math step: the code was never read.
        assertNull(BarcodeLinkPolicy.linkToOpen(alarm, barcodeScanned = false, challengeSolved = true))
        // Scanned, but later chain steps are still open.
        assertNull(BarcodeLinkPolicy.linkToOpen(alarm, barcodeScanned = true, challengeSolved = false))
        assertNull(
            BarcodeLinkPolicy.linkToOpen(alarm.copy(barcodeOpenLink = false), barcodeScanned = true, challengeSolved = true)
        )
        assertNull(
            BarcodeLinkPolicy.linkToOpen(
                alarm.copy(barcodeValue = "javascript:alert(1)"),
                barcodeScanned = true,
                challengeSolved = true
            )
        )
        assertNull(BarcodeLinkPolicy.linkToOpen(null, barcodeScanned = true, challengeSolved = true))
    }

    @Test
    fun `a shared alarm arrives with the open link switch off`() {
        val shared = AlarmShareCodec.stripRiskyImportedFields(
            Alarm(
                challengeType = "BARCODE_SCAN",
                barcodeValue = "https://example.com",
                barcodeOpenLink = true
            )
        )

        assertFalse(shared.barcodeOpenLink)
    }
}
