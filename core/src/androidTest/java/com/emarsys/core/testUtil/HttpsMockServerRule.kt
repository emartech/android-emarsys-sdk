package com.emarsys.core.testUtil

import mockwebserver3.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.rules.ExternalResource
import java.net.InetAddress
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocketFactory

/**
 * Local HTTPS MockWebServer. While active, HttpsURLConnection trusts the server's
 * self-signed certificate in addition to the platform CAs.
 */
class HttpsMockServerRule : ExternalResource() {
    lateinit var server: MockWebServer
        private set

    private val certificate = HeldCertificate.Builder()
        .addSubjectAlternativeName(InetAddress.getByName("localhost").canonicalHostName)
        .build()
    private lateinit var originalSslSocketFactory: SSLSocketFactory

    override fun before() {
        server = MockWebServer()
        server.useHttps(
            HandshakeCertificates.Builder().heldCertificate(certificate).build().sslSocketFactory()
        )
        server.start()
        originalSslSocketFactory = HttpsURLConnection.getDefaultSSLSocketFactory()
        HttpsURLConnection.setDefaultSSLSocketFactory(
            HandshakeCertificates.Builder()
                .addTrustedCertificate(certificate.certificate)
                .addPlatformTrustedCertificates()
                .build()
                .sslSocketFactory()
        )
    }

    override fun after() {
        HttpsURLConnection.setDefaultSSLSocketFactory(originalSslSocketFactory)
        server.close()
    }

    fun url(path: String = "/"): String = server.url(path).toString()
}
