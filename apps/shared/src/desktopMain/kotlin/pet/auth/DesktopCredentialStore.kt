package pet.auth

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Stores the local account record in a per-user application folder (`%APPDATA%\PetIoT` on Windows). */
class DesktopCredentialStore(private val directory: File = defaultDirectory()) : CredentialStore {
    private val file = File(directory, FILE_NAME)

    override fun read(): StoredCredential? =
        if (file.isFile) CredentialCodec.decode(file.readText(Charsets.UTF_8)) else null

    override fun write(credential: StoredCredential) {
        directory.mkdirs()
        val temp = File(directory, "$FILE_NAME.tmp")
        temp.writeText(CredentialCodec.encode(credential), Charsets.UTF_8)
        Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    private companion object {
        const val FILE_NAME = "local-login.txt"

        fun defaultDirectory(): File {
            val appData = System.getenv("APPDATA")
            return if (appData.isNullOrBlank()) File(System.getProperty("user.home"), ".pet-iot") else File(appData, "PetIoT")
        }
    }
}
