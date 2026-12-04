package pet.auth

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import pet.control.MonotonicClock
import kotlin.io.encoding.Base64
import kotlin.time.TimeSource

internal const val SALT_BYTES = 16
internal const val VERIFIER_BYTES = 32
private const val MAX_ITERATIONS = 10_000_000
private const val MIN_PASSWORD_CHARS = 8
private const val MAX_PASSWORD_CHARS = 128
private val usernamePattern = Regex("^[A-Za-z0-9._-]{1,32}$")

/** What is persisted for the single local account: never the password itself. */
data class StoredCredential(val username: String, val salt: ByteArray, val verifier: ByteArray, val iterations: Int) {
    override fun toString(): String = "StoredCredential([redacted])"
}

internal class CredentialRecoveryRequired : IllegalStateException("Local credentials require recovery")

/** Platform storage for the local account record. Implementations must keep it in app-private storage. */
interface CredentialStore {
    fun read(): StoredCredential?
    fun write(credential: StoredCredential)
}

data class LocalSession(val username: String)

sealed interface RegisterResult {
    data object Success : RegisterResult
    data object AlreadyRegistered : RegisterResult
    data class InvalidInput(val reason: String) : RegisterResult
}

sealed interface LoginResult {
    data object Success : LoginResult
    data object InvalidCredentials : LoginResult
    data object NotRegistered : LoginResult
    data class Locked(val retryAfterMs: Long) : LoginResult
}

/**
 * Local app access (T05). The password is checked against a PBKDF2-HMAC-SHA256 verifier with a random
 * 16-byte salt; only username, salt, verifier and iteration count are stored. This gate is local to the
 * app: it is separate from device pairing credentials and has no cloud registration.
 *
 * The caller owns the password arrays and should clear them after each call.
 */
class LocalLogin(
    private val store: CredentialStore,
    private val clock: MonotonicClock,
    private val iterations: Int = DEFAULT_ITERATIONS,
) {
    init {
        require(iterations in 1..MAX_ITERATIONS)
    }

    private val mutex = Mutex()
    private val mutableSession = MutableStateFlow<LocalSession?>(null)
    private var failedAttempts = 0
    private var lockedUntilMs: Long? = null

    val session: StateFlow<LocalSession?> = mutableSession.asStateFlow()

    /** Device control is enabled only while a local session is open. */
    fun canControlDevice(): Boolean = mutableSession.value != null

    suspend fun isRegistered(): Boolean = mutex.withLock { readValid() != null }

    suspend fun register(username: String, password: CharArray): RegisterResult = mutex.withLock {
        if (readValid() != null) return@withLock RegisterResult.AlreadyRegistered
        val name = username.trim()
        if (!usernamePattern.matches(name)) {
            return@withLock RegisterResult.InvalidInput("El usuario debe tener de 1 a 32 letras sin tilde, números, puntos, guiones o guiones bajos.")
        }
        if (password.size !in MIN_PASSWORD_CHARS..MAX_PASSWORD_CHARS) {
            return@withLock RegisterResult.InvalidInput("La contraseña debe tener entre $MIN_PASSWORD_CHARS y $MAX_PASSWORD_CHARS caracteres.")
        }
        val salt = secureRandomBytes(SALT_BYTES)
        val verifier = derive(password, salt, iterations)
        val record = StoredCredential(name, salt, verifier, iterations)
        withContext(Dispatchers.IO) { store.write(record) }
        resetFailures()
        mutableSession.value = LocalSession(name)
        RegisterResult.Success
    }

    suspend fun login(username: String, password: CharArray): LoginResult = mutex.withLock {
        val now = clock.nowMs()
        lockedUntilMs?.let { until ->
            if (now < until) return@withLock LoginResult.Locked(until - now)
            resetFailures()
        }
        val record = readValid() ?: return@withLock LoginResult.NotRegistered
        val candidate = derive(password, record.salt, record.iterations)
        val passwordMatches = constantTimeEquals(candidate, record.verifier)
        val userMatches = constantTimeEquals(username.trim().encodeToByteArray(), record.username.encodeToByteArray())
        candidate.fill(0)
        if (passwordMatches and userMatches) {
            resetFailures()
            mutableSession.value = LocalSession(record.username)
            return@withLock LoginResult.Success
        }
        failedAttempts++
        if (failedAttempts >= MAX_FAILED_ATTEMPTS) lockedUntilMs = now + LOCKOUT_MS
        LoginResult.InvalidCredentials
    }

    fun logout() {
        mutableSession.value = null
    }

    private fun resetFailures() {
        failedAttempts = 0
        lockedUntilMs = null
    }

    private suspend fun readValid(): StoredCredential? {
        val record = try {
            withContext(Dispatchers.IO) { store.read() }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            throw CredentialRecoveryRequired()
        }
        if (record != null && !record.isValid()) throw CredentialRecoveryRequired()
        return record
    }

    private suspend fun derive(password: CharArray, salt: ByteArray, rounds: Int): ByteArray =
        withContext(Dispatchers.Default) { pbkdf2HmacSha256(password, salt, rounds, VERIFIER_BYTES) }

    companion object {
        /**
         * OWASP Password Storage Cheat Sheet value for PBKDF2-HMAC-SHA256. It is stored per record, so a later
         * change keeps old records verifiable. The cost on the reference phones is still to be measured.
         */
        const val DEFAULT_ITERATIONS = 600_000
        const val MAX_FAILED_ATTEMPTS = 5
        const val LOCKOUT_MS = 30_000L

        /**
         * Creates the login with a monotonic clock. Keep one instance per process (not per screen), so the
         * session and the failure counter survive UI recreation such as an Android rotation.
         */
        fun withMonotonicClock(store: CredentialStore): LocalLogin {
            val start = TimeSource.Monotonic.markNow()
            return LocalLogin(store, MonotonicClock { start.elapsedNow().inWholeMilliseconds })
        }
    }
}

internal fun StoredCredential.isValid(): Boolean =
    usernamePattern.matches(username) && salt.size == SALT_BYTES && verifier.size == VERIFIER_BYTES &&
        iterations in 1..MAX_ITERATIONS

/** Text format for platform stores: one `key=value` per line, binary fields in Base64. */
object CredentialCodec {
    private const val VERSION = "1"
    private const val ALGORITHM = "PBKDF2WithHmacSHA256"

    fun encode(credential: StoredCredential): String = buildString {
        appendLine("version=$VERSION")
        appendLine("algorithm=$ALGORITHM")
        appendLine("username=${credential.username}")
        appendLine("iterations=${credential.iterations}")
        appendLine("salt=${Base64.encode(credential.salt)}")
        appendLine("verifier=${Base64.encode(credential.verifier)}")
    }

    fun decode(text: String): StoredCredential? {
        val fields = mutableMapOf<String, String>()
        for (line in text.lineSequence().filter { it.isNotBlank() }) {
            val separator = line.indexOf('=')
            if (separator <= 0) return null
            fields[line.substring(0, separator)] = line.substring(separator + 1).trimEnd('\r')
        }
        if (fields["version"] != VERSION || fields["algorithm"] != ALGORITHM) return null
        return runCatching {
            StoredCredential(
                fields.getValue("username"),
                Base64.decode(fields.getValue("salt")),
                Base64.decode(fields.getValue("verifier")),
                fields.getValue("iterations").toInt(),
            )
        }.getOrNull()?.takeIf { it.isValid() }
    }
}

/** Compares every byte regardless of where the first difference is. */
internal fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean {
    var diff = a.size xor b.size
    for (i in 0 until maxOf(a.size, b.size)) {
        diff = diff or ((a.getOrElse(i) { 0 }.toInt() xor b.getOrElse(i) { 0 }.toInt()) and 0xff)
    }
    return diff == 0
}

internal expect fun pbkdf2HmacSha256(password: CharArray, salt: ByteArray, iterations: Int, keyBytes: Int): ByteArray

internal expect fun secureRandomBytes(size: Int): ByteArray
