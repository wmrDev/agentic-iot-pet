package pet.connection

@ConsistentCopyVisibility
internal data class DeviceAddress private constructor(val host: String, val port: Int) {
    override fun toString() = "$host:$port"

    companion object {
        fun parse(input: String): DeviceAddress? {
            if (input.length !in 3..69) return null
            val host = input.substringBefore(':')
            val portText = input.substringAfter(':', "")
            val port = portText.toIntOrNull()?.takeIf { it in 1..65535 && it.toString() == portText }
                ?: return null
            return if (isDeviceHost(host)) DeviceAddress(host, port) else null
        }
    }
}

private val localName = Regex("[a-z0-9-]{1,57}\\.local")
private val ipv4Octet = Regex("0|[1-9][0-9]{0,2}")

internal fun isDeviceHost(host: String): Boolean = localName.matches(host) || host.split('.').let { octets ->
    octets.size == 4 && octets.all { ipv4Octet.matches(it) && it.toInt() <= 255 }
}
