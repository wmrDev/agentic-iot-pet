package pet.simulator

import java.io.IOException
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.util.Properties
import javax.net.ssl.SSLException
import kotlin.test.Test

class BenchConformanceTest {
    @Test
    fun configuredTargetConformsToV1() {
        val path = System.getProperty("pet.conformance.config") ?: error("Missing conformance configuration")
        val config = Properties()
        check(runCatching { Files.newInputStream(Path.of(path)).use(config::load) }.isSuccess) {
            "Could not read conformance.properties"
        }
        val url = runCatching { URI.create(config.getProperty("url")) }.getOrNull()
        check(url != null && url.scheme == "https" && url.host != null && url.rawUserInfo == null &&
            url.rawQuery == null && url.rawFragment == null && url.rawPath in listOf("", "/") &&
            (url.port == -1 || url.port in 1..65535)) { "Configure url as an HTTPS origin with no extra components" }
        val pin = config.checked("spki", Regex("[0-9a-f]{64}"))
        val tokens = listOf("credential", "foreignCredential", "revokedCredential").map {
            config.checked(it, Regex("[A-Za-z0-9_-]{43}"))
        }
        check(tokens.distinct().size == tokens.size) { "Configure three distinct bench credentials" }
        val cases = ContractV1Cases(
            ConformanceWire(url, pin), config.checked("clientId", uuidPattern), tokens[0], tokens[1], tokens[2],
            wait = Thread::sleep,
            restart = { println("Power-cycle the bench target now. Waiting up to 120 seconds for a new boot_id.") },
        )
        try {
            for (case in listOf(cases::evictedRetryIsStale, cases::foreignAndRevokedCredentialsGetUniform401,
                cases::oldEpochIsRejected, cases::clientMismatchIsForbidden, cases::malformedBodiesAreRejectedWithoutEffect,
                cases::oversizedAndForeignMediaAreRejectedWithoutEffect, cases::reusedIdWithOtherBodyConflicts,
                cases::ownershipAndExpiryAreEnforced, cases::exactRetryReturnsTheOriginalAck,
                cases::retainedRetryFromOldEpochIsStaleEpoch,
                // Last: it asks for a power cycle.
                cases::restartInvalidatesLeaseAndPendingOperations)) {
                println("Running ${case.name}")
                case()
                println("Passed ${case.name}")
            }
        } catch (_: SSLException) {
            error("TLS handshake failed. Verify the independently provisioned SPKI fingerprint and TLS configuration.")
        } catch (_: IOException) {
            error("HTTPS exchange failed. Check reachability of the configured bench target.")
        }
    }

    private fun Properties.checked(key: String, pattern: Regex): String =
        getProperty(key)?.takeIf(pattern::matches) ?: error("Missing or invalid '$key' in conformance.properties")
}
