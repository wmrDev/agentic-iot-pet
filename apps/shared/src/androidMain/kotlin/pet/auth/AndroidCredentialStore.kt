package pet.auth

import android.content.Context
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import pet.security.AndroidSecretStore

class AndroidCredentialStore(context: Context) : CredentialStore {
    private val store = AndroidSecretStore(context)
    private val legacy = context.noBackupFilesDir.resolve("local-login.txt").toPath()
    private val legacyBackup = context.noBackupFilesDir.resolve("local-login.txt.bak").toPath()
    private val legacyTemp = context.noBackupFilesDir.resolve("local-login.txt.new").toPath()

    override fun read(): StoredCredential? = synchronized(lock) {
        val protected = store.get(Alias)
        val record = if (protected != null) {
            decode(protected)
        } else {
            if (legacyAbsent()) return@synchronized null
            // AtomicFile restores its committed backup ahead of the base file.
            val source = if (Files.notExists(legacyBackup, NOFOLLOW_LINKS)) legacy else legacyBackup
            check(Files.isRegularFile(source, NOFOLLOW_LINKS) && Files.size(source) <= MAX_LEGACY_BYTES) {
                "Invalid legacy login record"
            }
            decode(Files.readAllBytes(source)).also(::writeProtected)
        }
        // The protected record is authoritative after a successful write, including on retry.
        Files.deleteIfExists(legacyTemp)
        Files.deleteIfExists(legacy)
        Files.deleteIfExists(legacyBackup)
        record
    }

    override fun write(credential: StoredCredential) = synchronized(lock) {
        check(legacyAbsent()) { "Legacy login record must be migrated before writing" }
        writeProtected(credential)
    }

    private fun legacyAbsent() =
        Files.notExists(legacy, NOFOLLOW_LINKS) && Files.notExists(legacyBackup, NOFOLLOW_LINKS) &&
            Files.notExists(legacyTemp, NOFOLLOW_LINKS)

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
