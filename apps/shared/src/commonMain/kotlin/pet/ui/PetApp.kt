package pet.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import pet.auth.CredentialRecoveryRequired
import pet.auth.LocalLogin
import pet.auth.LoginResult
import pet.auth.RegisterResult
import pet.panel.rememberPanelPresenter

@Composable
fun PetApp(
    login: LocalLogin,
    connection: ConnectionPresenter,
    monitorConnection: suspend () -> Unit = { connection.monitor() },
    monitorPanel: suspend (suspend () -> Unit) -> Unit = { it() },
    offerScanner: OfferScanner? = null,
) {
    val session by login.session.collectAsState()

    MaterialTheme {
        Surface(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
            ) {
                Text("Pet IoT", style = MaterialTheme.typography.headlineMedium)
                val current = session
                if (current != null && login.canControlDevice()) {
                    // Device controls live only in this branch: without a local session they are not composed.
                    LaunchedEffect(connection) { monitorConnection() }
                    ConnectedPet(connection, offerScanner, monitorPanel, login::logout)
                } else {
                    ScrollableContent { AccessForm(login) }
                }
            }
        }
    }
}

@Composable
private fun ConnectedPet(
    connection: ConnectionPresenter,
    offerScanner: OfferScanner?,
    monitorPanel: suspend (suspend () -> Unit) -> Unit,
    logout: () -> Unit,
) {
    val link by connection.state.collectAsState()
    val device = link.device
    var showConnection by remember(device?.deviceId) { mutableStateOf(false) }
    val panel = device?.let { rememberPanelPresenter(it, link.address) }
    val online = link.status == ConnectionStatus.CONNECTED
    val available = online || link.status == ConnectionStatus.OFFLINE || link.status == ConnectionStatus.RECONNECTING

    if (panel != null && available && !showConnection) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { showConnection = true }) { Text("Conexión") }
            OutlinedButton(onClick = logout) { Text("Cerrar sesión") }
        }
        LaunchedEffect(panel, monitorPanel) { monitorPanel { panel.monitor() } }
        PanelScreen(panel, online)
    } else {
        ScrollableContent {
            ConnectionScreen(connection, offerScanner)
            if (panel != null && available) Button(onClick = { showConnection = false }) { Text("Abrir panel") }
            OutlinedButton(onClick = logout) { Text("Cerrar sesión") }
        }
    }
}

@Composable
internal fun ScrollableContent(content: @Composable () -> Unit) {
    Column(
        Modifier.verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) { content() }
}

@Composable
private fun AccessForm(login: LocalLogin) {
    val scope = rememberCoroutineScope()
    var registered by remember(login) { mutableStateOf<Boolean?>(null) }
    var recoveryRequired by remember(login) { mutableStateOf(false) }
    var readAttempt by remember(login) { mutableStateOf(0) }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(login, readAttempt) {
        try {
            registered = login.isRegistered()
        } catch (_: CredentialRecoveryRequired) {
            recoveryRequired = true
        }
    }

    if (recoveryRequired) {
        Text("Se requiere recuperar la cuenta local.", color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
        Text("Conserva los datos de la app y contacta a soporte antes de borrarlos.", textAlign = TextAlign.Center)
        OutlinedButton(onClick = {
            registered = null
            recoveryRequired = false
            readAttempt++
        }) { Text("Reintentar lectura de la cuenta") }
        return
    }

    val isRegistered = registered
    if (isRegistered == null) {
        CircularProgressIndicator()
        return
    }

    Text(if (isRegistered) "Inicia sesión para controlar tu mascota." else "Crea el usuario local de esta app.")
    val fieldModifier = Modifier.widthIn(max = 360.dp).fillMaxWidth()
    OutlinedTextField(username, { username = it }, fieldModifier, enabled = !busy, singleLine = true, label = { Text("Usuario") })
    OutlinedTextField(
        password, { password = it }, fieldModifier, enabled = !busy, singleLine = true,
        label = { Text("Contraseña") }, visualTransformation = PasswordVisualTransformation(),
    )
    if (!isRegistered) {
        OutlinedTextField(
            confirmation, { confirmation = it }, fieldModifier, enabled = !busy, singleLine = true,
            label = { Text("Repite la contraseña") }, visualTransformation = PasswordVisualTransformation(),
        )
    }
    message?.let { Text(it, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center) }

    Button(
        enabled = !busy && username.isNotBlank() && password.isNotEmpty(),
        onClick = {
            if (!isRegistered && password != confirmation) {
                message = "Las contraseñas no coinciden."
                return@Button
            }
            busy = true
            message = null
            scope.launch {
                val secret = password.toCharArray()
                try {
                    if (isRegistered) {
                        message = when (val result = login.login(username, secret)) {
                            LoginResult.Success -> null
                            LoginResult.InvalidCredentials -> "Usuario o contraseña incorrectos."
                            LoginResult.NotRegistered -> "Todavía no existe un usuario local.".also { registered = false }
                            is LoginResult.Locked -> "Demasiados intentos. Vuelve a probar en ${(result.retryAfterMs + 999) / 1000} s."
                        }
                    } else {
                        message = when (val result = login.register(username, secret)) {
                            RegisterResult.Success -> null
                            RegisterResult.AlreadyRegistered -> "Ya existe un usuario local.".also { registered = true }
                            is RegisterResult.InvalidInput -> result.reason
                        }
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (_: CredentialRecoveryRequired) {
                    recoveryRequired = true
                } catch (_: Exception) {
                    message = "No se pudo completar el acceso local."
                } finally {
                    secret.fill('\u0000')
                    password = ""
                    confirmation = ""
                    busy = false
                }
            }
        },
    ) { Text(if (isRegistered) "Iniciar sesión" else "Crear usuario") }
    if (busy) CircularProgressIndicator()
}
