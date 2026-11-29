package pet.auth

import android.content.Context
import android.util.AtomicFile
import java.io.File

/** Stores the local account record in app-private storage excluded from backups (`noBackupFilesDir`). */
class AndroidCredentialStore(context: Context) : CredentialStore {
    private val file = AtomicFile(File(context.noBackupFilesDir, "local-login.txt"))

    override fun read(): StoredCredential? =
        if (file.baseFile.isFile) CredentialCodec.decode(file.readFully().toString(Charsets.UTF_8)) else null

    override fun write(credential: StoredCredential) {
        val stream = file.startWrite()
        try {
            stream.write(CredentialCodec.encode(credential).toByteArray(Charsets.UTF_8))
            file.finishWrite(stream)
        } catch (error: Throwable) {
            file.failWrite(stream)
            throw error
        }
    }
}
