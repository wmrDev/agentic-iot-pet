package pet.simulator

import java.net.InetSocketAddress
import java.net.URI
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.SSLHandshakeException
import kotlinx.coroutines.runBlocking
import pet.control.DeviceAuthority
import pet.device.testing.TestTls
import pet.device.testing.testBearer
import pet.protocol.ClientPlatform
import pet.protocol.Principal
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith

class ContractV1Test {
    @Test fun evictedRetryIsStale() = simulate { it.evictedRetryIsStale() }
    @Test fun foreignAndRevokedCredentialsGetUniform401() = simulate { it.foreignAndRevokedCredentialsGetUniform401() }
    @Test fun restartInvalidatesLeaseAndPendingOperations() = simulate { it.restartInvalidatesLeaseAndPendingOperations() }
    @Test fun oldEpochIsRejected() = simulate { it.oldEpochIsRejected() }
    @Test fun clientMismatchIsForbidden() = simulate { it.clientMismatchIsForbidden() }
    @Test fun malformedBodiesAreRejectedWithoutEffect() = simulate { it.malformedBodiesAreRejectedWithoutEffect() }
    @Test fun oversizedAndForeignMediaAreRejectedWithoutEffect() = simulate { it.oversizedAndForeignMediaAreRejectedWithoutEffect() }
    @Test fun reusedIdWithOtherBodyConflicts() = simulate { it.reusedIdWithOtherBodyConflicts() }
    @Test fun ownershipAndExpiryAreEnforced() = simulate { it.ownershipAndExpiryAreEnforced() }
    @Test fun exactRetryReturnsTheOriginalAck() = simulate { it.exactRetryReturnsTheOriginalAck() }
    @Test fun retainedRetryFromOldEpochIsStaleEpoch() = simulate { it.retainedRetryFromOldEpochIsStaleEpoch() }

    @Test fun benchOrderRunsOnOneTarget() = simulate { cases -> cases.benchOrder.forEach { it() } }

    @Test
    fun wrongPinStopsBeforeSendingHttp() {
        val received = AtomicBoolean()
        TestTls.serve({ received.set(true) }) { port ->
            val wrongPin = TestTls.fingerprint.replaceRange(0, 1, if (TestTls.fingerprint[0] == '0') "1" else "0")
            val wire = ConformanceWire(URI("https://127.0.0.1:$port"), wrongPin)
            assertFailsWith<SSLHandshakeException> { wire.request("/v1/state", testBearer()) }
        }
        assertFalse(received.get())
    }

    private fun simulate(test: (ContractV1Cases) -> Unit) {
        val client = Principal(UUID.randomUUID().toString(), ClientPlatform.WINDOWS)
        val revoked = Principal(UUID.randomUUID().toString(), ClientPlatform.ANDROID)
        val credential = testBearer()
        val revokedCredential = testBearer()
        val registry = ConcurrentHashMap(mapOf(credential to client, revokedCredential to revoked))
        val now = AtomicLong()
        var authority = DeviceAuthority(now::get)
        HttpsDeviceServer(TestTls.bind(), TestTls.context, authority) { registry[it] }.use { first ->
            var server = first
            try {
                val wire = ConformanceWire(URI("https://127.0.0.1:${first.port}"), TestTls.fingerprint)
                ContractV1Cases(wire, client.clientId, credential, testBearer(), revokedCredential,
                    wait = { now.addAndGet(it) },
                    restart = {
                        val port = server.port
                        server.close()
                        authority = DeviceAuthority(now::get)
                        server = HttpsDeviceServer(InetSocketAddress("127.0.0.1", port), TestTls.context, authority) {
                            registry[it]
                        }
                    },
                    prepareRevoked = {
                        check(wire.request("/v1/state", revokedCredential).status == 200)
                        registry.remove(revokedCredential)
                        runBlocking { authority.revoke(revoked.clientId) }
                    },
                ).let(test)
            } finally {
                if (server !== first) server.close()
            }
        }
    }
}
