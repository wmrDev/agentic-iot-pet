package pet.device.testing

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpsConfigurator
import com.sun.net.httpserver.HttpsServer
import java.net.InetSocketAddress
import java.nio.file.Files
import java.nio.file.Path
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.HexFormat
import java.util.concurrent.TimeUnit
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import pet.device.DeviceClient
import pet.device.createDeviceClient
import pet.pairing.PairedDevice
import pet.protocol.Principal
import pet.security.SecretStore

object TestTls {
    private val identity by lazy {
        val directory = Files.createTempDirectory("pet-tls-test")
        val keystore = directory.resolve("server.p12")
        val password = testBearer()
        try {
            val process = ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "keytool").toString(),
                "-J-XX:ActiveProcessorCount=2", "-J-Xmx128m",
                "-genkeypair", "-alias", "server", "-keyalg", "EC", "-groupname", "secp256r1",
                "-dname", "CN=pet-test.local", "-ext", "SAN=dns:localhost",
                "-validity", "1", "-storetype", "PKCS12",
                "-keystore", keystore.toString(), "-storepass:env", "PET_TEST_KEYSTORE_PASSWORD",
            ).apply {
                environment()["PET_TEST_KEYSTORE_PASSWORD"] = password
                redirectError(ProcessBuilder.Redirect.DISCARD)
                redirectOutput(ProcessBuilder.Redirect.DISCARD)
            }.start()
            if (!process.waitFor(60, TimeUnit.SECONDS)) {
                process.destroyForcibly().waitFor()
                error("Test certificate generation timed out")
            }
            check(process.exitValue() == 0) { "Test certificate generation failed" }
            val keys = KeyStore.getInstance("PKCS12")
            Files.newInputStream(keystore).use { keys.load(it, password.toCharArray()) }
            val manager = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
            manager.init(keys, password.toCharArray())
            val certificate = keys.getCertificate("server")
            val spki = certificate.publicKey.encoded
            val pin = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(spki))
            val trusted = KeyStore.getInstance("PKCS12").apply { load(null); setCertificateEntry("server", certificate) }
            val trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(trusted) }
            Triple(
                SSLContext.getInstance("TLS").apply { init(manager.keyManagers, null, null) },
                pin,
                SSLContext.getInstance("TLS").apply { init(null, trust.trustManagers, null) },
            )
        } finally {
            Files.deleteIfExists(keystore)
            Files.deleteIfExists(directory)
        }
    }

    val context: SSLContext get() = identity.first
    val fingerprint: String get() = identity.second
    val clientContext: SSLContext get() = identity.third
    fun bind() = InetSocketAddress("127.0.0.1", 0)

    fun <T> serve(handler: (HttpExchange) -> Unit, test: (Int) -> T): T {
        val server = HttpsServer.create(bind(), 0)
        server.httpsConfigurator = HttpsConfigurator(context)
        server.createContext("/") { it.use(handler) }
        server.start()
        try {
            return test(server.address.port)
        } finally {
            server.stop(0)
        }
    }
}

fun testBearer(): String = Base64.getUrlEncoder().withoutPadding()
    .encodeToString(ByteArray(32).also(SecureRandom()::nextBytes))

fun testClient(
    port: Int,
    principal: Principal,
    credential: String,
    fingerprint: String = TestTls.fingerprint,
    storage: MutableMap<String, ByteArray> = mutableMapOf(),
): DeviceClient {
    val deviceId = "55555555-5555-4555-8555-555555555555"
    val device = PairedDevice(deviceId, fingerprint, principal.clientId, principal.platform, "127.0.0.1", port)
    val pin = """{"device_id":"$deviceId","fingerprint":"$fingerprint","host":"${device.host}","port":$port,"client_id":"${principal.clientId}","client_kind":"${principal.platform.name.lowercase()}"}"""
    val pairing = mapOf("pairing/$deviceId" to credential.encodeToByteArray(), "pairing/$deviceId/pin" to pin.encodeToByteArray())
    val store = object : SecretStore {
        override fun put(alias: String, value: ByteArray) {
            storage[alias] = value.copyOf()
        }
        override fun get(alias: String): ByteArray? = (storage[alias] ?: pairing[alias])?.copyOf()
        override fun delete(alias: String) = error("Unexpected delete")
    }
    return createDeviceClient(device, store)
}

fun HttpExchange.reply(status: Int, json: String) {
    val bytes = json.toByteArray()
    responseHeaders.set("Content-Type", "application/json")
    sendResponseHeaders(status, bytes.size.toLong())
    responseBody.use { it.write(bytes) }
}
