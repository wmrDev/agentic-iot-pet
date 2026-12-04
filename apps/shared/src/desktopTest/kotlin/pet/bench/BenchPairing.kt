package pet.bench

import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.security.SecureRandom
import java.util.Base64
import java.util.Properties
import java.util.UUID
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import pet.control.MonotonicClock
import pet.pairing.CivilClock
import pet.pairing.PairingClient
import pet.pairing.PairingOffer
import pet.pairing.TlsTransport
import pet.pairing.WireRequest
import pet.pairing.WireResponse
import pet.protocol.ClientPlatform
import pet.security.SecretStore

/** Bench only: credentials live in memory and in the ignored conformance file. */
internal class MemoryStore : SecretStore {
    private val values = mutableMapOf<String, ByteArray>()
    override fun put(alias: String, value: ByteArray) { values[alias] = value.copyOf() }
    override fun get(alias: String): ByteArray? = values[alias]?.copyOf()
    override fun delete(alias: String) { values.remove(alias) }
}

internal suspend fun bearerRequest(
    transport: TlsTransport, url: URI, spki: String, credential: String, path: String, body: String? = null,
): WireResponse = transport.open(url.host, url.port) { it == spki }.use {
    it.send(WireRequest(if (body == null) "GET" else "POST", path, body?.let { "application/json" },
        "Bearer $credential", body.orEmpty()))
}

/**
 * Leaves in [file] what `:simulator:conformance` needs: a valid client, a self-revoked one and a foreign token.
 * Each step is saved as soon as it succeeds, so a missed touch is fixed by running again: the board only offers
 * over USB while it has no clients. Returns a fresh offer for an Android phone.
 */
internal suspend fun benchPair(
    file: Path, transport: TlsTransport, clock: MonotonicClock, usbOffer: () -> PairingOffer, say: (String) -> Unit,
): String {
    val saved = Properties()
    if (Files.exists(file)) Files.newInputStream(file).use(saved::load)
    fun save() {
        Files.createDirectories(file.parent)
        Files.newOutputStream(file).use { saved.store(it, "Bench credentials. Never commit.") }
    }

    suspend fun pair(offer: PairingOffer, name: String): Pair<String, String> {
        val store = MemoryStore()
        val device = PairingClient(transport, store, clock, CivilClock(System::currentTimeMillis),
            ClientPlatform.WINDOWS, name, { say(it) }).pair(offer)
        return device.clientId to checkNotNull(store.get("pairing/${device.deviceId}")).decodeToString()
    }

    if (saved.getProperty("credential") == null) {
        val offer = usbOffer()
        say("1/2: cuando el LED pida confirmación, toca el sensor una vez (15 s).")
        val (clientId, credential) = pair(offer, "Bench PC")
        saved["url"] = "https://${offer.host}:${offer.port}"
        saved["spki"] = offer.certificateFingerprint
        saved["clientId"] = clientId
        saved["credential"] = credential
        saved["foreignCredential"] = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(ByteArray(32).also(SecureRandom()::nextBytes))
        save()
    }

    val url = URI.create(saved.getProperty("url"))
    val spki = saved.getProperty("spki")
    val credential = saved.getProperty("credential")
    val state = bearerRequest(transport, url, spki, credential, "/v1/state")
    check(state.status == 200) {
        "The saved client no longer works (HTTP ${state.status}). If the board was erased, delete $file and retry."
    }
    val bootId = Json.parseToJsonElement(state.body).jsonObject.getValue("boot_id").jsonPrimitive.content

    // Epoch seconds keep the sequence ahead of earlier runs against the same boot.
    var sequence = (System.currentTimeMillis() / 1000).toInt()
    suspend fun post(path: String, clientId: String, bearer: String, number: Int,
                     fields: JsonObjectBuilder.() -> Unit): JsonObject {
        val response = bearerRequest(transport, url, spki, bearer, path, buildJsonObject {
            put("version", 1)
            put("request_id", UUID.randomUUID().toString())
            put("client_id", clientId)
            put("boot_id", bootId)
            put("sequence", number)
            fields()
        }.toString())
        val body = Json.parseToJsonElement(response.body).jsonObject
        // The body may carry an offer secret: only status and code are reported.
        check(response.status == 200) { "$path failed: HTTP ${response.status} ${body["code"]}" }
        return body
    }
    suspend fun offer(kind: ClientPlatform): String =
        post("/v1/pair/offers", saved.getProperty("clientId"), credential, sequence++) {
            put("client_kind", kind.name.lowercase())
        }.getValue("offer").toString()

    if (saved.getProperty("revokedCredential") == null) {
        val next = PairingClient(transport, MemoryStore(), clock, CivilClock(System::currentTimeMillis),
            ClientPlatform.WINDOWS, "Bench", {}).decodeOffer(offer(ClientPlatform.WINDOWS))
        say("2/2: toca el sensor otra vez cuando el LED lo pida (15 s).")
        val (revokedId, revoked) = pair(next, "Bench revoked")
        post("/v1/clients/revoke", revokedId, revoked, 1) { put("target_client_id", revokedId) }
        saved["revokedCredential"] = revoked
        save()
    }
    return offer(ClientPlatform.ANDROID)
}
