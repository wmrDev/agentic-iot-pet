package pet.pairing

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import pet.control.MonotonicClock
import pet.protocol.ClientPlatform
import pet.protocol.ErrorCode
import pet.security.SecretStore
import pet.security.assertSecretStoreContract
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Shared-environment cases of docs/pruebas/T02-casos.md against contracts/EMPAREJAMIENTO.md.
 * Each test name carries its case ID (T02-xx). Every value is synthetic (`TEST-ONLY-*`).
 * Time is the virtual time of [runTest], used as the device and client monotonic clock (origin 0 ms).
 */
class PairingTest {
    // T02-01: received at 59 999 ms reserves; received at 60 000 ms is OFFER_EXPIRED.
    @Test
    fun expiredOfferIsRejected_T02_01_monotonicBoundary() = runTest {
        Bench(this).run {
            firstOffer()
            delay(59_999)
            val body = pairBody(SECRET_1)
            assertPending(post("/v1/pair", body))
            tap()
            val applied = post("/v1/pair", body)
            assertEquals(200, applied.status)
            assertEquals("applied", applied.text("status"))
            assertEquals(1, device.snapshot().clientIds.size)
        }
        Bench(this).run {
            val offerJson = firstOffer()
            delay(1_000)
            val a = client()
            val offer = a.client.decodeOffer(offerJson)
            delay(59_000)
            val error = failure { a.client.pair(offer) }
            assertEquals(PairingFailure.REJECTED, error.failure)
            assertEquals(ErrorCode.OFFER_EXPIRED, error.code)
            assertEquals(listOf(409), a.transport.statuses, "the device, not the client, decided the expiry")
            val snapshot = device.snapshot()
            assertTrue(snapshot.clientIds.isEmpty())
            assertFalse(snapshot.confirmationPending, "an expired offer must not wait for a touch")
            assertTrue(a.store.puts.isEmpty())
            assertNoSecretsLogged()
        }
    }

    // T02-02: only the issuer monotonic clock decides; the client civil clock never does.
    @Test
    fun expiredOfferIsRejected_T02_02_civilClockIgnored() = runTest {
        Bench(this).run {
            var civilOffsetMs = 0L
            val a = client(civil = CivilClock { CIVIL_EPOCH_MS + now + civilOffsetMs })
            val offer = a.client.decodeOffer(firstOffer())
            delay(30_000)
            civilOffsetMs = HOUR_MS
            val paired = pairWithTouch(a, offer)
            assertEquals(D1, paired.deviceId)
            assertEquals(PAIRING_ALIASES, a.store.puts.toSet())
        }
        Bench(this).run {
            var civilOffsetMs = 0L
            val a = client(civil = CivilClock { CIVIL_EPOCH_MS + now + civilOffsetMs })
            val offerJson = firstOffer()
            delay(59_000)
            val offer = a.client.decodeOffer(offerJson)
            delay(1_000)
            civilOffsetMs = -HOUR_MS
            val error = failure { a.client.pair(offer) }
            assertEquals(ErrorCode.OFFER_EXPIRED, error.code)
            assertTrue(device.snapshot().clientIds.isEmpty())
            assertTrue(a.store.puts.isEmpty())
            assertNoSecretsLogged()
        }
    }

    @Test
    fun offerCannotBeReused_T02_03() = runTest {
        Bench(this).run {
            firstOffer()
            val original = pairBody(SECRET_1, name = "Android A")
            assertPending(post("/v1/pair", original))
            tap()
            // final_at_ms is the valid touch; the first 200 is fetched 5 000 ms later, so the retention cannot
            // be counted from the first delivery (D15).
            val finalAt = now
            delay(5_000)
            val applied = post("/v1/pair", original)
            assertEquals(200, applied.status)
            val credentialA = assertNotNull(applied.pairing()?.get("credential")?.jsonPrimitive?.content)

            assertRejected(post("/v1/pair", pairBody(SECRET_1, name = "Android A")), 409, ErrorCode.OFFER_CONSUMED)
            assertRejected(post("/v1/pair", pairBody(SECRET_1, name = "Windows B")), 409, ErrorCode.OFFER_CONSUMED)

            delay(finalAt + 29_999 - now)
            val retained = post("/v1/pair", original)
            assertEquals(200, retained.status)
            assertEquals(applied.json, retained.json, "an exact repeat returns the original result")
            delay(1)
            assertRejected(post("/v1/pair", original), 409, ErrorCode.OFFER_CONSUMED, "now == final_at_ms + 30 000")

            assertEquals(200, getState(credentialA).status)
            val snapshot = device.snapshot()
            assertEquals(1, snapshot.clientIds.size)
            assertFalse(snapshot.confirmationPending, "no new touch is requested")
            assertNoSecretsLogged()
        }
    }

    @Test
    fun concurrentPairWithSameOfferHasOneWinner_T02_04() = runTest {
        Bench(this).run {
            val offerJson = firstOffer()
            val a = client(name = "Android A")
            val b = client(name = "Android B")
            val offers = listOf(a, b).map { it.client.decodeOffer(offerJson) }
            launch {
                delay(100)
                val pressed = now
                delay(400)
                device.touch(pressed, now)
            }
            val outcomes = listOf(a, b).zip(offers).map { (side, offer) ->
                async { outcome { side.client.pair(offer) } }
            }.awaitAll()

            val winners = outcomes.filterIsInstance<PairedDevice>()
            assertEquals(1, winners.size)
            val loser = outcomes.filterIsInstance<PairingException>().single()
            assertEquals(ErrorCode.OFFER_CONSUMED, loser.code)
            val stores = listOf(a.store, b.store)
            assertEquals(1, stores.count { it.puts.isNotEmpty() }, "only the winner writes")
            assertEquals(PAIRING_ALIASES, stores.single { it.puts.isNotEmpty() }.puts.toSet())
            assertEquals(2, stores.sumOf { it.puts.size }, "a single pair of writes in total")
            assertEquals(listOf(winners.single().clientId), device.snapshot().clientIds)
            assertNoSecretsLogged()
        }
    }

    @Test
    fun offerForAnotherDeviceIsRejected_T02_05() = runTest {
        // The address answers as D2: the client aborts before sending the secret.
        Bench(this).run {
            val other = Bench(this@runTest, D2, FP2)
            val a = client(presented = FP2, target = other.device)
            val error = failure { a.client.pair(a.client.decodeOffer(firstOffer())) }
            assertEquals(PairingFailure.IDENTITY_MISMATCH, error.failure)
            assertEquals(0, a.transport.applicationBytes)
            assertTrue(a.transport.handshakes.isNotEmpty() && a.transport.handshakes.none { it })
            assertTrue(a.store.puts.isEmpty())
            assertEquals(OfferState.ACTIVE, device.snapshot().offerState)
            assertTrue(other.device.snapshot().clientIds.isEmpty())
            assertNoSecretsLogged()
        }
        // D1 receives a request naming D2: DEVICE_MISMATCH, offer untouched.
        Bench(this).run {
            firstOffer()
            assertRejected(post("/v1/pair", pairBody(SECRET_1, deviceId = D2)), 409, ErrorCode.DEVICE_MISMATCH)
            val snapshot = device.snapshot()
            assertTrue(snapshot.clientIds.isEmpty())
            assertEquals(OfferState.ACTIVE, snapshot.offerState)
            assertPending(post("/v1/pair", pairBody(SECRET_1)), "the offer was not consumed")
        }
    }

    @Test
    fun malformedOfferIsRejectedLocally_T02_06() = runTest {
        Bench(this).run {
            val a = client()
            val valid = a.client.decodeOffer(offerJson())
            assertEquals(D1, valid.deviceId)
            assertEquals(FP1, valid.certificateFingerprint)
            assertEquals(now + 60_000, valid.expiresAt)

            val malformed = mapOf(
                "truncated fingerprint" to offerJson(fingerprint = "AA:BB"),
                "non-canonical device_id" to offerJson(deviceId = D1.uppercase()),
                "empty secret" to offerJson(secret = ""),
                "unknown field" to offerJson { put("extra", 1) },
                "repeated field" to offerJson().replaceFirst("{", "{\"version\":1,"),
                "foreign client_kind" to offerJson(clientKind = "windows"),
            )
            for ((variant, payload) in malformed) {
                val error = failure { a.client.decodeOffer(payload) }
                assertEquals(PairingFailure.MALFORMED_OFFER, error.failure, variant)
                assertFalse(SECRET_PREFIX in error.toString(), "$variant: the error shows no secret")
            }
            assertTrue(a.transport.handshakes.isEmpty(), "no connection is opened")
            assertTrue(a.store.puts.isEmpty())
            assertNoSecretsLogged()
        }
    }

    @Test
    fun wrongFingerprintNeverSendsCredentials_T02_07() = runTest {
        Bench(this).run {
            val a = client(presented = FP99)
            val error = failure { a.client.pair(a.client.decodeOffer(firstOffer())) }
            assertEquals(PairingFailure.IDENTITY_MISMATCH, error.failure)
            assertEquals(0, a.transport.applicationBytes, "no request, Authorization or secret")
            assertTrue(a.transport.handshakes.isNotEmpty() && a.transport.handshakes.none { it })
            assertTrue(a.store.puts.isEmpty())
            assertEquals(OfferState.ACTIVE, device.snapshot().offerState)
            assertNoSecretsLogged()
        }
        // D1 is already pinned with FP1: an offer naming D1 with another key never replaces the pin (D15).
        Bench(this).run {
            val a = pairFirst()
            val pinBefore = a.client.store.values.getValue(PIN_ALIAS).copyOf()
            val putsBefore = a.client.store.puts.size
            val forged = Json.parseToJsonElement(requestOffer(a, "android")).jsonObject
                .let { JsonObject(it + ("fingerprint" to JsonPrimitive(FP99))) }.toString()
            val other = client(presented = FP99, store = a.client.store)
            failure { pairWithTouch(other, other.client.decodeOffer(forged)) }
            assertEquals(putsBefore, a.client.store.puts.size, "no alias is written")
            assertContentEquals(pinBefore, a.client.store.values.getValue(PIN_ALIAS))
            assertEquals(a.credential, a.client.store.credential())

            // A PairedDevice naming another key is not a source of trust: only the pin in SecretStore is (D15).
            val impostor = client(presented = FP99, store = a.client.store)
            val forgedDevice = PairedDevice(D1, FP99, a.device.clientId, ClientPlatform.ANDROID, HOST, 443)
            assertFalse(impostor.client.checkAccess(forgedDevice))
            assertEquals(0, impostor.transport.applicationBytes, "the credential is not sent to another key")

            // The board answers with another key (e.g. after a physical reset): nothing is replaced or deleted.
            val reset = client(presented = FP99, store = a.client.store)
            val result = outcomeAny { reset.client.checkAccess(a.device) }
            assertTrue(result == false || result is PairingException, "access is not granted")
            assertEquals(0, reset.transport.applicationBytes, "no credential is sent")
            assertEquals(PAIRING_ALIASES, a.client.store.values.keys, "the old aliases are kept")
            assertContentEquals(pinBefore, a.client.store.values.getValue(PIN_ALIAS))
            assertNoSecretsLogged()
        }
    }

    @Test
    fun noTouchDoesNotPair_T02_10() = runTest {
        // No touch at all: 202, then CONFIRMATION_EXPIRED once the 15 000 ms window ends.
        Bench(this).run {
            val a = client()
            val error = failure { a.client.pair(a.client.decodeOffer(firstOffer())) }
            assertEquals(ErrorCode.CONFIRMATION_EXPIRED, error.code)
            assertEquals(202, a.transport.statuses.first())
            assertEquals(409, a.transport.statuses.last())
            assertTrue(now >= 15_000)
            val snapshot = device.snapshot()
            assertTrue(snapshot.clientIds.isEmpty())
            assertEquals(OfferState.CONSUMED, snapshot.offerState)
            assertTrue(a.store.puts.isEmpty())
            assertRejected(post("/v1/pair", pairBody(SECRET_1)), 409, ErrorCode.OFFER_CONSUMED)
            assertNoSecretsLogged()
        }
        // A press released at reserved_at_ms + 15 000 does not complete it.
        Bench(this).run {
            // The first case already advanced the shared virtual clock: times are relative to this reservation.
            val reservedAt = now
            firstOffer()
            val body = pairBody(SECRET_1)
            assertPending(post("/v1/pair", body))
            delay(15_000)
            device.touch(reservedAt + 14_000, reservedAt + 15_000)
            assertRejected(post("/v1/pair", body), 409, ErrorCode.CONFIRMATION_EXPIRED)
            val snapshot = device.snapshot()
            assertTrue(snapshot.clientIds.isEmpty())
            assertEquals(OfferState.CONSUMED, snapshot.offerState)
            // The rejection is retained from the window expiry (final_at_ms = reservedAt + 15 000) for 30 000 ms (D15).
            delay(reservedAt + 44_999 - now)
            assertRejected(post("/v1/pair", body), 409, ErrorCode.CONFIRMATION_EXPIRED)
            delay(1)
            assertRejected(post("/v1/pair", body), 409, ErrorCode.OFFER_CONSUMED)
        }
    }

    @Test
    fun firstClientPairsAfterTouch_T02_12() = runTest {
        Bench(this).run {
            val hello = usb("hello")
            assertEquals("applied", hello.text("status"))
            assertEquals(D1, hello.text("device_id"))
            assertEquals(FP1, hello.text("fingerprint"))
            assertEquals(JsonNull, hello["host"])
            assertEquals(HOST, usb("wifi.set") { put("ssid", WIFI_SSID); put("password", WIFI_PASSWORD) }.text("host"))
            val created = usb("offer.create") { put("client_kind", "android") }
            assertEquals("applied", created.text("status"))
            val offerJson = assertNotNull(created["offer"] as? JsonObject).toString()

            val a = client()
            val offer = a.client.decodeOffer(offerJson)
            assertEquals(HOST, offer.host)
            val paired = pairWithTouch(a, offer)
            assertEquals(D1, paired.deviceId)
            assertEquals(FP1, paired.certificateFingerprint)
            assertEquals(ClientPlatform.ANDROID, paired.clientKind)
            assertTrue(UUID.matches(paired.clientId))
            assertEquals(202, a.transport.statuses.first())
            assertEquals(200, a.transport.statuses.last())
            assertEquals(listOf(PIN_ALIAS, CREDENTIAL_ALIAS), a.store.puts, "first /pin, then the credential")
            val pin = Json.parseToJsonElement(a.store.values.getValue(PIN_ALIAS).decodeToString()).jsonObject
            assertEquals(
                buildJsonObject {
                    put("device_id", D1)
                    put("fingerprint", FP1)
                    put("host", HOST)
                    put("port", 443)
                    put("client_id", paired.clientId)
                    put("client_kind", "android")
                },
                pin,
                "exactly the six pin fields",
            )

            val state = getState(a.store.credential())
            assertEquals(200, state.status)
            assertEquals(STATE_FIELDS, state.json.keys)
            val snapshot = device.snapshot()
            assertEquals(listOf(paired.clientId), snapshot.clientIds)
            assertEquals(OfferState.CONSUMED, snapshot.offerState)
            assertRejected(post("/v1/pair", pairBody(SECRET_1)), 409, ErrorCode.OFFER_CONSUMED)
            assertNoSecretsLogged()
        }
    }

    @Test
    fun secondClientNeedsAuthorizedOfferAndTouch_T02_13() = runTest {
        Bench(this).run {
            val a = pairFirst()
            val credentialBefore = a.client.store.values.getValue("pairing/$D1").copyOf()
            val pinBefore = a.client.store.values.getValue(PIN_ALIAS).copyOf()
            val offerJson = requestOffer(a, "windows")
            val b = client(ClientPlatform.WINDOWS, "Windows B")
            val pairedB = pairWithTouch(b, b.client.decodeOffer(offerJson))
            assertNotEquals(a.device.clientId, pairedB.clientId)
            assertEquals(ClientPlatform.WINDOWS, pairedB.clientKind)
            assertEquals(PAIRING_ALIASES, b.store.puts.toSet())
            assertEquals(200, getState(a.credential).status)
            assertContentEquals(credentialBefore, a.client.store.values.getValue("pairing/$D1"))
            assertEquals(PAIRING_ALIASES, a.client.store.values.keys, "A keeps both aliases")
            assertContentEquals(pinBefore, a.client.store.values.getValue(PIN_ALIAS))
            assertEquals(listOf(a.device.clientId, pairedB.clientId).sorted(), device.snapshot().clientIds.sorted())
            assertNoSecretsLogged()
        }
    }

    @Test
    fun pairingWithoutAuthorizedOfferIsRejected_T02_14() = runTest {
        Bench(this).run {
            val a = pairFirst()
            val forged = pairBody(SECRET_FORGED, name = "Windows B")
            assertUnauthenticated(post("/v1/pair", forged))
            tap()
            assertUnauthenticated(post("/v1/pair", forged))
            val snapshot = device.snapshot()
            assertEquals(listOf(a.device.clientId), snapshot.clientIds)
            assertFalse(snapshot.confirmationPending)
            assertEquals(200, getState(a.credential).status)
            assertNoSecretsLogged()
        }
    }

    @Test
    fun revokedClientCannotReadState_T02_15() = runTest {
        Bench(this).run {
            val a = pairFirst()
            val b = pairSecond(a)
            val revoke = revokeBody(b, a.device.clientId)
            val pending = post("/v1/clients/revoke", revoke, b.credential)
            assertPending(pending)
            tap()
            val applied = post("/v1/clients/revoke", revoke, b.credential)
            assertEquals(200, applied.status)
            assertEquals("applied", applied.text("status"))

            val denied = getState(a.credential)
            assertUnauthenticated(denied)
            assertNoState(denied)
            assertEquals(200, getState(b.credential).status)
            assertEquals(listOf(b.device.clientId), device.snapshot().clientIds)

            // A deletes both aliases only after two consecutive 401 with a correct handshake (D15).
            assertFalse(a.client.client.checkAccess(a.device))
            assertTrue(a.client.transport.handshakes.last(), "the handshake used the pinned key")
            assertEquals(PAIRING_ALIASES, a.client.store.values.keys, "a single 401 keeps the aliases")
            assertFalse(a.client.client.checkAccess(a.device))
            assertTrue(a.client.store.values.isEmpty(), "the second consecutive 401 deletes them")
            assertTrue(b.client.client.checkAccess(b.device))
            assertEquals(PAIRING_ALIASES, b.client.store.values.keys)
        }
        // Isolated 401s (401, 200, 401) keep the aliases; the next consecutive 401 deletes them.
        Bench(this).run {
            val a = pairFirst()
            val replies = ArrayDeque(listOf(401, 200, 401, 401))
            val scripted = client(store = a.client.store, handler = { request ->
                if (replies.removeFirst() == 200) device.handle(request) else unauthenticatedReply()
            })
            assertFalse(scripted.client.checkAccess(a.device))
            assertTrue(scripted.client.checkAccess(a.device))
            assertFalse(scripted.client.checkAccess(a.device))
            assertEquals(PAIRING_ALIASES, a.client.store.values.keys, "no two consecutive 401 yet")
            assertFalse(scripted.client.checkAccess(a.device))
            assertTrue(a.client.store.values.isEmpty())
            assertNoSecretsLogged()
        }
    }

    @Test
    fun revokedClientCannotReuseCachedReplies_T02_16() = runTest {
        Bench(this).run {
            val a = pairFirst()
            val b = pairSecond(a)
            val acquired = post("/v1/control/acquire", controlBody(a), a.credential)
            assertEquals(200, acquired.status)
            val command = commandBody(a, leaseEpoch = 1, durationMs = 5000)
            val appliedAt = now
            assertEquals(200, post("/v1/commands", command, a.credential).status)
            val before = getState(b.credential).json
            delay(500)
            assertEquals(200, post("/v1/clients/revoke", revokeBody(a, a.device.clientId), a.credential).status)

            assertUnauthenticated(post("/v1/commands", command, a.credential))
            assertUnauthenticated(post("/v1/control/acquire", controlBody(a), a.credential))

            val state = getState(b.credential).json
            assertEquals(JsonNull, state["owner_client_id"], "the lease ends like a release")
            assertEquals(0L, state["lease_remaining_ms"]?.jsonPrimitive?.longOrNull)
            val unchanged = setOf("version", "boot_id", "expression", "lease_epoch")
            assertEquals(before.filterKeys { it in unchanged }, state.filterKeys { it in unchanged }, "epoch kept")
            // The original order ends at appliedAt + 5000; a replay 500 ms later would still show it at + 5200.
            delay(appliedAt + 5_200 - now)
            assertEquals("idle", getState(b.credential).json.text("expression"), "no second effect")
            assertNoSecretsLogged()
        }
    }

    @Test
    fun foreignClientIsRejected_T02_17() = runTest {
        Bench(this).run {
            val a = pairFirst()
            // Same body for an unknown and an absent credential (D15).
            assertUnauthenticated(getState(CREDENTIAL_X))
            assertUnauthenticated(getState(null))
            val acquireBody = controlBody(CLIENT_X, sequence = 1)
            assertUnauthenticated(post("/v1/control/acquire", acquireBody, CREDENTIAL_X))
            assertUnauthenticated(post("/v1/control/acquire", acquireBody, null))
            val seen = getState(a.credential).json
            assertEquals(JsonNull, seen["owner_client_id"])
            assertEquals(0L, seen["lease_epoch"]?.jsonPrimitive?.longOrNull)
            assertEquals(listOf(a.device.clientId), device.snapshot().clientIds)
            assertNoSecretsLogged()
        }
    }

    @Test
    fun pairingSecretOnlyAuthenticatesPairRoute_T02_18() = runTest {
        Bench(this).run {
            val a = pairFirst()
            requestOffer(a, "windows")
            assertUnauthenticated(getState(SECRET_2))
            assertUnauthenticated(post("/v1/control/acquire", controlBody(a.device.clientId, sequence = 10), SECRET_2))
            assertUnauthenticated(post("/v1/commands", commandBody(a.device.clientId, 11, leaseEpoch = 1), SECRET_2))
            val seen = getState(a.credential).json
            assertEquals(JsonNull, seen["owner_client_id"], "no lease was granted")
            assertEquals(0L, seen["lease_epoch"]?.jsonPrimitive?.longOrNull)
            assertEquals("idle", seen.text("expression"))
            val before = device.snapshot()
            assertEquals(listOf(a.device.clientId), before.clientIds)
            assertEquals(OfferState.ACTIVE, before.offerState)
            assertPending(post("/v1/pair", pairBody(SECRET_2, name = "Windows B")), "the offer still reserves")
            assertEquals(OfferState.RESERVED, device.snapshot().offerState)
            assertNoSecretsLogged()
        }
    }

    @Test
    fun secretsAbsentFromLogs_T02_20() = runTest {
        Bench(this).run {
            val a = pairFirst()

            val wrongOffer = requestOffer(a, "android")
            val wrong = client(presented = FP99)
            val decodedWrong = wrong.client.decodeOffer(wrongOffer)
            val identityError = failure { wrong.client.pair(decodedWrong) }

            val lateOffer = requestOffer(a, "android")
            val issuedAt = now
            delay(1_000)
            val late = client(name = "Android C")
            val decodedLate = late.client.decodeOffer(lateOffer)
            delay(issuedAt + 60_000 - now)
            val expiredError = failure { late.client.pair(decodedLate) }
            assertEquals(ErrorCode.OFFER_EXPIRED, expiredError.code)

            assertEquals(200, post("/v1/clients/revoke", revokeBody(a, a.device.clientId), a.credential).status)

            val texts = log.lines + listOf(
                a.offer.toString(), decodedWrong.toString(), decodedLate.toString(), a.device.toString(),
                identityError.toString(), expiredError.toString(),
            )
            for (text in texts) assertNoSecret(text)
            // Each event is identifiable through values the contract allows to log.
            assertTrue(log.lines.count { a.device.clientId in it } >= 2, "pairing and revocation of A")
            assertTrue(log.lines.any { PairingFailure.IDENTITY_MISMATCH.name in it }, "wrong fingerprint")
            assertTrue(log.lines.any { ErrorCode.OFFER_EXPIRED.name in it }, "expired offer")
        }
    }

    @Test
    fun secretStoreRoundTripAndDelete_T02_22() = runTest {
        // This half checks the in-memory double; step 4 runs the same contract on WindowsSecretStore.
        val store = RecordingSecretStore()
        assertSecretStoreContract(store, "pairing/$D1", SECRET_1.encodeToByteArray())
        assertTrue(store.values.isEmpty(), "no value remains after delete")

        // A failed pairing (as in T02-07 and T02-10) never calls put.
        Bench(this).run {
            val offerJson = firstOffer()
            val wrong = client(presented = FP99)
            failure { wrong.client.pair(wrong.client.decodeOffer(offerJson)) }
            assertTrue(wrong.store.puts.isEmpty())
            val untouched = client()
            failure { untouched.client.pair(untouched.client.decodeOffer(offerJson)) }
            assertTrue(untouched.store.puts.isEmpty())
        }

        // If either write fails, both aliases are deleted and the pairing fails (D15).
        for (failOn in listOf(PIN_ALIAS, CREDENTIAL_ALIAS)) {
            Bench(this).run {
                val failing = client(store = RecordingSecretStore(failOn = failOn))
                val error = failure { pairWithTouch(failing, failing.client.decodeOffer(firstOffer())) }
                assertEquals(PairingFailure.SECRET_STORE_FAILED, error.failure, failOn)
                assertEquals(PIN_ALIAS, failing.store.puts.first(), "/pin is written first")
                assertTrue(failing.store.values.isEmpty(), "$failOn: no alias remains")
            }
        }

        // Reading: paired only with both aliases and a valid /pin; otherwise the other alias is deleted (D15).
        Bench(this).run {
            val a = pairFirst()
            assertEquals(a.device.clientId, assertNotNull(a.client.client.loadPaired(D1)).clientId)
            val pin = a.client.store.values.getValue(PIN_ALIAS)
            val credential = a.client.store.values.getValue(CREDENTIAL_ALIAS)
            val broken = mapOf(
                "credential only" to mapOf(CREDENTIAL_ALIAS to credential),
                "pin only" to mapOf(PIN_ALIAS to pin),
                "damaged pin" to mapOf(PIN_ALIAS to "{".encodeToByteArray(), CREDENTIAL_ALIAS to credential),
                "pin for another device" to mapOf(
                    PIN_ALIAS to pin.decodeToString().replace(D1, D2).encodeToByteArray(),
                    CREDENTIAL_ALIAS to credential,
                ),
            )
            for ((variant, entries) in broken) {
                a.client.store.values.clear()
                a.client.store.values.putAll(entries)
                assertNull(a.client.client.loadPaired(D1), variant)
                assertTrue(a.client.store.values.isEmpty(), "$variant: the other alias is deleted")
            }
        }

        // Manual forget deletes both aliases.
        Bench(this).run {
            val a = pairFirst()
            assertEquals(PAIRING_ALIASES, a.client.store.values.keys)
            a.client.client.forget(a.device)
            assertTrue(a.client.store.values.isEmpty())
        }
    }

    @Test
    fun revokingAnotherClientRequiresTouch_T02_26() = runTest {
        // B revokes A and nobody touches.
        Bench(this).run {
            val a = pairFirst()
            val b = pairSecond(a)
            val revoke = revokeBody(b, a.device.clientId)
            assertPending(post("/v1/clients/revoke", revoke, b.credential))
            delay(15_000)
            assertRejected(post("/v1/clients/revoke", revoke, b.credential), 409, ErrorCode.CONFIRMATION_EXPIRED)
            val snapshot = device.snapshot()
            assertTrue(a.device.clientId in snapshot.clientIds)
            assertFalse(snapshot.confirmationPending)
            assertEquals(200, getState(a.credential).status)
            assertTrue(a.client.client.checkAccess(a.device))
            assertEquals(PAIRING_ALIASES, a.client.store.values.keys, "A keeps both aliases")
        }
        // A revokes itself: applied at once, without touch.
        Bench(this).run {
            val a = pairFirst()
            val b = pairSecond(a)
            val applied = post("/v1/clients/revoke", revokeBody(a, a.device.clientId), a.credential)
            assertEquals(200, applied.status)
            assertEquals("applied", applied.text("status"))
            assertUnauthenticated(getState(a.credential))
            // Detected as a received revocation: the aliases go after two consecutive 401 (D15).
            assertFalse(a.client.client.checkAccess(a.device))
            assertFalse(a.client.client.checkAccess(a.device))
            assertTrue(a.client.store.values.isEmpty())
            val snapshot = device.snapshot()
            assertEquals(listOf(b.device.clientId), snapshot.clientIds)
            assertFalse(snapshot.confirmationPending)
            assertNoSecretsLogged()
        }
    }

    @Test
    fun usbOfferRejectedWhenAlreadyPaired_T02_27() = runTest {
        Bench(this).run {
            val a = pairFirst()
            // Still inside the same provisioning mode (< 300 000 ms since boot).
            assertEquals("applied", usb("hello").text("status"))
            assertEquals(
                "applied",
                usb("wifi.set") { put("ssid", WIFI_SSID); put("password", WIFI_PASSWORD) }.text("status"),
            )
            val rejected = usb("offer.create") { put("client_kind", "windows") }
            assertEquals("rejected", rejected.text("status"))
            assertEquals("ALREADY_PAIRED", rejected.text("code"))
            assertTrue(rejected["offer"] == null || rejected["offer"] == JsonNull, "no offer over USB")
            assertFalse(SECRET_PREFIX in rejected.toString())
            val snapshot = device.snapshot()
            assertEquals(listOf(a.device.clientId), snapshot.clientIds)
            assertEquals(OfferState.CONSUMED, snapshot.offerState, "no new offer was issued")

            // Paired and without network: ALREADY_PAIRED is checked first (D15).
            device.networkLost()
            val noNetwork = usb("offer.create") { put("client_kind", "windows") }
            assertEquals("ALREADY_PAIRED", noNetwork.text("code"))
            assertNoSecretsLogged()
        }
    }

    @Test
    fun usbOfferRequiresNetwork_T02_28() = runTest {
        Bench(this).run {
            assertEquals(JsonNull, usb("hello")["host"])
            val rejected = usb("offer.create") { put("client_kind", "android") }
            assertEquals("rejected", rejected.text("status"))
            assertEquals("NETWORK_REQUIRED", rejected.text("code"))
            assertTrue(rejected["offer"] == null || rejected["offer"] == JsonNull, "no offer over USB")
            assertFalse(SECRET_PREFIX in rejected.toString(), "no secret over USB")
            assertNull(device.snapshot().offerState, "no offer was issued")

            usb("wifi.set") {
                put("ssid", WIFI_SSID)
                put("password", WIFI_PASSWORD)
            }
            assertEquals("applied", usb("offer.create") { put("client_kind", "android") }.text("status"))

            // The network is lost before any client paired: NETWORK_REQUIRED again.
            device.networkLost()
            assertEquals("NETWORK_REQUIRED", usb("offer.create") { put("client_kind", "android") }.text("code"))
            assertNoSecretsLogged()
        }
    }

    @Test
    fun localDeadlineOnlyGatesFirstRequest_T02_29() = runTest {
        // Local deadline passed (now >= expiresAt): nothing is sent.
        Bench(this).run {
            val offerJson = firstOffer()
            val a = client()
            val offer = a.client.decodeOffer(offerJson)
            delay(offer.expiresAt - now)
            val error = failure { a.client.pair(offer) }
            assertEquals(PairingFailure.LOCAL_OFFER_EXPIRED, error.failure)
            assertTrue(a.transport.handshakes.isEmpty(), "no connection is opened")
            assertTrue(a.store.puts.isEmpty())
            assertEquals(OfferState.ACTIVE, device.snapshot().offerState)
        }
        // After the first 202 the client keeps repeating past expiresAt: the device decides.
        Bench(this).run {
            val a = client()
            val offer = a.client.decodeOffer(firstOffer())
            delay(59_000)
            launch {
                delay(2_000)
                val pressed = now
                delay(500)
                device.touch(pressed, now)
            }
            val paired = a.client.pair(offer)
            assertEquals(D1, paired.deviceId)
            assertEquals(202, a.transport.statuses.first())
            assertEquals(200, a.transport.statuses.last())
            assertTrue(a.transport.sentAt.any { it >= offer.expiresAt }, "repeated after the local deadline")
            assertEquals(listOf(PIN_ALIAS, CREDENTIAL_ALIAS), a.store.puts)
        }
    }

    @Test
    fun pendingPairingStopsAfterRetryCap_T02_30() = runTest {
        Bench(this).run {
            // A device that never gives a final answer.
            val a = client(handler = { request -> pendingReply(request) })
            val offer = a.client.decodeOffer(offerJson())
            val error = failure { a.client.pair(offer) }
            assertEquals(PairingFailure.UNCONFIRMED, error.failure)
            // The cap counts from the first request sent (D15).
            val first = a.transport.sentAt.first()
            assertTrue(a.transport.sentAt.last() in first + 19_000..first + 20_000, "repeats until the 20 000 ms cap")
            assertTrue(now - first <= 20_000, "gives up at the cap")
            assertTrue(a.transport.sentAt.zipWithNext().all { (x, y) -> y - x == 1_000L }, "every 1 000 ms")
            assertEquals(1, a.transport.bodies.toSet().size, "always the exact same request")
            assertTrue(a.store.puts.isEmpty())
            assertNoSecretsLogged()
        }
    }

    // D15: the 30 000 ms retention lets the client recover a lost 200 by repeating the exact request.
    @Test
    fun lostFinalReplyIsRecoveredByRepeating_T02_30() = runTest {
        Bench(this).run {
            var dropped = 0
            val a = client(handler = { request ->
                val reply = device.handle(request)
                if (reply.status == 200 && dropped++ == 0) throw IllegalStateException("connection reset")
                reply
            })
            val paired = pairWithTouch(a, a.client.decodeOffer(firstOffer()))
            assertEquals(1, dropped - 1, "the first 200 was lost and the repeat received the retained one")
            assertEquals(listOf(paired.clientId), device.snapshot().clientIds)
            assertEquals(listOf(PIN_ALIAS, CREDENTIAL_ALIAS), a.store.puts)
            assertEquals(1, a.transport.bodies.toSet().size, "always the exact same request")
            assertNoSecretsLogged()
        }
    }

    // ESTUDIO_Y_EVENTOS.md: the release instant decides, even if the touch is reported after the window ended.
    @Test
    fun lateTouchReportIsDecidedByRelease_T02_10() = runTest {
        Bench(this).run {
            val reservedAt = now
            firstOffer()
            val body = pairBody(SECRET_1)
            assertPending(post("/v1/pair", body))
            delay(15_350)
            device.touch(reservedAt + 14_000, reservedAt + 14_999)
            assertEquals(200, post("/v1/pair", body).status, "released inside the window")
            assertEquals(1, device.snapshot().clientIds.size)
        }
        Bench(this).run {
            val reservedAt = now
            firstOffer()
            val body = pairBody(SECRET_1)
            assertPending(post("/v1/pair", body))
            delay(15_350)
            device.touch(reservedAt + 14_000, reservedAt + 15_000)
            assertRejected(post("/v1/pair", body), 409, ErrorCode.CONFIRMATION_EXPIRED, "released at the window end")
            assertTrue(device.snapshot().clientIds.isEmpty())
        }
    }

    // D15: the 20 000 ms cap also bounds a request in flight.
    @Test
    fun hungRequestStopsAtRetryCap_T02_30() = runTest {
        Bench(this).run {
            val a = client(handler = { awaitCancellation() })
            val error = failure { a.client.pair(a.client.decodeOffer(offerJson())) }
            assertEquals(PairingFailure.UNCONFIRMED, error.failure)
            assertTrue(now - a.transport.sentAt.first() <= 20_000, "gives up at the cap")
            assertTrue(a.store.puts.isEmpty())
        }
    }

    // A reply larger than 4 096 bytes or for another request_id is not trusted.
    @Test
    fun foreignOrOversizedReplyIsUnexpected_T02_30() = runTest {
        Bench(this).run {
            val replies = listOf<(WireRequest) -> WireResponse>(
                { WireResponse(202, pendingReply(it).body.replace(requestIdOf(it.body)!!, CLIENT_X)) },
                { WireResponse(202, pendingReply(it).body.replaceFirst("{", "{\"pad\":\"" + "x".repeat(4_096) + "\",")) },
            )
            for (reply in replies) {
                val a = client(handler = { reply(it) })
                val error = failure { a.client.pair(a.client.decodeOffer(offerJson())) }
                assertEquals(PairingFailure.UNEXPECTED_RESPONSE, error.failure)
                assertEquals(1, a.transport.sentAt.size, "no repetition")
                assertTrue(a.store.puts.isEmpty())
            }
        }
    }

    // Pairing again with the same pinned key: both aliases are deleted before the new ones are written.
    @Test
    fun repairingDeletesBothAliasesFirst_T02_13() = runTest {
        Bench(this).run {
            val a = pairFirst()
            val again = client(store = a.client.store)
            val paired = pairWithTouch(again, again.client.decodeOffer(requestOffer(a, "android")))
            assertNotEquals(a.device.clientId, paired.clientId)
            assertEquals(
                listOf("delete:$PIN_ALIAS", "delete:$CREDENTIAL_ALIAS", "put:$PIN_ALIAS", "put:$CREDENTIAL_ALIAS"),
                a.client.store.ops.takeLast(4),
            )
            val pin = Json.parseToJsonElement(a.client.store.values.getValue(PIN_ALIAS).decodeToString()).jsonObject
            assertEquals(paired.clientId, pin.text("client_id"))
            assertNoSecretsLogged()
        }
    }

    // Without a network the board is unreachable: a request for an offer has no effect (sequence, offer, cache).
    @Test
    fun offerRequestWithoutNetworkHasNoEffect_T02_28() = runTest {
        Bench(this).run {
            val a = pairFirst()
            val body = buildJsonObject {
                put("version", 1)
                put("request_id", nextRequestId())
                put("client_id", a.device.clientId)
                put("boot_id", BOOT)
                put("sequence", 1)
                put("client_kind", "windows")
            }.toString()
            device.networkLost()
            assertFailsWith<IllegalStateException> { post("/v1/pair/offers", body, a.credential) }
            assertEquals(OfferState.CONSUMED, device.snapshot().offerState, "no offer was issued")
            usb("wifi.set") { put("ssid", WIFI_SSID); put("password", WIFI_PASSWORD) }
            val reply = post("/v1/pair/offers", body, a.credential)
            assertEquals(200, reply.status, "the sequence was not consumed")
            assertEquals("applied", reply.text("status"))
            assertNoSecretsLogged()
        }
    }

    @Test
    fun storageFailureConsumesOffer_T02_31() = runTest {
        Bench(this, storage = RegistryStorage { false }).run {
            firstOffer()
            val body = pairBody(SECRET_1)
            assertPending(post("/v1/pair", body))
            tap()
            val failed = post("/v1/pair", body)
            assertRejected(failed, 500, ErrorCode.STORAGE_FAILED)
            val snapshot = device.snapshot()
            assertTrue(snapshot.clientIds.isEmpty(), "the client is not registered")
            assertEquals(OfferState.CONSUMED, snapshot.offerState, "STORAGE_FAILED leaves the offer consumed")
            assertRejected(post("/v1/pair", body), 500, ErrorCode.STORAGE_FAILED)

            // A new offer replaces the old one: the old secret no longer authenticates (D15).
            assertEquals("applied", usb("offer.create") { put("client_kind", "android") }.text("status"))
            assertUnauthenticated(post("/v1/pair", body))
            assertNoSecretsLogged()
        }
    }
}

// --- Synthetic data (docs/pruebas/T02-casos.md, "Datos sintéticos comunes") ---

private const val D1 = "00000000-0000-4000-8000-0000000000d1"
private const val D2 = "00000000-0000-4000-8000-0000000000d2"
private const val CLIENT_X = "00000000-0000-4000-8000-00000000000f"
private const val BOOT = "33333333-3333-4333-8333-333333333333"
private const val HOST = "192.168.1.50"
private const val WIFI_SSID = "TEST-ONLY-NETWORK"
private const val WIFI_PASSWORD = "TEST-ONLY-WIFI-PASSWORD"
private const val USB_PREFIX = "@pp1 "
private const val SECRET_PREFIX = "TEST-ONLY-SECRET"
private const val CREDENTIAL_PREFIX = "TEST-ONLY-CREDENTIAL"
private const val CIVIL_EPOCH_MS = 1_795_000_000_000L
private const val HOUR_MS = 3_600_000L

/** `AA:BB:CC:...:nn` of the case list, in wire format (64 lowercase hex). */
private fun fingerprint(suffix: String) = "0".repeat(62) + suffix

/** Pads a synthetic name to the 43 base64url characters the contract requires. */
private fun synthetic(name: String) = name.padEnd(43, 'x')

private val FP1 = fingerprint("01")
private val FP2 = fingerprint("02")
private val FP99 = fingerprint("99")
private val SECRET_1 = synthetic("$SECRET_PREFIX-0001")
private val SECRET_2 = synthetic("$SECRET_PREFIX-0002")
private val SECRET_FORGED = synthetic("$SECRET_PREFIX-9999")
private val CREDENTIAL_X = synthetic("$CREDENTIAL_PREFIX-X")
private const val CREDENTIAL_ALIAS = "pairing/$D1"
private const val PIN_ALIAS = "pairing/$D1/pin"
private val PAIRING_ALIASES = setOf(CREDENTIAL_ALIAS, PIN_ALIAS)
private val UUID = Regex("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")
private val STATE_FIELDS =
    setOf("version", "boot_id", "expression", "owner_client_id", "lease_epoch", "lease_remaining_ms", "uptime_ms")
private val FORBIDDEN_IN_TEXT =
    listOf(SECRET_PREFIX, CREDENTIAL_PREFIX, "TEST-ONLY-WIFI", "Authorization", "Bearer")

private fun assertNoSecret(text: String) {
    for (forbidden in FORBIDDEN_IN_TEXT) assertFalse(forbidden in text, "text must not contain $forbidden")
}

private fun offerJson(
    deviceId: String = D1,
    fingerprint: String = FP1,
    secret: String = SECRET_1,
    clientKind: String = "android",
    extra: JsonObjectBuilder.() -> Unit = {},
): String = buildJsonObject {
    put("version", 1)
    put("device_id", deviceId)
    put("fingerprint", fingerprint)
    put("host", HOST)
    put("port", 443)
    put("client_kind", clientKind)
    put("secret", secret)
    put("expires_in_ms", 60_000)
    extra()
}.toString()

/** Catches only [PairingException]; anything else (e.g. `NotImplementedError`) fails the test as is. */
private suspend fun failure(block: suspend () -> Any?): PairingException {
    try {
        block()
    } catch (e: PairingException) {
        return e
    }
    fail("expected a PairingException")
}

private suspend fun outcomeAny(block: suspend () -> Any): Any =
    try {
        block()
    } catch (e: PairingException) {
        e
    }

private suspend fun outcome(block: suspend () -> PairedDevice): Any =
    try {
        block()
    } catch (e: PairingException) {
        e
    }

// --- Test doubles ---

private class RecordingSecretStore(private val failOn: String? = null) : SecretStore {
    val values = mutableMapOf<String, ByteArray>()
    val puts = mutableListOf<String>()
    val ops = mutableListOf<String>()

    override fun put(alias: String, value: ByteArray) {
        puts += alias
        ops += "put:$alias"
        if (alias == failOn) throw IllegalStateException("simulated store failure")
        values[alias] = value.copyOf()
    }

    override fun get(alias: String): ByteArray? = values[alias]?.copyOf()

    override fun delete(alias: String) {
        ops += "delete:$alias"
        values.remove(alias)
    }

    fun credential(): String = values.getValue("pairing/$D1").decodeToString()
}

private class CapturedLog : PairingLog {
    val lines = mutableListOf<String>()

    override fun log(message: String) {
        lines += message
    }
}

private class SequenceTokens(vararg values: String) : TokenSource {
    private val remaining = values.iterator()

    override fun next(): String = remaining.next()
}

/** Simulated TLS: reports the presented key fingerprint and records what crosses after the handshake. */
private class SimulatedTlsTransport(
    private val presentedFingerprint: String,
    private val clock: MonotonicClock,
    private val handler: suspend (WireRequest) -> WireResponse,
) : TlsTransport {
    val handshakes = mutableListOf<Boolean>()
    val statuses = mutableListOf<Int>()
    val sentAt = mutableListOf<Long>()
    val bodies = mutableListOf<String>()
    var applicationBytes = 0

    override suspend fun open(host: String, port: Int, verifyPeer: (fingerprint: String) -> Boolean): TlsConnection {
        val accepted = verifyPeer(presentedFingerprint)
        handshakes += accepted
        if (!accepted) throw TlsHandshakeException()
        return object : TlsConnection {
            override suspend fun send(request: WireRequest): WireResponse {
                applicationBytes += listOfNotNull(request.method, request.path, request.contentType, request.authorization)
                    .sumOf { it.encodeToByteArray().size } + request.body.encodeToByteArray().size
                sentAt += clock.nowMs()
                bodies += request.body
                return handler(request).also { statuses += it.status }
            }

            override fun close() = Unit
        }
    }
}

private class ClientSide(val client: PairingClient, val store: RecordingSecretStore, val transport: SimulatedTlsTransport)

private class Paired(
    val device: PairedDevice,
    val credential: String,
    val client: ClientSide,
    val offer: PairingOffer,
) {
    var sequence = 0
}

private class Answer(val status: Int, val json: JsonObject) {
    fun text(key: String): String? = (json[key] as? JsonPrimitive)?.contentOrNull

    fun pairing(): JsonObject? = json["pairing"] as? JsonObject
}

private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

private fun assertPending(answer: Answer, message: String? = null) {
    assertEquals(202, answer.status, message)
    assertEquals("pending_confirmation", answer.text("status"), message)
    assertNotNull(answer.json["confirmation"] as? JsonObject, message)
}

private fun assertRejected(answer: Answer, status: Int, code: ErrorCode, message: String? = null) {
    assertEquals(status, answer.status, message)
    assertEquals("rejected", answer.text("status"), message)
    assertEquals(code.name, answer.text("code"), message)
    assertTrue(answer.json["confirmation"] == null || answer.json["confirmation"] == JsonNull, "no confirmation")
    assertNull(answer.pairing())
}

/** The single 401 body of D15 on every route: no request_id echo and no route fields, whatever the cause. */
private fun assertUnauthenticated(answer: Answer) {
    assertEquals(401, answer.status)
    val expected = buildJsonObject {
        put("version", 1)
        put("request_id", JsonNull)
        put("status", "rejected")
        put("state", JsonNull)
        put("code", ErrorCode.UNAUTHENTICATED.name)
    }
    assertEquals(expected, answer.json)
}

private fun unauthenticatedReply(): WireResponse = WireResponse(
    401,
    """{"version":1,"request_id":null,"status":"rejected","state":null,"code":"UNAUTHENTICATED"}""",
)

private fun requestIdOf(body: String): String? = Json.parseToJsonElement(body).jsonObject.text("request_id")

/** 202 `pending_confirmation` for any pairing request, from a device that never decides. */
private fun pendingReply(request: WireRequest): WireResponse = WireResponse(
    202,
    buildJsonObject {
        put("version", 1)
        put("request_id", requestIdOf(request.body))
        put("status", "pending_confirmation")
        put("code", JsonNull)
        put("confirmation", buildJsonObject { put("expires_in_ms", 15_000) })
        put("pairing", JsonNull)
    }.toString(),
)

private fun assertNoState(answer: Answer) {
    assertTrue(answer.json.keys.intersect(STATE_FIELDS - "version").isEmpty(), "no state fields")
    assertTrue(answer.json["state"] == null || answer.json["state"] == JsonNull, "no state object")
}

/** One device under test plus the helpers that drive it at wire level. */
@OptIn(ExperimentalCoroutinesApi::class)
private class Bench(
    private val scope: TestScope,
    deviceId: String = D1,
    fingerprint: String = FP1,
    storage: RegistryStorage = RegistryStorage { true },
) {
    val log = CapturedLog()
    val clock = MonotonicClock { scope.testScheduler.currentTime }
    val now: Long get() = scope.testScheduler.currentTime
    val device = PairingDevice(
        clock,
        DeviceIdentity(deviceId, fingerprint, 443),
        SequenceTokens(*(1..5).map { synthetic("$SECRET_PREFIX-000$it") }.toTypedArray()),
        SequenceTokens(*listOf("A", "B", "C", "D").map { synthetic("$CREDENTIAL_PREFIX-$it") }.toTypedArray()),
        WifiJoiner { _, _ -> HOST },
        provisioning = true,
        log,
        BOOT,
        storage,
    )
    private var requests = 0

    fun nextRequestId(): String = "11111111-1111-4111-8111-" + (++requests).toString().padStart(12, '0')

    fun client(
        kind: ClientPlatform = ClientPlatform.ANDROID,
        name: String = "Android A",
        presented: String = FP1,
        target: PairingDevice = device,
        civil: CivilClock = CivilClock { CIVIL_EPOCH_MS + now },
        store: RecordingSecretStore = RecordingSecretStore(),
        handler: suspend (WireRequest) -> WireResponse = { target.handle(it) },
    ): ClientSide {
        val transport = SimulatedTlsTransport(presented, clock, handler)
        return ClientSide(PairingClient(transport, store, clock, civil, kind, name, log), store, transport)
    }

    suspend fun usb(op: String, fields: JsonObjectBuilder.() -> Unit = {}): JsonObject {
        val frame = buildJsonObject {
            put("version", 1)
            put("op", op)
            put("request_id", nextRequestId())
            fields()
        }
        val line = device.usb("${USB_PREFIX}$frame\n")
        assertTrue(line.startsWith(USB_PREFIX))
        return Json.parseToJsonElement(line.removePrefix(USB_PREFIX).trim()).jsonObject
    }

    /** First offer over USB in provisioning mode (hello, wifi.set, offer.create), as JSON. */
    suspend fun firstOffer(kind: String = "android"): String {
        usb("hello")
        usb("wifi.set") {
            put("ssid", WIFI_SSID)
            put("password", WIFI_PASSWORD)
        }
        val created = usb("offer.create") { put("client_kind", kind) }
        return assertNotNull(created["offer"] as? JsonObject, "offer.create applied").toString()
    }

    suspend fun post(path: String, body: String, bearer: String? = null): Answer =
        answer(device.handle(WireRequest("POST", path, "application/json", bearer?.let { "Bearer $it" }, body)))

    suspend fun getState(bearer: String?): Answer =
        answer(device.handle(WireRequest("GET", "/v1/state", null, bearer?.let { "Bearer $it" }, "")))

    private fun answer(response: WireResponse): Answer =
        Answer(response.status, response.body.takeIf { it.isNotBlank() }?.let { Json.parseToJsonElement(it).jsonObject } ?: JsonObject(emptyMap()))

    fun pairBody(secret: String, deviceId: String = D1, name: String = "Android A"): String = buildJsonObject {
        put("version", 1)
        put("request_id", nextRequestId())
        put("device_id", deviceId)
        put("secret", secret)
        put("client_name", name)
    }.toString()

    private fun header(clientId: String, sequence: Int, extra: JsonObjectBuilder.() -> Unit) = buildJsonObject {
        put("version", 1)
        put("request_id", nextRequestId())
        put("client_id", clientId)
        put("boot_id", BOOT)
        put("sequence", sequence)
        extra()
    }.toString()

    fun controlBody(clientId: String, sequence: Int): String = header(clientId, sequence) {}

    fun controlBody(by: Paired): String = controlBody(by.device.clientId, ++by.sequence)

    fun commandBody(clientId: String, sequence: Int, leaseEpoch: Int, durationMs: Int = 1000): String =
        header(clientId, sequence) {
            put("lease_epoch", leaseEpoch)
            put("action", "expression.set")
            put("params", buildJsonObject {
                put("expression", "happy")
                put("duration_ms", durationMs)
            })
        }

    fun commandBody(by: Paired, leaseEpoch: Int, durationMs: Int = 1000): String =
        commandBody(by.device.clientId, ++by.sequence, leaseEpoch, durationMs)

    fun revokeBody(by: Paired, target: String): String =
        header(by.device.clientId, ++by.sequence) { put("target_client_id", target) }

    /** Presses the sensor 1 ms from now, so the press starts after any reservation, and holds it 200 ms. */
    suspend fun tap() {
        delay(1)
        val pressed = now
        delay(200)
        device.touch(pressed, now)
    }

    /** Pairs [side] while a touch arrives 100–500 ms after the first request. */
    suspend fun pairWithTouch(side: ClientSide, offer: PairingOffer): PairedDevice {
        scope.launch {
            delay(100)
            val pressed = now
            delay(400)
            device.touch(pressed, now)
        }
        return side.client.pair(offer)
    }

    suspend fun pairFirst(): Paired {
        val a = client(name = "Android A")
        val offer = a.client.decodeOffer(firstOffer())
        return Paired(pairWithTouch(a, offer), a.store.credential(), a, offer)
    }

    /** `POST /v1/pair/offers` by an already paired client. Returns the offer JSON. */
    suspend fun requestOffer(by: Paired, kind: String): String {
        val reply = post(
            "/v1/pair/offers",
            header(by.device.clientId, ++by.sequence) { put("client_kind", kind) },
            by.credential,
        )
        assertEquals(200, reply.status)
        assertEquals("applied", reply.text("status"))
        return assertNotNull(reply.json["offer"] as? JsonObject).toString()
    }

    suspend fun pairSecond(a: Paired): Paired {
        val b = client(ClientPlatform.WINDOWS, "Windows B")
        val offer = b.client.decodeOffer(requestOffer(a, "windows"))
        return Paired(pairWithTouch(b, offer), b.store.credential(), b, offer)
    }

    fun assertNoSecretsLogged() {
        for (line in log.lines) assertNoSecret(line)
    }
}
