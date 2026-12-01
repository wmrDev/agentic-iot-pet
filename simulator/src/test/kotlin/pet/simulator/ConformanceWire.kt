package pet.simulator

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.ProxySelector
import java.net.Socket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.time.Duration
import java.util.HexFormat
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLParameters
import javax.net.ssl.X509ExtendedTrustManager
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

internal class ConformanceWire(private val origin: URI, spki: String) {
    private val expected = HexFormat.of().parseHex(spki)
    private val tls = SSLContext.getInstance("TLS").apply {
        // D12 identifies the server by SPKI, including when JSSE provides an endpoint name.
        init(null, arrayOf(object : X509ExtendedTrustManager() {
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String): Unit =
                throw CertificateException("Client certificates are unsupported")
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String, socket: Socket) =
                checkClientTrusted(chain, authType)
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String, engine: SSLEngine) =
                checkClientTrusted(chain, authType)
            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
                val key = chain.firstOrNull()?.publicKey?.encoded ?: throw CertificateException("Missing server key")
                if (!MessageDigest.isEqual(expected, MessageDigest.getInstance("SHA-256").digest(key))) {
                    throw CertificateException("Server SPKI mismatch")
                }
            }
            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String, socket: Socket) =
                checkServerTrusted(chain, authType)
            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String, engine: SSLEngine) =
                checkServerTrusted(chain, authType)
        }), null)
    }
    private val http = HttpClient.newBuilder().sslContext(tls)
        .sslParameters(SSLParameters().apply { protocols = arrayOf("TLSv1.2", "TLSv1.3") })
        .proxy(ProxySelector.of(null))
        .followRedirects(HttpClient.Redirect.NEVER)
        .version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(Duration.ofSeconds(2)).build()

    internal class Response(val status: Int, val json: JsonObject)

    fun request(
        path: String, credential: String?, body: String? = null,
        mediaType: String? = if (body != null) "application/json" else null,
    ): Response {
        val request = HttpRequest.newBuilder(origin.resolve(path)).header("Accept", "application/json")
        credential?.let { request.header("Authorization", "Bearer $it") }
        mediaType?.let { request.header("Content-Type", it) }
        if (body != null) request.POST(HttpRequest.BodyPublishers.ofString(body))
        val bytes = ByteArrayOutputStream()
        val exchange = http.sendAsync(request.build(), HttpResponse.BodyHandlers.ofByteArrayConsumer { chunk ->
            chunk.ifPresent {
                check(it.size <= 4096 - bytes.size()) { "Response exceeds 4096 bytes" }
                bytes.write(it)
            }
        })
        val response = try {
            exchange.get(5, TimeUnit.SECONDS)
        } catch (e: ExecutionException) {
            throw (e.cause ?: e)
        } catch (_: TimeoutException) {
            exchange.cancel(true)
            throw IOException("HTTPS exchange timed out")
        }
        val status = response.statusCode()
        check(status in 200..299 || status in 400..599) { "Unexpected HTTP status: $status" }
        check(jsonType.matches(response.headers().firstValue("Content-Type").orElse(""))) {
            "Expected a JSON response (HTTP $status)"
        }
        val json = runCatching { Json.parseToJsonElement(bytes.toByteArray().decodeToString(throwOnInvalidSequence = true)) }
            .getOrNull() as? JsonObject ?: error("Invalid JSON object (HTTP $status)")
        return Response(status, json)
    }

    private companion object {
        val jsonType = Regex("""\s*application/json\s*(;\s*charset\s*=\s*(utf-8|"utf-8")\s*)?""", RegexOption.IGNORE_CASE)
    }
}
