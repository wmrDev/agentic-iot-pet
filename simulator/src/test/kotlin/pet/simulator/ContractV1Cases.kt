package pet.simulator

import java.io.IOException
import java.util.UUID
import javax.net.ssl.SSLException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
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

    // All cases against one target, which keeps its expression between them. Restart is last: it asks for a power cycle.
    val benchOrder get() = listOf(::evictedRetryIsStale, ::foreignAndRevokedCredentialsGetUniform401,
        ::oldEpochIsRejected, ::clientMismatchIsForbidden, ::malformedBodiesAreRejectedWithoutEffect,
        ::oversizedAndForeignMediaAreRejectedWithoutEffect, ::reusedIdWithOtherBodyConflicts,
        ::ownershipAndExpiryAreEnforced, ::exactRetryReturnsTheOriginalAck,
        ::retainedRetryFromOldEpochIsStaleEpoch, ::restartInvalidatesLeaseAndPendingOperations)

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

    // E08: a request naming another client is refused before its sequence is consumed.
    fun clientMismatchIsForbidden() {
        val lease = idleLease()
        val valid = command(lease)
        val foreign = valid.with("client_id", JsonPrimitive(UUID.randomUUID().toString()))
        rejectedWith(foreign.toString(), 403, "CLIENT_MISMATCH", foreign.getValue("request_id"))
        expressionIs("idle")
        applied(COMMANDS, valid.with("request_id", JsonPrimitive(UUID.randomUUID().toString())))
        applied(RELEASE, header(lease))
    }

    // E08: duplicated key, unknown property and wrong type are rejected without effect or sequence use.
    fun malformedBodiesAreRejectedWithoutEffect() {
        val lease = idleLease()
        val valid = command(lease)
        val id = valid.getValue("request_id")
        val bodies = listOf(
            valid.toString().replaceFirst("{", "{\"version\":1,"),
            valid.with("unexpected", JsonPrimitive(true)).toString(),
            valid.with("sequence", JsonPrimitive(valid.getValue("sequence").toString())).toString(),
        )
        for (body in bodies) rejectedWith(body, 400, "INVALID_MESSAGE", id, idMayBeNull = true)
        expressionIs("idle")
        applied(COMMANDS, valid)
        applied(RELEASE, header(lease))
    }

    // E08: transport rejections (size and media type) happen before the body is applied.
    fun oversizedAndForeignMediaAreRejectedWithoutEffect() {
        val lease = idleLease()
        val valid = command(lease)
        val text = valid.toString()
        val oversized = text.dropLast(1) + " ".repeat(REQUEST_LIMIT - text.length + 1) + "}"
        check(oversized.length == REQUEST_LIMIT + 1) { "Oversized body has the wrong length" }
        rejectedWith(oversized, 413, "MESSAGE_TOO_LARGE", valid.getValue("request_id"), idMayBeNull = true)
        rejectedWith(text, 415, "UNSUPPORTED_MEDIA_TYPE", valid.getValue("request_id"), idMayBeNull = true,
            mediaType = "text/plain")
        expressionIs("idle")
        applied(COMMANDS, valid)
        applied(RELEASE, header(lease))
    }

    // E08: a retained request_id with a different body is a conflict, not a new order.
    fun reusedIdWithOtherBodyConflicts() {
        val lease = acquire()
        val original = command(lease)
        applied(COMMANDS, original)
        wait(1100)
        val altered = original.with("params", buildJsonObject {
            put("expression", "thinking")
            put("duration_ms", 1000)
        })
        rejectedWith(altered.toString(), 409, "ID_CONFLICT", altered.getValue("request_id"))
        expressionIs("idle")
        applied(RELEASE, header(lease))
    }

    // E08: without the lease, or with an expired one, orders are refused and change nothing.
    fun ownershipAndExpiryAreEnforced() {
        val released = idleLease()
        applied(RELEASE, header(released))
        val withoutLease = command(released)
        rejectedWith(withoutLease.toString(), 403, "NOT_OWNER", withoutLease.getValue("request_id"))
        expressionIs("idle")
        val expiring = acquire()
        wait(LEASE_MS + 100)
        val late = command(expiring)
        rejectedWith(late.toString(), 409, "LEASE_EXPIRED", late.getValue("request_id"))
        expressionIs("idle")
    }

    // E08: an exact retry inside the same lease returns the original ACK and uses no new sequence.
    fun exactRetryReturnsTheOriginalAck() {
        val lease = acquire()
        val original = command(lease)
        val first = wire.request(COMMANDS, credential, original.toString())
        check(first.status == 200 && first.json["status"] == JsonPrimitive("applied")) {
            "Expected the first order to apply, received HTTP ${first.status}"
        }
        val again = wire.request(COMMANDS, credential, original.toString())
        check(again.status == 200 && again.json == first.json) { "An exact retry must return the original ACK" }
        applied(COMMANDS, command(lease))
        applied(RELEASE, header(lease))
    }

    // E08 and D18: an exact retry retained from an older epoch is STALE_EPOCH, as in DeviceAuthority.
    fun retainedRetryFromOldEpochIsStaleEpoch() {
        val old = acquire()
        val cached = command(old)
        applied(COMMANDS, cached)
        applied(RELEASE, header(old))
        val current = acquire()
        wait(1100)
        rejectedWith(cached.toString(), 409, "STALE_EPOCH", cached.getValue("request_id"))
        expressionIs("idle")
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

    private fun rejectedWith(
        body: String, status: Int, code: String, requestId: JsonElement,
        idMayBeNull: Boolean = false, mediaType: String = "application/json",
    ) {
        val response = wire.request(COMMANDS, credential, body, mediaType)
        val id = response.json["request_id"]
        check(response.status == status && response.json["version"] == JsonPrimitive(1) &&
            response.json["status"] == JsonPrimitive("rejected") && response.json["state"] == JsonNull &&
            response.json["code"] == JsonPrimitive(code) && (id == requestId || (idMayBeNull && id == JsonNull))) {
            "Expected HTTP $status and $code on $COMMANDS, received HTTP ${response.status} ${response.json["code"]}"
        }
    }

    // An earlier case may have left its expression running: releasing the lease does not clear it.
    private fun idleLease(): Lease {
        wait(EXPRESSION_MS + 100)
        return acquire()
    }

    private fun expressionIs(expected: String) {
        check(state()["expression"] == JsonPrimitive(expected)) { "A rejected request changed the expression" }
    }

    private fun JsonObject.with(key: String, value: JsonElement) = JsonObject(this + (key to value))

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
        const val REQUEST_LIMIT = 1024
        const val LEASE_MS = 6000L
        const val EXPRESSION_MS = 1000L // duration_ms in command-expression.json
        val expressionExample = example("command-expression.json")

        fun example(file: String): JsonObject = Json.parseToJsonElement(
            checkNotNull(ContractV1Cases::class.java.getResource("/$file")).readText(),
        ) as JsonObject
    }
}

internal val uuidPattern = Regex("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")
