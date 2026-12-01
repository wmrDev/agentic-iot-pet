package pet.simulator

import java.io.IOException
import java.util.UUID
import javax.net.ssl.SSLException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal class ContractV1Cases(
    private val wire: ConformanceWire,
    private val clientId: String,
    private val credential: String,
    private val foreignCredential: String,
    private val revokedCredential: String,
    private val wait: (Long) -> Unit,
    private val restart: () -> Unit,
    private val prepareRevoked: () -> Unit = {},
) {
    private var sequence = 0

    fun evictedRetryIsStale() {
        val lease = acquire()
        val original = command(lease)
        val result = applied(COMMANDS, original)
        check(result["expression"] == JsonPrimitive("happy")) { "Expression was not applied" }
        wait(1000)
        // Renew while filling the 64-entry cache so a slow bench still has a live lease at replay.
        repeat(64) { applied(RENEW, header(lease)) }
        check(state()["expression"] == JsonPrimitive("idle")) { "Expression did not expire before replay" }
        rejected(original, "reply-stale-sequence.json")
        check(state()["expression"] == JsonPrimitive("idle")) { "Evicted replay changed the expression" }
        applied(RELEASE, header(lease))
    }

    fun foreignAndRevokedCredentialsGetUniform401() {
        prepareRevoked()
        val lease = acquire()
        val original = command(lease)
        applied(COMMANDS, original)
        val expected = example("reply-unauthenticated.json")
        for (bearer in listOf(null, foreignCredential, revokedCredential)) {
            val read = wire.request(STATE, bearer)
            val retry = wire.request(COMMANDS, bearer, original.toString())
            check(read.status == 401 && retry.status == 401 && read.json == expected && retry.json == expected) {
                "Missing, foreign and revoked credentials must receive the same v1 HTTP 401 on reads and retries"
            }
        }
        val invalid = wire.request(COMMANDS, foreignCredential, "{")
        check(invalid.status == 401 && invalid.json == expected) {
            "Unknown credentials must receive the same v1 HTTP 401 on invalid commands"
        }
        applied(RELEASE, header(lease))
    }

    fun oldEpochIsRejected() {
        val old = acquire()
        applied(COMMANDS, command(old))
        applied(RELEASE, header(old))
        val current = acquire()
        check(current.boot == old.boot && current.epoch > old.epoch) { "Expected a newer lease on the same boot" }
        wait(1000)
        rejected(command(old), "reply-stale-epoch.json")
        val snapshot = state()
        check(snapshot["expression"] == JsonPrimitive("idle") && snapshot["lease_epoch"] == JsonPrimitive(current.epoch) &&
            snapshot["owner_client_id"] == JsonPrimitive(clientId)) {
            "Old epoch request changed the current state"
        }
        applied(RELEASE, header(current))
    }

    fun restartInvalidatesLeaseAndPendingOperations() {
        val old = acquire()
        val cached = command(old)
        applied(COMMANDS, cached)
        val pending = command(old)
        restart()
        val fresh = awaitNewBoot(old.boot)
        check(fresh["owner_client_id"] == JsonNull && fresh["lease_epoch"] == JsonPrimitive(0) &&
            fresh["lease_remaining_ms"] == JsonPrimitive(0) && fresh["expression"] == JsonPrimitive("idle")) {
            "New boot retained lease or temporary expression"
        }
        sequence = 0
        val current = acquire()
        rejected(cached, "reply-stale-boot.json")
        rejected(pending, "reply-stale-boot.json")
        val snapshot = state()
        check(snapshot["expression"] == JsonPrimitive("idle") && snapshot["owner_client_id"] == JsonPrimitive(clientId)) {
            "Old boot request changed the current state"
        }
        applied(RELEASE, header(current))
    }

    private fun awaitNewBoot(previous: String): JsonObject {
        val started = System.nanoTime()
        while (System.nanoTime() - started < 120_000_000_000L) {
            try {
                val snapshot = state()
                if (boot(snapshot) != previous) return snapshot
            } catch (e: SSLException) {
                throw e
            } catch (_: IOException) {
                // A power cycle can temporarily interrupt the local connection.
            }
            wait(500)
        }
        error("No new boot_id within 120 seconds")
    }

    private data class Lease(val boot: String, val epoch: Int)

    private fun acquire(): Lease {
        val before = state()
        check(before["owner_client_id"] == JsonNull) { "A prior lease is active; use an idle bench target" }
        val boot = boot(before)
        val snapshot = applied(ACQUIRE, header(Lease(boot, 0)))
        val epoch = (snapshot["lease_epoch"] as? JsonPrimitive)?.takeUnless { it.isString }?.content?.toIntOrNull()
        check(epoch != null && epoch > 0 && snapshot["owner_client_id"] == JsonPrimitive(clientId) && boot(snapshot) == boot) {
            "Acquire did not grant a lease on the current boot"
        }
        return Lease(boot, epoch)
    }

    private fun state(): JsonObject {
        val response = wire.request(STATE, credential)
        check(response.status == 200 && response.json["version"] == JsonPrimitive(1)) {
            "Expected v1 state, received HTTP ${response.status}"
        }
        return response.json
    }

    private fun boot(state: JsonObject): String {
        val value = state["boot_id"] as? JsonPrimitive
        return value?.takeIf { it.isString && uuidPattern.matches(it.content) }?.content ?: error("Invalid boot_id")
    }

    private fun applied(path: String, body: JsonObject): JsonObject {
        val response = wire.request(path, credential, body.toString())
        val state = response.json["state"] as? JsonObject
        check(response.status == 200 && response.json["version"] == JsonPrimitive(1) &&
            response.json["request_id"] == body["request_id"] && response.json["status"] == JsonPrimitive("applied") &&
            response.json["code"] == JsonNull && state?.get("version") == JsonPrimitive(1)) {
            "Expected applied reply on $path, received HTTP ${response.status}"
        }
        return checkNotNull(state)
    }

    private fun rejected(body: JsonObject, file: String) {
        val response = wire.request(COMMANDS, credential, body.toString())
        val fixture = example(file)
        val expected = JsonObject(fixture + ("request_id" to body.getValue("request_id")))
        check(response.status == 409 && response.json == expected) {
            "Expected HTTP 409 and ${fixture.getValue("code")} on $COMMANDS, received HTTP ${response.status}"
        }
    }

    private fun header(lease: Lease): JsonObject = buildJsonObject {
        put("version", 1)
        put("client_id", clientId)
        put("boot_id", lease.boot)
        put("request_id", UUID.randomUUID().toString())
        put("sequence", ++sequence)
        if (lease.epoch != 0) put("lease_epoch", lease.epoch)
    }

    private fun command(lease: Lease) = JsonObject(expressionExample + header(lease))

    private companion object {
        const val STATE = "/v1/state"
        const val COMMANDS = "/v1/commands"
        const val ACQUIRE = "/v1/control/acquire"
        const val RENEW = "/v1/control/renew"
        const val RELEASE = "/v1/control/release"
        val expressionExample = example("command-expression.json")

        fun example(file: String): JsonObject = Json.parseToJsonElement(
            checkNotNull(ContractV1Cases::class.java.getResource("/$file")).readText(),
        ) as JsonObject
    }
}

internal val uuidPattern = Regex("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")
