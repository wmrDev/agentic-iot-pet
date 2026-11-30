package pet.auth

import kotlinx.coroutines.test.runTest
import pet.control.MonotonicClock
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LocalLoginTest {
    private class MemoryStore : CredentialStore {
        var record: StoredCredential? = null
        override fun read(): StoredCredential? = record
        override fun write(credential: StoredCredential) {
            record = credential
        }
    }

    private class FakeClock(var now: Long = 0L) : MonotonicClock {
        override fun nowMs(): Long = now
    }

    private val password = "correct horse 42"

    private fun login(store: CredentialStore = MemoryStore(), clock: MonotonicClock = FakeClock()) =
        LocalLogin(store, clock, iterations = TEST_ITERATIONS)

    @Test
    fun firstRegistrationCreatesUserAndSession() = runTest {
        val store = MemoryStore()
        val login = login(store)
        assertFalse(login.isRegistered())

        assertEquals(RegisterResult.Success, login.register("walther", password.toCharArray()))

        assertTrue(login.isRegistered())
        assertEquals("walther", login.session.value?.username)
        assertNotNull(store.record)
    }

    @Test
    fun secondRegistrationIsRejected() = runTest {
        val login = login()
        login.register("walther", password.toCharArray())

        assertEquals(RegisterResult.AlreadyRegistered, login.register("other", "another password".toCharArray()))
    }

    @Test
    fun weakOrMalformedInputIsRejected() = runTest {
        val login = login()
        assertIs<RegisterResult.InvalidInput>(login.register("walther", "short".toCharArray()))
        assertIs<RegisterResult.InvalidInput>(login.register("bad name", password.toCharArray()))
        assertIs<RegisterResult.InvalidInput>(login.register("", password.toCharArray()))
        assertFalse(login.isRegistered())
    }

    @Test
    fun correctPasswordStartsSession() = runTest {
        val store = MemoryStore()
        login(store).register("walther", password.toCharArray())
        val fresh = login(store)

        assertEquals(LoginResult.Success, fresh.login("walther", password.toCharArray()))
        assertEquals("walther", fresh.session.value?.username)
    }

    @Test
    fun wrongPasswordIsRejected() = runTest {
        val store = MemoryStore()
        login(store).register("walther", password.toCharArray())
        val fresh = login(store)

        assertEquals(LoginResult.InvalidCredentials, fresh.login("walther", "correct horse 43".toCharArray()))
        assertNull(fresh.session.value)
    }

    @Test
    fun unknownUserIsRejected() = runTest {
        val store = MemoryStore()
        login(store).register("walther", password.toCharArray())
        val fresh = login(store)

        assertEquals(LoginResult.InvalidCredentials, fresh.login("intruder", password.toCharArray()))
        assertNull(fresh.session.value)
    }

    @Test
    fun loginWithoutAccountReportsNotRegistered() = runTest {
        val login = login()

        assertEquals(LoginResult.NotRegistered, login.login("walther", password.toCharArray()))
        assertNull(login.session.value)
    }

    @Test
    fun storedRecordDoesNotContainPassword() = runTest {
        val store = MemoryStore()
        login(store).register("walther", password.toCharArray())
        val record = assertNotNull(store.record)
        val encoded = CredentialCodec.encode(record)
        val passwordBytes = password.encodeToByteArray()

        assertFalse(encoded.contains(password))
        assertFalse(record.salt.containsSlice(passwordBytes))
        assertFalse(record.verifier.containsSlice(passwordBytes))
        assertEquals(SALT_BYTES, record.salt.size)
        assertEquals(VERIFIER_BYTES, record.verifier.size)
        assertEquals(TEST_ITERATIONS, record.iterations)
    }

    @Test
    fun samePasswordProducesDifferentVerifiers() = runTest {
        val first = MemoryStore()
        val second = MemoryStore()
        login(first).register("walther", password.toCharArray())
        login(second).register("maximiliano", password.toCharArray())

        val a = assertNotNull(first.record)
        val b = assertNotNull(second.record)
        assertFalse(a.salt.contentEquals(b.salt))
        assertFalse(a.verifier.contentEquals(b.verifier))
    }

    @Test
    fun repeatedFailuresLockLoginTemporarily() = runTest {
        val store = MemoryStore()
        val clock = FakeClock()
        login(store, clock).register("walther", password.toCharArray())
        val fresh = login(store, clock)

        repeat(LocalLogin.MAX_FAILED_ATTEMPTS) {
            assertEquals(LoginResult.InvalidCredentials, fresh.login("walther", "wrong password".toCharArray()))
        }
        val locked = assertIs<LoginResult.Locked>(fresh.login("walther", password.toCharArray()))
        assertEquals(LocalLogin.LOCKOUT_MS, locked.retryAfterMs)
        assertNull(fresh.session.value)

        clock.now += LocalLogin.LOCKOUT_MS - 1
        assertIs<LoginResult.Locked>(fresh.login("walther", password.toCharArray()))

        clock.now += 1
        assertEquals(LoginResult.Success, fresh.login("walther", password.toCharArray()))
    }

    @Test
    fun successResetsFailureCount() = runTest {
        val store = MemoryStore()
        login(store).register("walther", password.toCharArray())
        val fresh = login(store)

        repeat(LocalLogin.MAX_FAILED_ATTEMPTS - 1) { fresh.login("walther", "wrong password".toCharArray()) }
        assertEquals(LoginResult.Success, fresh.login("walther", password.toCharArray()))
        fresh.logout()
        repeat(LocalLogin.MAX_FAILED_ATTEMPTS - 1) { fresh.login("walther", "wrong password".toCharArray()) }

        assertEquals(LoginResult.Success, fresh.login("walther", password.toCharArray()))
    }

    @Test
    fun controlIsDisabledWithoutSession() = runTest {
        val store = MemoryStore()
        login(store).register("walther", password.toCharArray())
        val fresh = login(store)
        assertFalse(fresh.canControlDevice())

        fresh.login("walther", "wrong password".toCharArray())
        assertFalse(fresh.canControlDevice())

        fresh.login("walther", password.toCharArray())
        assertTrue(fresh.canControlDevice())

        fresh.logout()
        assertFalse(fresh.canControlDevice())
        assertNull(fresh.session.value)
    }

    @Test
    fun corruptedRecordIsNotAccepted() = runTest {
        val store = MemoryStore()
        login(store).register("walther", password.toCharArray())
        val record = assertNotNull(store.record)
        store.record = record.copy(verifier = record.verifier.copyOf(8))

        val fresh = login(store)
        assertFailsWith<IllegalStateException> { fresh.isRegistered() }
        assertFailsWith<IllegalStateException> { fresh.login("walther", password.toCharArray()) }
        assertFailsWith<IllegalStateException> { fresh.register("walther", password.toCharArray()) }
        assertFalse(fresh.canControlDevice())
    }

    @Test
    fun credentialDiagnosticsDoNotExposeAccountData() {
        val record = StoredCredential("test-user", ByteArray(SALT_BYTES), ByteArray(VERIFIER_BYTES), 1000)
        assertTrue(record.toString() == "StoredCredential([redacted])")
    }

    @Test
    fun codecRoundTripsAndRejectsMalformedText() {
        val record = StoredCredential("walther", ByteArray(SALT_BYTES) { it.toByte() }, ByteArray(VERIFIER_BYTES) { 7 }, 1000)
        val decoded = assertNotNull(CredentialCodec.decode(CredentialCodec.encode(record)))

        assertEquals(record.username, decoded.username)
        assertTrue(record.salt.contentEquals(decoded.salt))
        assertTrue(record.verifier.contentEquals(decoded.verifier))
        assertEquals(record.iterations, decoded.iterations)
        assertNull(CredentialCodec.decode("not a record"))
        assertNull(CredentialCodec.decode(CredentialCodec.encode(record).replace("iterations=1000", "iterations=abc")))
    }

    @Test
    fun pbkdf2MatchesPublishedVectors() {
        // PBKDF2-HMAC-SHA256 vectors (P = "password", S = "salt", dkLen = 32).
        assertEquals(
            "120fb6cffcf8b32c43e7225256c4f837a86548c92ccc35480805987cb70be17b",
            pbkdf2HmacSha256("password".toCharArray(), "salt".encodeToByteArray(), 1, 32).toHex(),
        )
        assertEquals(
            "c5e478d59288c841aa530db6845c4c8d962893a001ce4e11a4963873aa98134a",
            pbkdf2HmacSha256("password".toCharArray(), "salt".encodeToByteArray(), 4096, 32).toHex(),
        )
    }

    @Test
    fun constantTimeEqualsComparesWholeArrays() {
        assertTrue(constantTimeEquals(byteArrayOf(1, 2, 3), byteArrayOf(1, 2, 3)))
        assertFalse(constantTimeEquals(byteArrayOf(1, 2, 3), byteArrayOf(1, 2, 4)))
        assertFalse(constantTimeEquals(byteArrayOf(1, 2, 3), byteArrayOf(1, 2)))
    }

    private fun ByteArray.containsSlice(slice: ByteArray): Boolean =
        (0..size - slice.size).any { start -> slice.indices.all { this[start + it] == slice[it] } }

    private fun ByteArray.toHex(): String = joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }

    private companion object {
        const val TEST_ITERATIONS = 1000
    }
}
