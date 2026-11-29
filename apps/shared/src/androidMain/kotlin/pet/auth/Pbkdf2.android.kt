package pet.auth

import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

internal actual fun pbkdf2HmacSha256(password: CharArray, salt: ByteArray, iterations: Int, keyBytes: Int): ByteArray {
    val spec = PBEKeySpec(password, salt, iterations, keyBytes * 8)
    try {
        // Provided by the platform since API 26. On API 24-25 this throws NoSuchAlgorithmException and the UI
        // reports it; raising minSdk to 26 is a pending team decision (see the T05 login record).
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    } finally {
        spec.clearPassword()
    }
}

private val random = SecureRandom()

internal actual fun secureRandomBytes(size: Int): ByteArray = ByteArray(size).also(random::nextBytes)
