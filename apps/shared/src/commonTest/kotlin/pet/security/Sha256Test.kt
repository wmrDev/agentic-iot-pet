package pet.security

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class Sha256Test {
    private fun hex(bytes: ByteArray) = bytes.joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }

    // NIST examples (empty, "abc", the 448-bit message and one million "a") plus the padding boundaries of 55 and
    // 64 bytes; every digest was cross-checked with Python's hashlib.
    @Test
    fun matchesPublishedVectors() {
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", hex(sha256(ByteArray(0))))
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            hex(sha256("abc".encodeToByteArray())),
        )
        assertEquals(
            "248d6a61d20638b8e5c026930c3e6039a33ce45964ff2167f6ecedd419db06c1",
            hex(sha256("abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq".encodeToByteArray())),
        )
        assertEquals(
            "cdc76e5c9914fb9281a1c7e284d73e67f1809a48a497200e046d39ccc7112cd0",
            hex(sha256(ByteArray(1_000_000) { 'a'.code.toByte() })),
        )
        assertEquals(
            "9f4390f8d30c2dd92ec9f095b65e2b9ae9b0a925a5258e241c9f1e910f734318",
            hex(sha256(ByteArray(55) { 'a'.code.toByte() })),
        )
        assertEquals(
            "ffe054fe7ae0cb6dc65c3af9b61d5209f439851db43d0ba5997337df154668eb",
            hex(sha256(ByteArray(64) { 'a'.code.toByte() })),
        )
    }

    @Test
    fun constantTimeEqualsComparesWholeDigest() {
        val a = sha256("a".encodeToByteArray())
        assertTrue(constantTimeEquals(a, a.copyOf()))
        assertFalse(constantTimeEquals(a, a.copyOf().also { it[31] = (it[31] + 1).toByte() }))
        assertFalse(constantTimeEquals(a, a.copyOf(31)))
    }
}
