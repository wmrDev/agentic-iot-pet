package pet.provisioning

import com.google.zxing.qrcode.decoder.Decoder
import pet.pairing.PairingClient
import pet.pairing.TlsConnection
import pet.pairing.TlsTransport
import pet.pairing.wireName
import pet.protocol.ClientPlatform
import pet.security.SecretStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UsbProvisionerTest {
    private val logs = mutableListOf<String>()
    private val port = FakePort()
    private var tick = 0L
    private val provisioner = UsbProvisioner({ port }, ::decodeOffer, { ID }, { tick++ }, logs::add)

    @Test
    fun wifiSendsExactFirmwareFrameAndWipesBothBuffers() {
        port.reply("""{"version":1,"op":"wifi.set","request_id":"$ID","status":"applied","code":null,"host":"192.168.1.50"}""")
        val password = syntheticPassword()
        provisioner.setWifi("COM7", "Bench", password)
        val escaped = syntheticPassword().concatToString().replace("\"", "\\\"")
        val expected = """@pp1 {"version":1,"op":"wifi.set","request_id":"$ID","ssid":"Bench","password":"$escaped"}""" + "\n"
        assertTrue(port.sent.single().contentEquals(expected.encodeToByteArray()), "Unexpected Wi-Fi request")
        assertTrue(password.all { it == '\u0000' })
        assertTrue(port.lastBuffer!!.all { it == 0.toByte() })
        assertTrue(port.closed)
    }

    @Test
    fun androidOfferMakesAScannableQrAndWindowsOfferUsesItsOwnKind() {
        for (kind in listOf(ClientPlatform.ANDROID, ClientPlatform.WINDOWS)) {
            val kindName = kind.wireName
            val payload = offer(kind)
            port.reply(applied(payload))
            val result = provisioner.createOffer("COM7", kind)
            assertEquals(kind, result.offer.clientKind)
            assertTrue(port.sent.last().decodeToString() ==
                """@pp1 {"version":1,"op":"offer.create","request_id":"$ID","client_kind":"$kindName"}""" + "\n")
            if (kind == ClientPlatform.ANDROID) {
                assertTrue(Decoder().decode(result.qr!!).text == payload, "QR contents differ from the offer")
            } else {
                assertNull(result.qr)
            }
            assertFalse(result.toString().contains(result.offer.oneTimeSecret))
        }
    }

    @Test
    fun invalidOrOversizedRepliesAndTimeoutDoNotReturnAnOffer() {
        port.reply(applied(offer(ClientPlatform.ANDROID, pin = "F".repeat(64))))
        assertFailure(UsbFailure.INVALID_FRAME)
        port.reply(applied(offer(ClientPlatform.WINDOWS)))
        assertFailure(UsbFailure.INVALID_FRAME)
        port.reply(applied(offer(ClientPlatform.ANDROID)).replace("\"version\":1,", "\"version\":1,\"version\":1,"))
        assertFailure(UsbFailure.INVALID_FRAME)
        port.reply(" ".repeat(1024))
        assertFailure(UsbFailure.FRAME_TOO_LARGE)
        port.discardInput()
        assertFailure(UsbFailure.TIMEOUT)
    }

    @Test
    fun alreadyPairedIsShownAndPasswordCannotLeakThroughErrorsOrLogs() {
        port.reply("""{"version":1,"op":"offer.create","request_id":"$ID","status":"rejected","code":"ALREADY_PAIRED","offer":null}""")
        val rejection = assertFailure(UsbFailure.ALREADY_PAIRED)
        assertTrue(rejection.failure.message.contains("ALREADY_PAIRED"))

        val password = syntheticPassword()
        val secret = password.concatToString()
        port.writeError = secret
        val error = assertFailsWith<UsbException> { provisioner.setWifi("COM7", "Bench", password) }
        assertTrue(password.all { it == '\u0000' })
        assertFalse((error.toString() + error.stackTraceToString() + logs + provisioner + port).contains(secret))
        assertTrue(port.closed)
    }

    private fun assertFailure(failure: UsbFailure): UsbException =
        assertFailsWith<UsbException> { provisioner.createOffer("COM7", ClientPlatform.ANDROID) }
            .also { assertEquals(failure, it.failure) }

    private fun decodeOffer(payload: String, kind: ClientPlatform) =
        PairingClient(object : TlsTransport {
            override suspend fun open(host: String, port: Int, verifyPeer: (String) -> Boolean): TlsConnection =
                error("USB parsing must not open HTTPS")
        }, object : SecretStore {
            override fun get(alias: String): ByteArray? = error("Unexpected read")
            override fun put(alias: String, value: ByteArray): Unit = error("Unexpected write")
            override fun delete(alias: String): Unit = error("Unexpected delete")
        }, { 0L }, { 0L }, kind, "Test", logs::add).decodeOffer(payload)

    private fun syntheticPassword() = CharArray(8) { ('a'.code + it).toChar() }.apply { this[4] = '"' }

    private fun offer(kind: ClientPlatform, pin: String = "a".repeat(64)): String {
        val token = "A".repeat(43)
        val kindName = kind.wireName
        return """{"version":1,"device_id":"$ID","fingerprint":"$pin","host":"192.168.1.50","port":443,"client_kind":"$kindName","secret":"$token","expires_in_ms":60000}"""
    }

    private fun applied(payload: String) =
        """{"version":1,"op":"offer.create","request_id":"$ID","status":"applied","code":null,"offer":$payload}"""

    private class FakePort : UsbPort {
        private var input = ByteArray(0).iterator()
        val sent = mutableListOf<ByteArray>()
        var lastBuffer: ByteArray? = null
        var writeError: String? = null
        var closed = false

        fun reply(json: String) {
            input = ("\nboot log\n@pp1 $json\n").encodeToByteArray().iterator()
        }

        fun discardInput() { input = ByteArray(0).iterator() }

        override fun write(frame: ByteArray) {
            writeError?.let { throw java.io.IOException(it) }
            sent += frame.copyOf()
            lastBuffer = frame
        }

        override fun readByte(): Int? = if (input.hasNext()) input.nextByte().toInt() and 0xff else null
        override fun close() { closed = true }
    }

    private companion object {
        const val ID = "11111111-1111-4111-8111-111111111111"
    }
}
