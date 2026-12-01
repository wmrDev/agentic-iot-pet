package pet

import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import pet.auth.DesktopCredentialStore
import pet.auth.LocalLogin
import pet.protocol.ClientPlatform
import pet.provisioning.WithUsbProvisioning
import pet.security.WindowsSecretStore
import pet.ui.PetApp
import pet.ui.createConnectionPresenter

fun main() {
    val login = LocalLogin.withMonotonicClock(DesktopCredentialStore())
    val store = WindowsSecretStore()
    val connection = createConnectionPresenter(store, ClientPlatform.WINDOWS)
    application {
        Window(onCloseRequest = ::exitApplication, title = "Pet IoT") {
            WithUsbProvisioning(store, connection) { PetApp(login, connection) }
        }
    }
}
