package pet.auth

import java.nio.file.Files
import org.junit.Assume.assumeTrue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DesktopCredentialStoreTest {
    @Test
    fun recordSurvivesNewStoreInstance() {
        assumeTrue(System.getProperty("os.name").startsWith("Windows"))
        val dir = Files.createTempDirectory("pet-auth").toFile()
        try {
            assertNull(DesktopCredentialStore(dir).read())
            val record = StoredCredential("walther", ByteArray(SALT_BYTES) { 1 }, ByteArray(VERIFIER_BYTES) { 2 }, 1000)

            DesktopCredentialStore(dir).write(record)
            val loaded = assertNotNull(DesktopCredentialStore(dir).read())

            assertEquals("walther", loaded.username)
            assertTrue(record.verifier.contentEquals(loaded.verifier))
            assertFalse(dir.resolve("local-login.txt").exists())
            assertFalse(dir.listFiles().orEmpty().any { it.name.endsWith(".tmp") })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun legacyRecordCannotAuthenticateOrBeReplaced() {
        assumeTrue(System.getProperty("os.name").startsWith("Windows"))
        val dir = Files.createTempDirectory("pet-auth").toFile()
        try {
            val record = StoredCredential("test-user", ByteArray(SALT_BYTES), ByteArray(VERIFIER_BYTES), 1000)
            val legacy = dir.resolve("local-login.txt")
            val encoded = CredentialCodec.encode(record)
            legacy.writeText(encoded)

            val store = DesktopCredentialStore(dir)
            assertFailsWith<IllegalStateException> { store.read() }
            assertFailsWith<IllegalStateException> { store.write(record) }
            assertTrue(encoded == legacy.readText())
        } finally {
            dir.deleteRecursively()
        }
    }
}
