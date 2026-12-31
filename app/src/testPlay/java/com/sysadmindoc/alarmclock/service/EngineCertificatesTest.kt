package com.sysadmindoc.alarmclock.service

import java.io.File
import java.security.KeyStore
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The YouTube engine goes by the phone's certificate list, not the old one it came with. */
class EngineCertificatesTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val list by lazy { folder.newFile("cert.pem").apply { writeText(STOLEN_ROOT) } }

    private val roots: List<X509Certificate> =
        TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
            .apply { init(null as KeyStore?) }
            .trustManagers.filterIsInstance<X509TrustManager>().single()
            .acceptedIssuers.filter { STOLEN_NAME !in it.subjectX500Principal.name }

    @Test
    fun `the phone's list replaces the engine's`() {
        assertTrue(EngineCertificates(list) { roots }.usePhoneList())

        assertEquals(roots.toSet(), read(list).toSet())
        assertEquals("nothing is left next to it", listOf(list), list.parentFile!!.listFiles()!!.toList())
    }

    @Test
    fun `a root with stolen keys stays out even when the phone still has it`() {
        val stolen = parse(STOLEN_ROOT).single()

        assertTrue(EngineCertificates(list) { roots + stolen }.usePhoneList())

        assertEquals(roots.toSet(), read(list).toSet())
    }

    @Test
    fun `a phone list that didn't load leaves the engine's alone`() {
        assertFalse(EngineCertificates(list) { roots.take(3) }.usePhoneList())

        assertEquals(STOLEN_ROOT, list.readText())
    }

    @Test
    fun `an unchanged list isn't written again`() {
        val certificates = EngineCertificates(list) { roots }
        certificates.usePhoneList()
        list.setLastModified(1_000_000_000_000)

        assertTrue(certificates.usePhoneList())

        assertEquals(1_000_000_000_000, list.lastModified())
    }

    private fun read(file: File) = parse(file.readText())

    private fun parse(pem: String) = CertificateFactory.getInstance("X.509")
        .generateCertificates(pem.byteInputStream()).map { it as X509Certificate }

    private companion object {
        const val STOLEN_NAME = "emSign ECC Root CA - G3"
        val STOLEN_ROOT = """
            -----BEGIN CERTIFICATE-----
            MIICTjCCAdOgAwIBAgIKPPYHqWhwDtqLhDAKBggqhkjOPQQDAzBrMQswCQYDVQQGEwJJTjETMBEG
            A1UECxMKZW1TaWduIFBLSTElMCMGA1UEChMcZU11ZGhyYSBUZWNobm9sb2dpZXMgTGltaXRlZDEg
            MB4GA1UEAxMXZW1TaWduIEVDQyBSb290IENBIC0gRzMwHhcNMTgwMjE4MTgzMDAwWhcNNDMwMjE4
            MTgzMDAwWjBrMQswCQYDVQQGEwJJTjETMBEGA1UECxMKZW1TaWduIFBLSTElMCMGA1UEChMcZU11
            ZGhyYSBUZWNobm9sb2dpZXMgTGltaXRlZDEgMB4GA1UEAxMXZW1TaWduIEVDQyBSb290IENBIC0g
            RzMwdjAQBgcqhkjOPQIBBgUrgQQAIgNiAAQjpQy4LRL1KPOxst3iAhKAnjlfSU2fySU0WXTsuwYc
            58Byr+iuL+FBVIcUqEqy6HyC5ltqtdyzdc6LBtCGI79G1Y4PPwT01xySfvalY8L1X44uT6EYGQIr
            MgqCZH0Wk9GjQjBAMB0GA1UdDgQWBBR8XQKEE9TMipuBzhccLikenEhjQjAOBgNVHQ8BAf8EBAMC
            AQYwDwYDVR0TAQH/BAUwAwEB/zAKBggqhkjOPQQDAwNpADBmAjEAvvNhzwIQHWSVB7gYboiFBS+D
            CBeQyh+KTOgNG3qxrdWBCUfvO6wIBHxcmbHtRwfSAjEAnbpV/KlK6O3t5nYBQnvI+GDZjVGLVTv7
            jHvrZQnD+JbNR6iC8hZVdyR+EhCVBCyj
            -----END CERTIFICATE-----
        """.trimIndent() + "\n"
    }
}
