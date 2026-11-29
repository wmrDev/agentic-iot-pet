package pet

import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import pet.auth.DesktopCredentialStore
import pet.auth.LocalLogin
import pet.ui.PetApp

fun main() {
    val login = LocalLogin.withMonotonicClock(DesktopCredentialStore())
    application {
        Window(onCloseRequest = ::exitApplication, title = "Pet IoT") {
            PetApp(login)
        }
    }
}
