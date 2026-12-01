package pet

import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import pet.auth.DesktopCredentialStore
import pet.auth.LocalLogin
import pet.protocol.ClientPlatform
import pet.security.WindowsSecretStore
import pet.ui.PetApp
import pet.ui.createConnectionPresenter

fun main() {
    val login = LocalLogin.withMonotonicClock(DesktopCredentialStore())
    val connection = createConnectionPresenter(WindowsSecretStore(), ClientPlatform.WINDOWS)
    application {
        Window(onCloseRequest = ::exitApplication, title = "Pet IoT") {
            PetApp(login, connection)
        }
    }
}
