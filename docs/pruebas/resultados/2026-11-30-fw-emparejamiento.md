# Registro de prueba

- ID de prueba / tarea: T02, C2-A, firmware de emparejamiento y revisión de #62.
- Fecha, hora y responsable: 2026-11-30, hora local de Chile, Codex CLI para Walther.
- Revisor: pendiente, Winderson o Maximiliano.
- Commit o revisión exacta: rama `codex/fw-emparejamiento` sobre `57876e447fffd5f6a7fa6edc9f24767f7f406d99`. Implementación en `7bdba1abe325f9aa40310c1eab16f2defac2a275`.
- Entorno: Windows, comprobaciones de compilación y ejecución sin placa.
- Hardware, sistema operativo y versiones: objetivo ESP32-S3, ESP-IDF 5.5.6, Xtensa GCC 14.2.0, Python 3.11.2, JDK 17, Gradle Wrapper 8.13 y SDK Android 36.
- Condiciones iniciales, red, alimentación y permisos: worktree limpio al inicio, `HEAD` igual a `origin/main` tras actualizar. Unity usa NVS de prueba y reloj monotónico inyectado. Acceso al SDK Android instalado para Gradle.
- Comando o procedimiento reproducible: tabla de verificaciones y pasos de banco de este registro.
- Resultado esperado: builds completos, rechazo uniforme sin credencial válida, una sola reserva, alta persistida tras la confirmación y revocación efectiva.
- Resultado observado: ver tabla. Las duraciones de 60 000, 15 000 y 30 000 ms son umbrales del contrato comprobados con el reloj de prueba.
- Estado: evidencia automática en la tabla y prueba física **NO EJECUTADA**.
- Evidencia: suite `firmware/test/main/test_pairing.c`, historial de la rama y este registro.
- Defecto asociado o ajuste acordado: #5, seguimiento de #62 y conexión de toque tras #65.
- Qué no demuestra esta prueba: tiempos físicos, comportamiento del GPIO, memoria durante el handshake, latencia de flash ni interoperabilidad TLS con Android o Windows.

## Verificaciones automáticas

| Verificación | Resultado observado |
|---|---|
| Compilación dirigida de `test_pairing.c` con el comando de `firmware/test/build/compile_commands.json`, antes de implementar | **FALLÓ** con código 1 en `pairing.h: No such file or directory`. Rojo de compilación por interfaz ausente. |
| `.gradlew.bat :androidApp:assembleDebug :desktopApp:compileKotlin :simulator:test :shared:desktopTest --console=plain` | Código 0 con acceso al SDK Android instalado. Gradle informó `BUILD SUCCESSFUL`, 56 tareas ejecutadas. |
| Compilación dirigida `-fsyntax-only` con las opciones del proyecto Unity | Código 0 para `identity.c`, `credentials.c`, `api.c`, `provisioning.c`, `pairing.c` y `test_pairing.c`. |

## Banco físico · NO EJECUTADA

1. Después de integrar #65, conectar la pulsación depurada a `pairing_note_press` y la liberación a `pairing_confirm_touch`, con el reloj del firmware. Consultar `pairing_touch_pending` para arbitrar el espacio de confirmación y la señal física con T04. Una pulsación iniciada antes de la reserva debe quedar fuera. Integrar con T03 la liberación del permiso del revocado y su historial de control.
2. Arrancar con el TTP223 sostenido para activar el aprovisionamiento USB. Configurar una red de banco, obtener una oferta y verificar la huella de clave del servidor en el handshake TLS antes de enviar el alta. Repetir con huella distinta y comprobar que el cliente corta la conexión antes del primer byte de aplicación.
3. Confirmar 202 antes del toque y 200 en la repetición exacta tras soltar el sensor dentro de la ventana. Probar vencimiento de oferta a 60 000 ms, ausencia de toque a 15 000 ms y retención solo hasta 30 000 ms desde el resultado. Comprobar que un toque confirma una sola operación y que un intento posterior con la oferta usada falla.
4. Emitir una oferta subsiguiente autenticada, listar clientes y probar un quinto cliente. Autorrevocar un cliente. Revocar otro con y sin toque. Comprobar 401 de la credencial revocada también por una conexión TLS reutilizada. Probar 401 sin credencial en ruta y método desconocidos, 413, 415 y el cierre de una lectura cuyo cuerpo se fragmenta durante más de 3 s.
5. Verificar el registro completo con valores sintéticos, excluyendo las tramas de intercambio USB `@pp1`. Buscar los valores de prueba fuera de las tramas sin copiar la captura sensible al repositorio. Registrar el comportamiento ante reinicio y pérdida de red.
6. Verificar la recuperación de un registro incompleto. El firmware mantiene el cierre ante un namespace de clientes sin blob. Para recuperar en banco con acceso físico y autorización de borrado, borrar exclusivamente `pet_secure` (0x210000, longitud 0x6000 en la tabla actual), reiniciar en aprovisionamiento USB y comprobar identidad nueva y ausencia de red y clientes anteriores. El gesto de restablecimiento de usuario queda pendiente de H01. El sostenido de arranque actual activa el aprovisionamiento.

## Decisiones para revisión

- Un cuerpo lento se corta a los 3 s y, cuando el socket permite contestar, recibe HTTP 408 con `INVALID_MESSAGE`. ¿Se debe fijar un código específico en el contrato?
- Si se pierde la dirección local durante una emisión HTTPS, la placa rechaza con 409 `NETWORK_REQUIRED` y evita emitir un secreto. ¿Debe incorporarse ese caso al contrato HTTPS?
- La integración del toque sigue a #65. Por ahora, la interfaz de toque admite pruebas de firmware con reloj inyectado. El gesto destructivo queda por medir y aprobar en H01.
