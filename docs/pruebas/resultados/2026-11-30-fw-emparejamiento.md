# Registro de prueba

- ID de prueba / tarea: T02, C2-A, firmware de emparejamiento y revisión de #62.
- Fecha, hora y responsable: 2026-11-30, resultados recogidos desde las 16:04 CLST (UTC-03), Codex CLI para Walther.
- Revisor: Claude Sonnet, revisión D10 registrada en el PR #66. Validación física pendiente.
- Commit o revisión exacta: rama `codex/fw-emparejamiento` sobre `57876e447fffd5f6a7fa6edc9f24767f7f406d99`. Implementación en `7bdba1abe325f9aa40310c1eab16f2defac2a275`.
- Entorno: Windows, comprobaciones de compilación y ejecución sin placa.
- Hardware, sistema operativo y versiones: objetivo ESP32-S3, ESP-IDF 5.5.6, Xtensa GCC 14.2.0, Python 3.11.2, JDK 17, Gradle Wrapper 8.13 y SDK Android 36.
- Condiciones iniciales, red, alimentación y permisos: worktree limpio al inicio, `HEAD` igual a `origin/main` tras actualizar. Unity usa NVS de prueba y reloj monotónico inyectado. Acceso al SDK Android instalado para Gradle.
- Comando o procedimiento reproducible: tabla de verificaciones y pasos de banco de este registro.
- Resultado esperado: builds completos, rechazo uniforme sin credencial válida, una sola reserva, alta persistida tras la confirmación y revocación efectiva.
- Resultado observado: ver tabla. Las duraciones de 60 000, 15 000 y 30 000 ms son umbrales del contrato comprobados con el reloj de prueba.
- Estado: compilaciones aprobadas, 16 casos del frente y de identidad **PASARON EN SIMULADOR**. La ejecución completa de Unity reprodujo los cinco fallos de la revisión base. Prueba física **NO EJECUTADA**.
- Evidencia: suite `firmware/test/main/test_pairing.c`, historial de la rama y este registro.
- Defecto asociado o ajuste acordado: #5, seguimiento de #62 y conexión de toque tras #65.
- Qué no demuestra esta prueba: tiempos físicos, comportamiento del GPIO, memoria durante el handshake, latencia de flash ni interoperabilidad TLS con Android o Windows.

## Verificaciones automáticas

| Verificación | Resultado observado |
|---|---|
| Compilación dirigida de `test_pairing.c` con el comando de `firmware/test/build/compile_commands.json`, antes de implementar | **FALLÓ** con código 1 en `pairing.h: No such file or directory`. Rojo de compilación por interfaz ausente. |
| `.gradlew.bat :androidApp:assembleDebug :desktopApp:compileKotlin :simulator:test :shared:desktopTest --console=plain` | Código 0 con acceso al SDK Android instalado. Gradle informó `BUILD SUCCESSFUL`, 56 tareas ejecutadas y 69 pruebas de escritorio sin fallos. La tarea del simulador informó `NO-SOURCE`. |
| Compilación dirigida `-fsyntax-only` con las opciones del proyecto Unity | Código 0 para `identity.c`, `credentials.c`, `api.c`, `provisioning.c`, `pairing.c` y `test_pairing.c`. |

| `idf.py -C firmware -B <worktree>/firmware/build/product build` | Código 0. Se generó `prueba_usb.bin`. |
| `idf.py -C firmware/test -B <worktree>/firmware/test/build/qemu -D SDKCONFIG=<config> -D SDKCONFIG_DEFAULTS="sdkconfig.defaults;<uart.defaults>" build` | Código 0. Se generó `pet_state_test.bin` para QEMU. El archivo local `uart.defaults` seleccionó `CONFIG_ESP_CONSOLE_UART_DEFAULT=y`. |
| `idf.py -C firmware build` e `idf.py -C firmware/test build` en GitHub Actions | Ambos aprobados con la configuración estándar de ESP-IDF 5.5.6. También aprobaron el diagnóstico H01 y Gradle. [Ejecución de la revisión `4438851`](https://github.com/wmrDev/agentic-iot-pet/actions/runs/46490109893). |
| Unity en QEMU ESP32-S3 | 9 casos nuevos y 7 de identidad/HTTPS sin fallos. La suite anterior reportó 61 casos, 5 fallos y 0 omitidos, idénticos a la base `57876e4`. |

Los intentos locales iniciales quedaron detenidos en ccache y después encontraron archivos de Ninja bloqueados. Los builds aprobados usaron directorios independientes y `IDF_CCACHE_ENABLE=0`. El producto conservó la configuración estándar.

Para reproducir la ejecución de Unity, desde el directorio de salida UART se generó una flash virtual con `python -m esptool --chip esp32s3 merge_bin --fill-flash-size 4MB -o pair-qemu.bin '@flash_args'`, y se ejecutó con `qemu-system-xtensa -machine esp32s3 -drive file=pair-qemu.bin,if=mtd,format=raw -display none -monitor none -serial stdio -no-reboot`. La consola pertenece a QEMU.

Para la comparación se extrajo `git archive 57876e4 firmware`, se compiló Unity con el mismo ajuste UART y se ejecutó desde una segunda flash virtual. Los 61 casos de la suite anterior y los siete de identidad/HTTPS dieron los mismos resultados en ambas revisiones. Los cinco fallos coincidieron por nombre y mensaje:

- `test_gesture_tap_reported_after_double_gap`, `test_gesture_double_tap_never_also_taps`, `test_gesture_events_carry_first_release` y `test_telemetry_overflow_is_counted_and_reported_as_gap`: `Unity 64-bit Support Disabled`.
- `test_confirmation_rejects_tap_released_at_expiry`: `Expected 0 Was 2`.

## Banco físico · NO EJECUTADA

1. Verificar en placa la conexión del TTP223 y el LED tras #65. Una pulsación iniciada antes de la reserva debe quedar fuera. Una pulsación larga o soltada al vencer la ventana no debe confirmar ni disparar un gesto de estudio o voz. Integrar con T03 la liberación del permiso del revocado y su historial de control.
2. Arrancar con el TTP223 sostenido para activar el aprovisionamiento USB. Configurar una red de banco, obtener una oferta y verificar la huella de clave del servidor en el handshake TLS antes de enviar el alta. Repetir con huella distinta y comprobar que el cliente corta la conexión antes del primer byte de aplicación.
3. Confirmar 202 antes del toque y 200 en la repetición exacta tras soltar el sensor dentro de la ventana. Probar vencimiento de oferta a 60 000 ms, ausencia de toque a 15 000 ms y retención solo hasta 30 000 ms desde el resultado. Comprobar que un toque confirma una sola operación y que un intento posterior con la oferta usada falla.
4. Emitir una oferta subsiguiente autenticada, listar clientes y probar un quinto cliente. Autorrevocar un cliente. Revocar otro con y sin toque. Comprobar 401 de la credencial revocada también por una conexión TLS reutilizada. Probar 401 sin credencial en ruta y método desconocidos, 413, 415 y el cierre de una lectura cuyo cuerpo se fragmenta durante más de 3 s.
5. Verificar el registro completo con valores sintéticos, excluyendo las tramas de intercambio USB `@pp1`. Buscar los valores de prueba fuera de las tramas sin copiar la captura sensible al repositorio. Registrar el comportamiento ante reinicio y pérdida de red.
6. Verificar la recuperación de un registro incompleto. En una placa de banco, simular solo la pérdida del blob de identidad y comprobar que el arranque conserva la red, cambia la huella, vacía `pet_clients` y exige el modo físico de aprovisionamiento para emitir una oferta USB. Con la identidad intacta, un namespace de clientes sin blob impide autenticar. El gesto de restablecimiento completo queda pendiente de H01.

## Decisiones para revisión

- Un cuerpo lento se corta a los 3 s y, cuando el socket permite contestar, recibe HTTP 408 con `INVALID_MESSAGE`. ¿Se debe fijar un código específico en el contrato?
- Si se pierde la dirección local durante una emisión HTTPS, la placa rechaza con 409 `NETWORK_REQUIRED` y evita emitir un secreto. ¿Debe incorporarse ese caso al contrato HTTPS?
- Al revocar un alta todavía retenida, se borra también la credencial en RAM y el reintento de alta recibe `OFFER_CONSUMED`. ¿Debe precisarse este caso en D15?
- El gesto de restablecimiento completo queda por medir y aprobar en H01.

## Revisión D10 del PR #66

- ID de prueba / tarea: T02, recuperación de identidad TLS ausente y confirmación de emparejamiento con TTP223.
- Fecha y responsable: rojo el 2026-11-30, verificación de la integración el 2026-12-01 (CLST), Codex CLI para Walther.
- Revisor: [revisión D10 del PR #66](https://github.com/wmrDev/agentic-iot-pet/pull/66).
- Revisiones: `6fa9beb` (rojo de identidad), `705fa04` (arreglo y casos Unity de toque), `c31a584` (integración de `origin/main` en `0744519`, que incluye #65, #64 y #63).
- Entorno: Windows, ESP-IDF 5.5.6, Python 3.11.2, QEMU Xtensa 9.2.2 para ESP32-S3. Unity usa una flash virtual, NVS de prueba y un reloj inyectado para los gestos.
- Condiciones iniciales: se genera una identidad, se registra un cliente sintético y se elimina solo el blob de identidad. Para el toque se simulan muestras del sensor antes, durante y al vencer la reserva.
- Resultado esperado: conservar la identidad y la credencial mientras el blob exista. Si falta, guardar un registro de clientes vacío antes de persistir la identidad nueva, emitir un aviso sin secretos, rechazar la credencial antigua y permitir la primera oferta en modo de aprovisionamiento. Solo una pulsación nueva y breve dentro del plazo confirma el alta.
- Defecto asociado: con identidad regenerada y clientes huérfanos, ninguna app superaba TLS y USB rechazaba la primera oferta con `ALREADY_PAIRED`. La recuperación conserva la red y obliga a emparejar de nuevo con la huella nueva.
- Qué no demuestra esta prueba: temporización física del TTP223 y del LED, latencia de NVS en el ciclo de gestos, aprovisionamiento USB ni TLS entre apps y placa. Banco físico **NO EJECUTADO**.

| Comando o procedimiento | Revisión y resultado observado |
|---|---|
| `idf.py -C firmware build` | `c31a584`, código 0. Se generó `prueba_usb.bin`. |
| `idf.py -C firmware/test build` | `c31a584`, código 0. Se generó `pet_state_test.bin` con la configuración estándar. |
| Compilar Unity con UART y ejecutar QEMU con el procedimiento de este registro | `6fa9beb`, **FALLÓ**. `test_identity_recovers_from_missing_blob` informó `Expected FALSE Was TRUE`: la credencial antigua seguía autenticando tras cambiar de identidad. La suite de emparejamiento registró 9 casos y 1 fallo. |
| Compilar Unity con los casos de toque antes de implementar el filtro | Rojo de compilación previo a `705fa04`, por declaración implícita de `pairing_filter_touch`. |
| Compilar Unity con UART y `CONFIG_UNITY_ENABLE_64BIT=y`, y ejecutar QEMU con el procedimiento de este registro | `c31a584`, **PASÓ EN SIMULADOR**. 85 casos, 0 fallos y 0 omitidos: 67 de estado y gestos, 7 de identidad/HTTPS y 11 de emparejamiento. Pasaron la regresión de identidad y los dos casos de toque. Se observó `Identity missing; client registry cleared`, sin datos de identidad ni credenciales. |
| `.\gradlew.bat :androidApp:assembleDebug :desktopApp:compileKotlin :simulator:test :shared:desktopTest --console=plain` | `c31a584`, código 0 con `ANDROID_HOME` apuntando al SDK instalado. El simulador registró 6 casos y 0 fallos. Escritorio registró 95 casos, 0 fallos y 1 omitido (`WindowsSecretStoreTest.rejectsUnsupportedOperatingSystem`, en Windows). Tres casos del simulador agotaron sus plazos en el primer intento con SDK y pasaron al repetir con `--continue`. El intento final del comando exacto terminó con `BUILD SUCCESSFUL`. |
| `npx.cmd --yes @fission-ai/openspec@2.1.0 validate 02-secure-device --strict --no-interactive` | `c31a584`, código 0. OpenSpec declaró válido el cambio tras conservar los escenarios de firmware y de cuenta local. |

La revisión documenta la precedencia de 413/415/400/408 sobre el 401 uniforme. El riesgo aceptado es que una lectura lenta de un cuerpo de hasta 1 024 bytes puede ocupar la tarea HTTPS hasta 3 s antes de autenticar. El plazo es un límite de software y queda pendiente medirlo en placa.

Para las compilaciones ESP-IDF se activó el entorno de PowerShell con Python 3.11.2, sin las variables heredadas de MSYS, con `IDF_CCACHE_ENABLE=0` y `CMAKE_BUILD_PARALLEL_LEVEL=1`. La ejecución en QEMU usó un directorio de salida aparte y una consola UART virtual.
