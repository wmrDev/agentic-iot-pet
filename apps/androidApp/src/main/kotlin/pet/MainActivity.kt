package pet

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import pet.auth.AndroidCredentialStore
import pet.auth.LocalLogin
import pet.protocol.ClientPlatform
import pet.security.AndroidSecretStore
import pet.ui.ConnectionPresenter
import pet.ui.PetApp
import pet.ui.createConnectionPresenter

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // Barras del sistema según el tema claro u oscuro del teléfono, igual que PetTheme:
        // iconos oscuros sobre fondo claro y barra de navegación oscura en tema oscuro.
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val login = LocalAccess.get(applicationContext)
        val connection = LocalAccess.connection(applicationContext)
        setContent {
            PetApp(login, connection, monitorConnection = {
                lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { connection.monitor() }
            }, monitorPanel = { monitor ->
                lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { monitor() }
            }) { enabled, onOffer -> ScanOffer(enabled, onOffer) }
        }
    }
}

/** Process-wide login, so a recreated Activity (rotation) keeps the session and the failure counter. */
private object LocalAccess {
    @Volatile
    private var instance: LocalLogin? = null
    private var presenter: ConnectionPresenter? = null

    fun get(context: Context): LocalLogin = instance ?: synchronized(this) {
        instance ?: LocalLogin.withMonotonicClock(AndroidCredentialStore(context)).also { instance = it }
    }

    @Synchronized
    fun connection(context: Context): ConnectionPresenter = presenter
        ?: createConnectionPresenter(AndroidSecretStore(context), ClientPlatform.ANDROID).also { presenter = it }
}
