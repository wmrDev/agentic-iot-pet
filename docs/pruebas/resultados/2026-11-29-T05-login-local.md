# Registro de prueba

- ID de prueba / tarea: T05 (#9), acceso local de la app: `LocalLoginTest`, `DesktopCredentialStoreTest` y compilación de ambas apps.
- Fecha, hora y responsable: 2026-11-28, noche (registro con fecha de entrega 29-11). Agente Claude por encargo de Walther.
- Revisor: revisión D10 de agente en el PR; falta la revisión humana.
- Commit o revisión exacta: rama `claude/feat-login-local-21baf1` sobre `f8dfdea`. El commit de los tests y el de la implementación se indican en el PR.
- Entorno: simulado. Tests JVM de escritorio sin dispositivo ni proveedor.
- Hardware, sistema operativo y versiones: PC de Walther, Windows 25H2 (build 26200), Microsoft OpenJDK 17.0.20.1, Gradle 8.13, Kotlin 2.2.21, AGP 8.11.1, compileSdk 36.
- Condiciones iniciales, red, alimentación y permisos: sin red necesaria; `ANDROID_HOME=%LOCALAPPDATA%\Android\Sdk`.
- Comando o procedimiento reproducible:
  1. `./gradlew.bat :shared:desktopTest --console=plain`
  2. `./gradlew.bat :desktopApp:compileKotlin :androidApp:assembleDebug --console=plain`
- Resultado esperado: los tests nuevos fallan antes de implementar y pasan después; los 21 tests de T01 siguen pasando; ambas apps compilan.
- Resultado observado:
  - Rojo 1: con solo los tests, `compileTestKotlinDesktop` falla porque no existen `CredentialStore`, `LocalLogin` y los demás tipos.
  - Rojo 2: con la API declarada y cuerpos `TODO()`, salen 38 tests completados y 17 fallidos: los 16 de `LocalLoginTest` y el de `DesktopCredentialStoreTest`. Los 21 de T01 pasan.
  - Verde: `BUILD SUCCESSFUL`. Pasan 38 de 38: `LocalLoginTest` 16, `DesktopCredentialStoreTest` 1, `DeviceAuthorityTest` 15, `ProtocolTest` 5 y `ContractExamplesTest` 1. No hubo fallos ni omitidos.
  - `:desktopApp:compileKotlin` y `:androidApp:assembleDebug` dan `BUILD SUCCESSFUL` y generan `androidApp-debug.apk`, sin avisos del compilador.
  - Costo de PBKDF2-HMAC-SHA256 con 600 000 iteraciones en este PC (JCA, jshell, cuatro corridas): 415, 239, 206 y 197 ms. La primera incluye el calentamiento.
- Estado: PASÓ EN SIMULADOR.
- Evidencia: salida de Gradle y los XML de `apps/shared/build/test-results/desktopTest/`, que no se versionan.
- Defecto asociado o ajuste acordado: ninguno abierto. Ver los riesgos más abajo.
- Qué no demuestra esta prueba:
  - No se ejecutó la UI a mano: no se probó crear usuario, entrar, salir ni el bloqueo en una ventana real de Windows o en un teléfono.
  - No se midió el costo de derivación en los teléfonos de referencia; el plan pide fijar las iteraciones después de medir.
  - No se ejecutó `AndroidCredentialStore` en un dispositivo, porque no hay tests instrumentados.
  - No prueba la persistencia de Room ni el historial, que siguen pendientes en T05.

## Diseño implementado

- `apps/shared/src/commonMain/kotlin/pet/auth/LocalLogin.kt`:
  - Una sola cuenta local por instalación, creada la primera vez.
  - El verificador es PBKDF2-HMAC-SHA256 de 32 bytes, con una sal aleatoria de 16 bytes de `SecureRandom`.
  - Usa 600 000 iteraciones por defecto (valor de OWASP). Las iteraciones se guardan en cada registro, así que cambiarlas no invalida los registros anteriores.
  - La comparación es en tiempo constante y no se corta en la primera diferencia. El usuario y la contraseña se comparan siempre, sin cortocircuito.
  - Tras 5 fallos seguidos, el acceso queda bloqueado 30 s. Durante el bloqueo no se deriva ni se acepta la contraseña correcta. Un acceso correcto reinicia el contador.
  - `canControlDevice()` solo es verdadero con una sesión abierta. `logout()` cierra la sesión.
- Lo que se guarda: `CredentialCodec` escribe `version`, `algorithm`, `username`, `iterations`, `salt` y `verifier`, con los dos últimos en Base64. Nunca guarda la contraseña. Si un registro está corrupto o tiene tamaños inválidos, se trata como inexistente.
- PBKDF2 y la sal usan `expect/actual` sobre JCA (`PBKDF2WithHmacSHA256`) en `androidMain` y `desktopMain`. No hay criptografía propia.
- Almacenamiento:
  - Windows: `%APPDATA%\PetIoT\local-login.txt`, con escritura atómica.
  - Android: `noBackupFilesDir/local-login.txt` con `AtomicFile`. El manifiesto ya excluye los respaldos.
- UI (`PetApp.kt`):
  - Muestra el formulario de crear usuario, con confirmación de la contraseña, o el de iniciar sesión.
  - La pantalla actual y el botón «Sign out» se componen solo con una sesión abierta.
  - La derivación corre en `Dispatchers.Default` y la lectura o escritura del archivo en `Dispatchers.IO`. Los campos de contraseña se vacían después de cada intento.

## Riesgos y pendientes

- **minSdk 24 frente a API 26:** Android incluye `PBKDF2WithHmacSHA256` desde la API 26. En Android 7.x la app mostraría «Local sign-in failed». Los teléfonos del equipo usan Android 14. Queda para decisión del equipo subir minSdk a 26.
- **El bloqueo vive en memoria:** tras la revisión D10 hay un solo `LocalLogin` por proceso (`LocalAccess` en Android, `main` en Windows), así que rotar la pantalla ya no reinicia el contador ni cierra la sesión. Aun así, matar el proceso sí lo reinicia. Quien tiene acceso al archivo puede intentar fuerza bruta fuera de la app; lo único que lo frena es el costo de PBKDF2. Guardar el contador queda pendiente.
- **Dos procesos a la vez en Windows:** si dos instancias crean el usuario al mismo tiempo en el primer arranque, gana la última escritura. En Windows `ATOMIC_MOVE` reemplaza el destino de todos modos, así que quitar `REPLACE_EXISTING` no lo evita. Hace falta un bloqueo de archivo si llega a importar.
- **La contraseña queda en memoria:** los campos de Compose guardan la contraseña como `String` inmutable. `fill` solo borra la copia en `CharArray`.
- **Sin test de UI:** que los controles se oculten sin sesión se comprueba solo con `canControlDevice()` y leyendo `PetApp.kt`. No hay test de Compose ni una prueba manual hecha.
- **Sin cifrado adicional:** el diseño (sección 8) prevé Keystore en Android y el almacenamiento protegido de Windows. Por ahora el archivo queda en el almacenamiento privado de la app, sin ese cifrado. Queda pendiente junto con Room.
- **Recuperación:** no hay forma de recuperar la contraseña olvidada. Si se borra el archivo, la app vuelve a pedir que se cree el usuario.
- **Interfaz del plan:** el plan describía `LocalLogin.verify(password: CharArray): Boolean`. Se implementó `login(username, password): LoginResult`, para poder distinguir el bloqueo, el usuario inexistente y el éxito.
