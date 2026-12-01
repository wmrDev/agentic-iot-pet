# Registro de prueba · T03 conformidad HTTPS v1

- **ID de prueba / tarea:** C2-D, paso 5 de T03 ([#6](https://github.com/wmrDev/agentic-iot-pet/issues/6)).
- **Fecha, hora y responsable:** 30-11-2026, sesiones locales de las 19 y 20 h (America/Santiago). Codex CLI.
- **Revisor:** Agente de revisión independiente. Resultado registrado en el PR.
- **Commit o revisión exacta:** Base inicial `23028fde1172cba8ed4228cbd615de5f60aefb96`. Primera fase con `ContractV1Test` en el árbol de trabajo antes de añadir el runner. Primera verificación en `296c51898daa540e1aa1290dd50d5bce0fb93411`. Repetición en `652e7019cb744a7045348f54914a5204e8b43b71`, que integra `origin/main` (`0744519`).
- **Entorno:** Compilación local y pruebas JVM con el simulador HTTPS en proceso, sobre loopback. Reloj simulado para los cambios de expresión y reinicio del servidor con la misma identidad TLS.
- **Hardware, sistema operativo y versiones:** Windows 11 compilación 26200, Microsoft OpenJDK 17.0.20.1, Gradle 8.13, Kotlin 2.2.21, SDK Android API 36. ESP-IDF 5.5.6 y Python 3.11.2 para las compilaciones.
- **Condiciones iniciales, red, alimentación y permisos:** Identidad TLS y credenciales efímeras generadas por los tests. Sin destino de banco ni dispositivos conectados. `git check-ignore simulator/local-data/conformance.properties` confirmó que Git ignora ese archivo.
- **Comando o procedimiento reproducible y resultado observado:**

  | Comando | Resultado observado |
  | --- | --- |
  | `.\gradlew.bat :simulator:test --tests pet.simulator.ContractV1Test --console=plain` | Rojo inicial, código 1. Faltaban `ContractV1Cases` y `ConformanceWire`. |
  | `.\gradlew.bat :simulator:test --console=plain` | Primer runner, código 1. Un fallo de 11: el POST devolvió 401 pero `HttpsURLConnection` en modo streaming no expuso el cuerpo. Se cambió el transporte de prueba a `HttpClient`. |
  | `.\gradlew.bat :androidApp:assembleDebug :desktopApp:compileKotlin :simulator:test :shared:desktopTest --console=plain` | Código 0. APK de depuración y compilación Windows. 11 casos del simulador y 85 compartidos, con 0 fallos y 0 errores. |
  | `.\gradlew.bat :simulator:test :simulator:conformance --console=plain` | Fallo esperado, código 1 en `:simulator:conformance`. Explicó que falta configurar URL HTTPS, SPKI y credenciales en el archivo local e indicó el procedimiento. |

- **Resultado esperado:** Rechazos correlacionados de reintento expulsado, época anterior y arranque anterior. Un solo cuerpo HTTP 401 v1 para lectura y reintento con credencial ausente, ajena o revocada. Una huella incorrecta debe detener la conexión antes de HTTP.
- **Resultado observado:** En loopback, las cuatro comprobaciones del contrato pasaron y el caso de huella incorrecta falló en el handshake antes de recibir peticiones HTTP. El workflow existente usa `:simulator:test`.
- **Estado:** PASÓ EN SIMULADOR. Conformidad contra la ESP32-S3 **NO EJECUTADA**.
- **Evidencia:** XML JUnit en `simulator/build/test-results/test/` y `apps/shared/build/test-results/desktopTest/`. Código reproducible en `ContractV1Test` y `ContractV1Cases`.
- **Defecto asociado o ajuste acordado:** El 401 corresponde a una credencial desconocida para el destino o revocada. Una credencial vigente de ese destino con otro `client_id` conserva el 403 del contrato v1.
- **Qué no demuestra esta prueba:** Funcionamiento del servidor físico, espera interactiva de reinicio, persistencia de credenciales o del pin tras el reinicio de la placa, efectos en el OLED, rendimiento TLS ni pruebas Unity en hardware. Los rechazos esperados comparten el codificador v1 del simulador, por lo que una regresión común de formato podría quedar sin detectar en loopback.

## Repetición con `origin/main` actualizado

| Comando | Resultado observado |
| --- | --- |
| `.\gradlew.bat :simulator:test :simulator:conformance --console=plain` | `:simulator:test` pasó 11 pruebas. Código 1 esperado en `:simulator:conformance`. El mensaje indicó el archivo local, los datos requeridos y el procedimiento de banco. |
| `.\gradlew.bat :androidApp:assembleDebug :desktopApp:compileKotlin :simulator:test :shared:desktopTest --console=plain` | Tras definir `ANDROID_HOME` para el SDK local, código 0. APK de depuración generada, escritorio compilado, 95 pruebas compartidas sin fallos y resultado del simulador reutilizado de la ejecución anterior. |
| `idf.py -C firmware build` | Código 0 con ESP-IDF 5.5.6 y Python 3.11.2. Generó `prueba_usb.bin`. |
| `idf.py -C firmware/test build` | Código 0 con el mismo entorno. Generó `pet_state_test.bin`. |

La primera activación de ESP-IDF falló por la variable heredada `MSYSTEM`. Se quitó solo del proceso de PowerShell y se activó de nuevo. Las compilaciones se confirmaron el 01-12-2026. No se ejecutaron pruebas Unity en la placa.

Los cuatro jobs del [primer run de GitHub Actions del PR #67](https://github.com/wmrDev/agentic-iot-pet/actions/runs/46641929901) pasaron para el PR con punta `56cd940`, incluido Gradle con los casos del simulador HTTPS.

## Pendiente en banco

- **Procedimiento:** [Conformidad HTTPS v1 en banco](../T03-conformidad.md).
- **Estado:** NO EJECUTADA. Hace falta firmware con HTTPS v1, una placa de pruebas aprovisionada y un reinicio físico durante el caso de `boot_id`.
