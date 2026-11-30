package pet.security

import com.sun.jna.Platform
import com.sun.jna.platform.win32.Crypt32Util
import com.sun.jna.platform.win32.Win32Exception
import com.sun.jna.platform.win32.WinCrypt.CRYPTPROTECT_UI_FORBIDDEN
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest

/** Stores current-user DPAPI blobs in the user's application data directory. */
class WindowsSecretStore(directory: File = dataDirectory().resolve("secrets")) : SecretStore {
    init {
        requireWindows()
    }

    private val directory = directory.toPath()

    override fun put(alias: String, value: ByteArray) {
        val entropy = aliasId(alias)
        val target = path(entropy)
        // CryptUnprotectData can report success with corrupt output, so verify a protected digest on read.
        val payload = digest(value) + value
        val encrypted = try {
            Crypt32Util.cryptProtectData(payload, entropy, CRYPTPROTECT_UI_FORBIDDEN, null, null)
        } catch (_: Win32Exception) {
            throw IOException("Cannot protect secret with Windows DPAPI")
        } finally {
            payload.fill(0)
        }

        Files.createDirectories(directory)
        val temp = Files.createTempFile(directory, "secret-", ".tmp")
        try {
            FileOutputStream(temp.toFile()).use { stream ->
                stream.write(encrypted)
                stream.channel.force(true)
            }
            Files.move(temp, target, ATOMIC_MOVE, REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(temp)
        }
    }

    override fun get(alias: String): ByteArray? {
        val entropy = aliasId(alias)
        val encrypted = try {
            Files.readAllBytes(path(entropy))
        } catch (_: NoSuchFileException) {
            return null
        }
        if (encrypted.isEmpty()) throw IOException("Invalid protected secret")
        val payload = try {
            Crypt32Util.cryptUnprotectData(encrypted, entropy, CRYPTPROTECT_UI_FORBIDDEN, null)
        } catch (_: Win32Exception) {
            throw IOException("Cannot decrypt protected secret with Windows DPAPI")
        }
        try {
            if (payload.size < DIGEST_BYTES) throw IOException("Invalid protected secret")
            val value = payload.copyOfRange(DIGEST_BYTES, payload.size)
            if (!MessageDigest.isEqual(payload.copyOf(DIGEST_BYTES), digest(value))) {
                value.fill(0)
                throw IOException("Invalid protected secret")
            }
            return value
        } finally {
            payload.fill(0)
        }
    }

    override fun delete(alias: String) {
        Files.deleteIfExists(path(aliasId(alias)))
    }

    private fun path(aliasId: ByteArray) = directory.resolve(aliasId.toHexString())

    private fun aliasId(alias: String) = digest("pet.secret-store:$alias".encodeToByteArray(throwOnInvalidSequence = true))

    private fun digest(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)

    companion object {
        private const val DIGEST_BYTES = 32

        internal fun dataDirectory(): File {
            requireWindows()
            val appData = System.getenv("APPDATA")
            return if (appData.isNullOrBlank()) File(System.getProperty("user.home"), ".pet-iot") else File(appData, "PetIoT")
        }

        private fun requireWindows() = check(Platform.isWindows()) { "Windows DPAPI secret storage requires Windows" }
    }
}
