package pet.auth

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DesktopCredentialStoreTest {
    @Test
    fun recordSurvivesNewStoreInstance() {
        val dir = Files.createTempDirectory("pet-auth").toFile()
        try {
            assertNull(DesktopCredentialStore(dir).read())
            val record = StoredCredential("walther", ByteArray(SALT_BYTES) { 1 }, ByteArray(VERIFIER_BYTES) { 2 }, 1000)

            DesktopCredentialStore(dir).write(record)
            val loaded = assertNotNull(DesktopCredentialStore(dir).read())

            assertEquals("walther", loaded.username)
            assertTrue(record.verifier.contentEquals(loaded.verifier))
            assertFalse(dir.listFiles().orEmpty().any { it.name.endsWith(".tmp") })
        } finally {
            dir.deleteRecursively()
        }
    }
}
