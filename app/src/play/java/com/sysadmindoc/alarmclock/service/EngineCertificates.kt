package com.sysadmindoc.alarmclock.service

import android.content.Context
import com.yausername.youtubedl_android.YoutubeDL
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.KeyStore
import java.security.cert.X509Certificate
import java.util.Base64

/**
 * The certificate authorities the YouTube engine trusts.
 *
 * The engine's Python comes with a list from September 2025 that no engine update
 * replaces, so a root everyone else dropped would stay trusted there. This puts the
 * phone's own list in its place: Android keeps that one current, and the rest of the
 * app already goes by it.
 */
internal class EngineCertificates(
    private val file: File,
    private val phoneRoots: () -> List<X509Certificate>
) {
    constructor(context: Context) : this(
        // YoutubeDL.init points SSL_CERT_FILE here and unpacks it again with each new Python.
        File(context.noBackupFilesDir, "${YoutubeDL.baseName}/packages/python/usr/etc/tls/cert.pem"),
        ::systemRoots
    )

    /** Leaves the engine's own list alone and returns false when the phone's looks broken. */
    fun usePhoneList(): Boolean {
        val roots = phoneRoots().distinct()
            .filterNot { PlayYouTubeAudioDownloader.sha256Hex(it.encoded) in STOLEN }
        if (roots.size < FEWEST_ROOTS) return false

        val pem = roots.joinToString("") { root ->
            "-----BEGIN CERTIFICATE-----\n${BASE64.encodeToString(root.encoded)}\n-----END CERTIFICATE-----\n"
        }.toByteArray()
        if (file.exists() && file.readBytes().contentEquals(pem)) return true

        val temp = File.createTempFile("cert-", ".tmp", file.parentFile)
        try {
            temp.writeBytes(pem)
            Files.move(
                temp.toPath(),
                file.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE
            )
        } finally {
            temp.delete()
        }
        return true
    }

    private companion object {
        // Android ships well over a hundred. A handful means the store didn't load.
        const val FEWEST_ROOTS = 20

        /**
         * emSign ECC Root CA - G3: the keys of eight authorities under it were stolen in
         * October 2026 (GHSA-6q48-6c7w-9gw2). A phone without recent updates still lists it.
         */
        val STOLEN = setOf("86a1ecba089c4a8d3bbe2734c612ba341d813e043cf9e8a862cd5c57a36bbe6b")

        val BASE64: Base64.Encoder = Base64.getMimeEncoder(64, "\n".toByteArray())

        /** Android's own roots. The ones a user or an employer added stay out, as in the rest of the app. */
        fun systemRoots(): List<X509Certificate> {
            val store = KeyStore.getInstance("AndroidCAStore").apply { load(null) }
            return store.aliases().asSequence()
                .filter { it.startsWith("system:") }
                .mapNotNull { store.getCertificate(it) as? X509Certificate }
                .toList()
        }
    }
}
