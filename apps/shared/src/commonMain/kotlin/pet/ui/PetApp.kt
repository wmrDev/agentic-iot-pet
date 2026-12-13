package pet.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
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
import pet.ui.theme.ErrorState
import pet.ui.theme.FeedbackBanner
import pet.ui.theme.PetFace
import pet.ui.theme.PetGlyph
import pet.ui.theme.PetIcon
import pet.ui.theme.PetLinkStatus
import pet.ui.theme.PetMood
import pet.ui.theme.PetSection
import pet.ui.theme.PetTheme
import pet.ui.theme.PetTone
import pet.ui.theme.PrimaryButtonModifier
import pet.ui.theme.StatusChip

@Composable
fun PetApp(
    login: LocalLogin,
    connection: ConnectionPresenter,
    monitorConnection: suspend () -> Unit = { connection.monitor() },
    monitorPanel: suspend (suspend () -> Unit) -> Unit = { it() },
    offerScanner: OfferScanner? = null,
) {
    val session by login.session.collectAsState()

    PetTheme {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            val current = session
            if (current != null && login.canControlDevice()) {
                // Device controls live only in this branch: without a local session they are not composed.
                LaunchedEffect(connection) { monitorConnection() }
                ConnectedPet(connection, offerScanner, monitorPanel, login::logout)
            } else {
                ScrollableContent { AccessScreen(login) }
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
    var tab by remember(device?.deviceId) { mutableStateOf(PanelTab.HOME) }
    val panel = device?.let { rememberPanelPresenter(it, link.address) }
    val online = link.status == ConnectionStatus.CONNECTED
    val available = online || link.status == ConnectionStatus.OFFLINE || link.status == ConnectionStatus.RECONNECTING

    if (panel != null && available) {
        // Como antes: el panel consulta la placa solo mientras se ve; en la pestaña Conexión se detiene.
        if (tab != PanelTab.CONNECTION) {
            LaunchedEffect(panel, monitorPanel) { monitorPanel { panel.monitor() } }
        }
        PanelScreen(panel, online, tab, onTabChange = { tab = it }, onLogout = logout) {
            ConnectionScreen(connection, offerScanner)
        }
    } else {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            AppHeader(link.status.toLinkStatus(), logout)
            ScrollableContent { ConnectionScreen(connection, offerScanner) }
        }
    }
}

/** Encabezado de las pantallas con sesión: nombre, estado y cerrar sesión. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppHeader(status: PetLinkStatus, logout: () -> Unit) {
    val spacing = PetTheme.spacing
    Row(
        Modifier.fillMaxWidth().padding(start = spacing.lg, end = spacing.xs, top = spacing.sm, bottom = spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        // Con letra grande el chip baja bajo el nombre; cerrar sesión queda siempre a la derecha.
        FlowRow(
            Modifier.weight(1f),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Pet IoT", style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            StatusChip(status)
        }
        IconButton(onClick = logout) { PetIcon(PetGlyph.LOGOUT, contentDescription = "Cerrar sesión") }
    }
}

@Composable
internal fun ScrollableContent(content: @Composable () -> Unit) {
    val spacing = PetTheme.spacing
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState())
            .padding(horizontal = spacing.lg, vertical = spacing.md),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(spacing.lg),
    ) { content() }
}

/** Acceso local: la cara de la mascota arriba y el formulario en una tarjeta. */
@Composable
private fun AccessScreen(login: LocalLogin) {
    val spacing = PetTheme.spacing
    Column(
        Modifier.widthIn(max = spacing.contentMaxWidth).fillMaxWidth().padding(top = spacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        PetFace(PetMood.REST, Modifier.widthIn(max = 240.dp).fillMaxWidth())
        Text("Pet IoT", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })
        Text(
            "Tu compañera de estudio. Los datos de acceso quedan solo en este equipo.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
    PetSection("Acceso") { AccessForm(login) }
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
        ErrorState(
            "Se requiere recuperar la cuenta local.",
            "Conserva los datos de la app y contacta a soporte antes de borrarlos.",
        )
        OutlinedButton(modifier = PrimaryButtonModifier, onClick = {
            registered = null
            recoveryRequired = false
            readAttempt++
        }) { Text("Reintentar lectura de la cuenta") }
        return
    }

    val isRegistered = registered
    if (isRegistered == null) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }

    Text(
        if (isRegistered) "Inicia sesión para controlar tu mascota." else "Crea el usuario local de esta app.",
        style = MaterialTheme.typography.bodyLarge,
    )
    val fieldModifier = Modifier.fillMaxWidth()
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
    message?.let { FeedbackBanner(it, PetTone.DANGER) }

    Button(
        modifier = PrimaryButtonModifier,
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
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
}
