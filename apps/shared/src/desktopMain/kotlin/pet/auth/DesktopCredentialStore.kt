package pet.auth

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import pet.security.WindowsSecretStore

class DesktopCredentialStore(directory: File = WindowsSecretStore.dataDirectory()) : CredentialStore {
    private val store = WindowsSecretStore(directory.resolve("secrets"))
    private val legacy = directory.resolve("local-login.txt").toPath()
    private val legacyTemp = directory.resolve("local-login.txt.tmp").toPath()

    override fun read(): StoredCredential? = synchronized(lock) {
        val protected = store.get(Alias)
        val record = if (protected != null) {
            decode(protected)
        } else {
            if (legacyAbsent()) return@synchronized null
            check(Files.isRegularFile(legacy, NOFOLLOW_LINKS) && Files.size(legacy) <= MAX_LEGACY_BYTES) {
                "Invalid legacy login record"
            }
            decode(Files.readAllBytes(legacy)).also(::writeProtected)
        }
        // The protected record is authoritative after a successful write, including on retry.
        Files.deleteIfExists(legacyTemp)
        Files.deleteIfExists(legacy)
        record
    }

    override fun write(credential: StoredCredential) = synchronized(lock) {
        check(legacyAbsent()) { "Legacy login record must be migrated before writing" }
        writeProtected(credential)
    }

    private fun legacyAbsent() = Files.notExists(legacy, NOFOLLOW_LINKS) && Files.notExists(legacyTemp, NOFOLLOW_LINKS)

    private fun writeProtected(credential: StoredCredential) =
        store.put(Alias, CredentialCodec.encode(credential).encodeToByteArray())

    private fun decode(bytes: ByteArray) =
        checkNotNull(CredentialCodec.decode(bytes.decodeToString(throwOnInvalidSequence = true))) { "Invalid login record" }

    private companion object {
        const val Alias = "auth/local-login"
        const val MAX_LEGACY_BYTES = 1024L
        val lock = Any()
    }
}
