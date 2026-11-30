package pet.security

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption.READ
import com.sun.nio.file.ExtendedOpenOption.NOSHARE_DELETE
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WindowsSecretStoreTest {
    @Test
    fun pairingAliasesPersistIndependently() = withWindowsDirectory { directory ->
        val store = WindowsSecretStore(directory)
        assertNull(store.get(PIN_ALIAS))
        store.delete(PIN_ALIAS)
        store.put(PIN_ALIAS, fixture)
        assertSecretStoreContract(store, PAIRING_ALIAS, fixture)
        assertContentEquals(fixture, WindowsSecretStore(directory).get(PIN_ALIAS))
    }

    @Test
    fun overwritePersistsOnlyProtectedBytes() = withWindowsDirectory { directory ->
        val store = WindowsSecretStore(directory)
        store.put(PAIRING_ALIAS, byteArrayOf(1))
        store.put(PAIRING_ALIAS, fixture)

        assertContentEquals(fixture, WindowsSecretStore(directory).get(PAIRING_ALIAS))
        val stored = directory.listFiles()!!.single().readBytes()
        assertTrue(stored.size > fixture.size)
        assertFalse(stored.asList().windowed(fixture.size).contains(fixture.asList()))
    }

    @Test
    fun failedReplacementPreservesPreviousValueAndRemovesTemporaryFile() = withWindowsDirectory { directory ->
        val store = WindowsSecretStore(directory)
        store.put(PAIRING_ALIAS, fixture)
        val target = directory.listFiles()!!.single()

        FileChannel.open(target.toPath(), READ, NOSHARE_DELETE).use {
            assertFailsWith<IOException> { store.put(PAIRING_ALIAS, byteArrayOf(1)) }
        }

        assertContentEquals(fixture, store.get(PAIRING_ALIAS))
        assertTrue(directory.listFiles()!!.single() == target)
    }

    @Test
    fun rejectsModifiedFileAndCiphertextFromAnotherAlias() = withWindowsDirectory { directory ->
        val store = WindowsSecretStore(directory)
        store.put(PAIRING_ALIAS, fixture)
        val credential = directory.listFiles()!!.single()
        val encrypted = credential.readBytes()
        val altered = encrypted.copyOf()
        altered[altered.lastIndex] = (altered.last().toInt() xor 1).toByte()
        credential.writeBytes(altered)
        assertFailsWith<IOException> { store.get(PAIRING_ALIAS) }

        store.put(PIN_ALIAS, byteArrayOf(2))
        val pin = directory.listFiles()!!.single { it != credential }
        pin.writeBytes(encrypted)
        assertFailsWith<IOException> { store.get(PIN_ALIAS) }
        store.delete(PIN_ALIAS)
        assertNull(store.get(PIN_ALIAS))
    }

    @Test
    fun rejectsUnsupportedOperatingSystem() {
        assumeFalse(isWindows())
        val error = assertFailsWith<IllegalStateException> { WindowsSecretStore() }
        assertTrue(error.message.orEmpty().contains("Windows"))
    }

    private fun withWindowsDirectory(test: (File) -> Unit) {
        assumeTrue(isWindows())
        val directory = Files.createTempDirectory("pet-dpapi").toFile()
        try {
            test(directory)
        } finally {
            directory.deleteRecursively()
        }
    }

    private companion object {
        const val PAIRING_ALIAS = "pairing/00000000-0000-4000-8000-000000000001"
        const val PIN_ALIAS = "$PAIRING_ALIAS/pin"
        val fixture = ByteArray(48) { it.toByte() }

        fun isWindows() = System.getProperty("os.name").startsWith("Windows")
    }
}
