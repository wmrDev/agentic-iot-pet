package pet.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Encrypts each alias into an app-private file excluded from backups. */
class AndroidSecretStore(context: Context) : SecretStore {
    private val directory = context.noBackupFilesDir.resolve("secrets").toPath()

    override fun put(alias: String, value: ByteArray) {
        val target = path(alias)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(create = true))
        cipher.updateAAD(alias.encodeToByteArray(throwOnInvalidSequence = true))
        check(cipher.iv.size == IV_BYTES) { "Unexpected AndroidKeyStore GCM IV size" }
        val encrypted = cipher.iv + cipher.doFinal(value)

        Files.createDirectories(directory)
        val temp = Files.createTempFile(directory, "secret-", ".tmp")
        try {
            FileOutputStream(temp.toFile()).use { stream ->
                stream.write(encrypted)
                stream.fd.sync()
            }
            Files.move(temp, target, ATOMIC_MOVE, REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(temp)
        }
    }

    override fun get(alias: String): ByteArray? {
        val encrypted = try {
            Files.readAllBytes(path(alias))
        } catch (_: NoSuchFileException) {
            return null
        }
        if (encrypted.size < IV_BYTES + TAG_BITS / 8) throw IOException("Invalid protected secret")
        val key = key(create = false) ?: throw IOException("AndroidKeyStore secret key is missing")
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, encrypted, 0, IV_BYTES))
            cipher.updateAAD(alias.encodeToByteArray(throwOnInvalidSequence = true))
            return cipher.doFinal(encrypted, IV_BYTES, encrypted.size - IV_BYTES)
        } catch (_: GeneralSecurityException) {
            throw IOException("Cannot decrypt protected secret")
        }
    }

    override fun delete(alias: String) {
        Files.deleteIfExists(path(alias))
    }

    private fun path(alias: String) = directory.resolve(
        MessageDigest.getInstance("SHA-256").digest(alias.encodeToByteArray(throwOnInvalidSequence = true)).toHexString(),
    )

    private fun key(create: Boolean): SecretKey? = synchronized(keyLock) {
        val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        val current = store.getKey(KEY_ALIAS, null)
        if (current != null || !create) return@synchronized current as SecretKey?
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        ).setKeySize(256)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .build()
        KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).apply { init(spec) }.generateKey()
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "pet.secret-store"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
        val keyLock = Any()
    }
}
