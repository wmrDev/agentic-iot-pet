package pet.device

import java.net.InetAddress
import java.net.Socket
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.X509TrustManager

internal class PinMismatchException : CertificateException("Server public key pin mismatch")

internal class PinnedTls(private val verifyDigest: (ByteArray) -> Boolean) {
    constructor(fingerprint: String) : this(fixedPin(fingerprint))

    private fun matches(certificate: X509Certificate?): Boolean {
        val spki = certificate?.publicKey?.encoded ?: return false
        return verifyDigest(MessageDigest.getInstance("SHA-256").digest(spki))
    }

    private val trust = object : X509TrustManager {
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {
            throw CertificateException("Client authentication is unsupported")
        }

        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
            if (!matches(chain.firstOrNull())) throw PinMismatchException()
        }
    }

    val socketFactory: SSLSocketFactory = ModernTlsSockets(SSLContext.getInstance("TLS").apply {
        init(null, arrayOf(trust), null)
    }.socketFactory)

    // HTTPS can ask for a hostname decision after the handshake. The matched key is the identity.
    val hostnameVerifier = HostnameVerifier { _, session ->
        try {
            matches(session.peerCertificates.firstOrNull() as? X509Certificate)
        } catch (_: SSLPeerUnverifiedException) {
            false
        }
    }
}

private fun fixedPin(fingerprint: String): (ByteArray) -> Boolean {
    val expected = fingerprint.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    return { digest -> MessageDigest.isEqual(expected, digest) }
}

private class ModernTlsSockets(private val delegate: SSLSocketFactory) : SSLSocketFactory() {
    override fun getDefaultCipherSuites(): Array<String> = delegate.defaultCipherSuites
    override fun getSupportedCipherSuites(): Array<String> = delegate.supportedCipherSuites

    override fun createSocket() = modern(delegate.createSocket())
    override fun createSocket(socket: Socket, host: String, port: Int, autoClose: Boolean) =
        modern(delegate.createSocket(socket, host, port, autoClose))
    override fun createSocket(host: String, port: Int) = modern(delegate.createSocket(host, port))
    override fun createSocket(host: String, port: Int, local: InetAddress, localPort: Int) =
        modern(delegate.createSocket(host, port, local, localPort))
    override fun createSocket(host: InetAddress, port: Int) = modern(delegate.createSocket(host, port))
    override fun createSocket(host: InetAddress, port: Int, local: InetAddress, localPort: Int) =
        modern(delegate.createSocket(host, port, local, localPort))

    private fun modern(socket: Socket): SSLSocket = (socket as SSLSocket).apply {
        enabledProtocols = enabledProtocols.filter { it == "TLSv1.2" || it == "TLSv1.3" }.toTypedArray()
    }
}
