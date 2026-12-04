package pet.bench

import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import java.awt.image.BufferedImage
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.util.Properties
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.time.TimeSource
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import pet.control.MonotonicClock
import pet.device.pinnedPairingTransport
import pet.pairing.CivilClock
import pet.pairing.PairingClient
import pet.protocol.ClientPlatform
import pet.provisioning.UsbProvisioner
import pet.provisioning.listSerialPorts
import pet.provisioning.openSerialPort

/** Real board only: run with `:shared:benchPair`. Excluded from `desktopTest`. */
class BenchPairingRun {
    @Test
    fun pairBenchClients(): Unit = runBlocking {
        val directory = Path.of(System.getProperty("pet.bench.dir") ?: error("Run with :shared:benchPair"))
        val start = TimeSource.Monotonic.markNow()
        val clock = MonotonicClock { start.elapsedNow().inWholeMilliseconds }
        val decoder = PairingClient(pinnedPairingTransport, MemoryStore(), clock,
            CivilClock(System::currentTimeMillis), ClientPlatform.WINDOWS, "Bench", {})
        val file = directory.resolve("conformance.properties")
        val android = benchPair(file, pinnedPairingTransport, clock, {
            val port = listSerialPorts().singleOrNull() ?: error("Connect exactly one ESP32-S3 by USB")
            UsbProvisioner(::openSerialPort, { payload, _ -> decoder.decodeOffer(payload) })
                .createOffer(port.name, ClientPlatform.WINDOWS).offer
        }, ::println)

        val saved = Properties().apply { Files.newInputStream(file).use(::load) }
        suspend fun androidClients() = bearerRequest(pinnedPairingTransport, URI.create(saved.getProperty("url")),
            saved.getProperty("spki"), saved.getProperty("credential"), "/v1/clients")
            .body.split("\"android\"").size - 1
        val before = androidClients()
        val image = directory.resolve("android-offer.png")
        try {
            val matrix = QRCodeWriter().encode(android, BarcodeFormat.QR_CODE, 480, 480)
            val picture = BufferedImage(matrix.width, matrix.height, BufferedImage.TYPE_INT_RGB)
            for (y in 0 until matrix.height) for (x in 0 until matrix.width) {
                picture.setRGB(x, y, if (matrix[x, y]) 0x000000 else 0xffffff)
            }
            check(ImageIO.write(picture, "png", image.toFile())) { "Could not write the QR image" }
            println("Escanea con el Android el QR de $image antes de 60 s y toca el sensor.")
            runCatching { ProcessBuilder("cmd", "/c", "start", "", image.toString()).start() }
            val shown = TimeSource.Monotonic.markNow()
            while (shown.elapsedNow().inWholeSeconds < 80 && androidClients() == before) delay(2_000)
            println(if (androidClients() > before) "Android emparejado." else "Sin alta de Android; repite la tarea.")
        } finally {
            Files.deleteIfExists(image)
        }
        println("Listo: $file. Reinicia la placa antes de :simulator:conformance.")
    }
}
