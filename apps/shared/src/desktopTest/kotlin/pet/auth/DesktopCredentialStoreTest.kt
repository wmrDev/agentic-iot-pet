package pet.auth

import java.nio.file.Files
import kotlinx.coroutines.test.runTest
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
    fun orphanedLegacyTempIsRemovedBeforeReadOrWrite() {
        assumeTrue(System.getProperty("os.name").startsWith("Windows"))
        val dir = Files.createTempDirectory("pet-auth").toFile()
        try {
            val store = DesktopCredentialStore(dir)
            val temporary = dir.resolve("local-login.txt.tmp")
            temporary.writeText("incomplete")
            assertNull(store.read())
            assertFalse(temporary.exists())

            temporary.writeText("incomplete")
            val record = StoredCredential("test-user", ByteArray(SALT_BYTES), ByteArray(VERIFIER_BYTES), 1000)
            store.write(record)
            assertFalse(temporary.exists())
            assertEquals(record.username, assertNotNull(store.read()).username)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun atomicFileTempIsDiscardedOnlyWithoutBaseOrBackup() {
        val dir = Files.createTempDirectory("pet-auth").toFile()
        try {
            val legacy = dir.resolve("local-login.txt").toPath()
            val backup = dir.resolve("local-login.txt.bak").toPath()
            val temporary = dir.resolve("local-login.txt.new").toPath()
            Files.createFile(temporary)

            for (committed in listOf(legacy, backup)) {
                Files.createFile(committed)
                assertFalse(discardUncommittedLegacyLogin(legacy, backup, temporary))
                assertTrue(Files.exists(committed))
                assertTrue(Files.exists(temporary))
                Files.delete(committed)
            }

            assertTrue(discardUncommittedLegacyLogin(legacy, backup, temporary))
            assertTrue(Files.notExists(temporary))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun legacyUserCanSignInWithOriginalPasswordAfterMigration() = runTest {
        assumeTrue(System.getProperty("os.name").startsWith("Windows"))
        val dir = Files.createTempDirectory("pet-auth").toFile()
        try {
            val password = "test-only account password".toCharArray()
            val salt = ByteArray(SALT_BYTES)
            val record = StoredCredential("test-user", salt, pbkdf2HmacSha256(password, salt, 1000, VERIFIER_BYTES), 1000)
            val legacy = dir.resolve("local-login.txt")
            legacy.writeText(CredentialCodec.encode(record))

            val login = LocalLogin(DesktopCredentialStore(dir), { 0L }, iterations = 1000)
            assertTrue(login.isRegistered())
            assertFalse(legacy.exists())
            assertFalse(login.canControlDevice())
            assertEquals(LoginResult.InvalidCredentials, login.login(record.username, "wrong password".toCharArray()))
            val reopened = LocalLogin.withMonotonicClock(DesktopCredentialStore(dir))
            assertEquals(LoginResult.Success, reopened.login(record.username, password))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun corruptedProtectedRecordBlocksLoginAndPreservesFiles() = runTest {
        assumeTrue(System.getProperty("os.name").startsWith("Windows"))
        val dir = Files.createTempDirectory("pet-auth").toFile()
        try {
            val store = DesktopCredentialStore(dir)
            val credential = StoredCredential("test-user", ByteArray(SALT_BYTES), ByteArray(VERIFIER_BYTES), 1000)
            store.write(credential)
            val protected = dir.resolve("secrets").listFiles()!!.single()
            protected.writeBytes(byteArrayOf(0))
            val legacy = dir.resolve("local-login.txt")
            legacy.writeText(CredentialCodec.encode(credential))

            val login = LocalLogin.withMonotonicClock(store)
            assertFailsWith<IllegalStateException> { login.isRegistered() }
            assertFailsWith<IllegalStateException> { login.register("test-user", "new password".toCharArray()) }
            assertFalse(login.canControlDevice())
            assertTrue(legacy.exists())
            assertEquals(1L, protected.length())
        } finally {
            dir.deleteRecursively()
        }
    }
}
