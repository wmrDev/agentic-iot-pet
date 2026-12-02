package pet.provisioning

import com.fazecast.jSerialComm.SerialPort

internal data class SerialPortChoice(val name: String, val label: String)

internal fun listSerialPorts(): List<SerialPortChoice> = try {
    SerialPort.getCommPorts()
        .filter { it.isEspUsbJtag() }
        .map { SerialPortChoice(it.systemPortName, it.systemPortName + " · " + it.descriptivePortName) }
        .sortedBy { it.name }
} catch (_: LinkageError) {
    throw UsbException(UsbFailure.PORT_UNAVAILABLE)
} catch (_: Exception) {
    throw UsbException(UsbFailure.PORT_UNAVAILABLE)
}

internal fun openSerialPort(name: String): UsbPort {
    val native = try {
        SerialPort.getCommPorts().firstOrNull { it.systemPortName == name && it.isEspUsbJtag() }
    } catch (_: LinkageError) {
        throw UsbException(UsbFailure.PORT_UNAVAILABLE)
    } ?: throw UsbException(UsbFailure.PORT_UNAVAILABLE)

    if (!native.setComPortParameters(115200, 8, SerialPort.ONE_STOP_BIT, SerialPort.NO_PARITY) ||
        !native.setComPortTimeouts(SerialPort.TIMEOUT_READ_SEMI_BLOCKING or SerialPort.TIMEOUT_WRITE_BLOCKING, 100, 1000) ||
        !native.openPort()
    ) throw UsbException(UsbFailure.PORT_UNAVAILABLE)

    return object : UsbPort {
        private val receive = ByteArray(64)
        private var index = 0
        private var size = 0

        override fun write(frame: ByteArray) {
            if (native.writeBytes(frame, frame.size) != frame.size) throw UsbException(UsbFailure.IO)
        }

        override fun readByte(): Int? {
            if (index == size) {
                size = native.readBytes(receive, receive.size)
                index = 0
                if (size < 0) throw UsbException(UsbFailure.IO)
                if (size == 0) return null
            }
            val byte = receive[index].toInt() and 0xff
            receive[index++] = 0
            return byte
        }

        override fun close() {
            receive.fill(0)
            if (!native.closePort()) throw UsbException(UsbFailure.IO)
        }
    }
}

private fun SerialPort.isEspUsbJtag() = vendorID == 0x303a && productID == 0x1001
