package pet.auth

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import pet.security.WindowsSecretStore

class DesktopCredentialStore(private val directory: File = WindowsSecretStore.dataDirectory()) : CredentialStore {
    private val store = WindowsSecretStore(directory.resolve("secrets"))

    override fun read(): StoredCredential? {
        checkNoLegacyCredential()
        val bytes = store.get(Alias) ?: return null
        return checkNotNull(CredentialCodec.decode(bytes.decodeToString())) { "Invalid protected login record" }
    }

    override fun write(credential: StoredCredential) {
        checkNoLegacyCredential()
        store.put(Alias, CredentialCodec.encode(credential).encodeToByteArray())
    }

    private fun checkNoLegacyCredential() {
        check(legacyFiles.all { Files.notExists(directory.resolve(it).toPath(), NOFOLLOW_LINKS) }) {
            "Legacy unprotected login record requires account recovery"
        }
    }

    private companion object {
        const val Alias = "auth/local-login"
        val legacyFiles = listOf("local-login.txt", "local-login.txt.tmp")
    }
}
