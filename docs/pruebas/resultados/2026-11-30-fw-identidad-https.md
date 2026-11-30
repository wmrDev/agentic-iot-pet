# Registro de prueba · T02, identidad y HTTPS de firmware

- **ID de prueba / tarea** — T02, ciclo 1 del firmware, issue #5.
- **Fecha, hora y responsable** — 30-11-2026, sesión de las 10 h en America/Santiago, Codex CLI.
- **Revisor** — revisión estática de agente contra los contratos y el código de ESP-IDF 5.5.6. Revisión de equipo pendiente.
- **Commit o revisión exacta** — base `2d832ae`. Árbol Git del código verificado, `b75d832de818bbb97fcf5bebeb15185fcb6e90d8`, calculado con un índice temporal. La fase roja inicial usó esa base con el archivo de pruebas `5fae55d33f2484d8efc2fafb0050c8f36ba96f14` como blob Git.
- **Entorno** — compilación en Windows y ejecución simulada en QEMU para ESP32-S3.
- **Hardware, sistema operativo y versiones** — Windows 11 build 26200, ESP-IDF 5.5.6, Python 3.11.2, Xtensa GCC 14.2.0 y QEMU Espressif 9.2.2 (`20260417`). La placa de destino es un ESP32-S3 SuperMini de 4 MB de flash y 2 MB de PSRAM.
- **Condiciones iniciales, red, alimentación y permisos** — sin placa conectada. El build de producto mantiene PSRAM desactivada. Compilación con `CCACHE_DISABLE=1` tras detectar que la caché detenía Ninja.
- **Comando o procedimiento reproducible** — comandos de la tabla y procedimiento de QEMU de abajo.
- **Resultado esperado** — los casos nuevos fallan en rojo y pasan con el firmware implementado. Las dos imágenes caben en sus particiones y el comando Gradle termina con código 0.
- **Resultado observado** — se cumplieron los resultados esperados del frente. La suite Unity preexistente repitió cinco fallas en ambas fases.
- **Estado** — PASÓ EN SIMULADOR para las siete pruebas nuevas. FALLÓ en cinco pruebas Unity preexistentes. NO EJECUTADA en placa.
- **Evidencia** — salidas de compilación en `build/fw-native/`, salidas de QEMU en `build/fw-native/qemu/` y resultados de escritorio en `apps/shared/build/test-results/desktopTest/`.
- **Defecto asociado o ajuste acordado** — la revisión detectó aceptación de un escape Unicode inválido y tratamiento de un registro NVS faltante como vacío. Ambos casos se reprodujeron y se corrigieron. La revisión también condujo a preservar la oferta durante `wifi.set`, respetar el vencimiento monotónico y acotar el envío USB y los registros HTTP.
- **Qué no demuestra esta prueba** — entropía física, persistencia tras corte de alimentación, funcionamiento USB o Wi-Fi con hardware, handshake TLS en la placa ni consumo de RAM durante el handshake.

## Verificación automática

| Comando o prueba | Resultado observado |
|---|---|
| `.\gradlew.bat :androidApp:assembleDebug :desktopApp:compileKotlin :simulator:test :shared:desktopTest --console=plain` | Código 0. APK de depuración y escritorio compilados. `:shared:desktopTest` ejecutó 69 pruebas con cero fallas. `:simulator:test` informó `NO-SOURCE`. |
| `idf.py -C firmware build` y `idf.py -C firmware size` | Código 0 en ambos. `size` informó 972 553 bytes. `prueba_usb.bin` ocupa 972 672 bytes (`0xed780`) y deja 1 124 480 bytes libres en `factory` (2 MiB). La tabla usa una flash de 4 MB. |
| `idf.py -C firmware/test build` y `idf.py -C firmware/test size` | Código 0 en ambos. `size` informó 258 925 bytes. `pet_state_test.bin` ocupa 259 040 bytes (`0x3f3e0`) en la partición de 1 MiB de pruebas. |
| Unity en QEMU, fase roja | 6 pruebas nuevas, 5 fallas esperadas. El caso de tramas inválidas pasó con el analizador provisional que rechazaba todas las entradas. |
| Unity en QEMU, firmware del frente | 7 pruebas nuevas, 0 fallas. Cubren huella SHA-256, operaciones USB, tramas inválidas y límite de 1 024 bytes, 401 exacto, estado 200 y cierre seguro de un registro NVS faltante. |

Se probó el analizador C con cJSON de ESP-IDF en Windows. El escape Unicode malformado se aceptó antes de la corrección y se rechazó después. Una prueba nativa de la lectura del registro, con la respuesta NVS simulada, pasó de `ESP_OK` a `ESP_ERR_INVALID_STATE` para un espacio existente con la clave del registro ausente. La suite Unity final ejecuta ese caso con NVS emulada.

Para QEMU se compiló `firmware/test` en un directorio aparte con los valores predeterminados del proyecto y un archivo temporal que seleccionó `CONFIG_ESP_CONSOLE_UART_DEFAULT=y` y desactivó `CONFIG_ESP_CONSOLE_USB_SERIAL_JTAG`. Se construyó la imagen virtual en el directorio de build con `python -m esptool --chip esp32s3 merge_bin --fill-flash-size 4MB -o green-flash.bin '@flash_args'`. Se ejecutó `qemu-system-xtensa -machine esp32s3 -nographic -monitor none -no-reboot -drive file=green-flash.bin,if=mtd,format=raw` y se recogió su salida virtual.

En la suite preexistente hubo 61 pruebas y 5 fallas, idénticas en rojo y verde. Unity informó `Unity 64-bit Support Disabled` en `test_gesture_tap_reported_after_double_gap`, `test_gesture_double_tap_never_also_taps`, `test_gesture_events_carry_first_release` y `test_telemetry_overflow_is_counted_and_reported_as_gap`. `test_confirmation_rejects_tap_released_at_expiry` esperaba 0 y recibió 2.

## Procedimiento de banco

1. Confirmar la variante ESP32-S3 SuperMini y configurar en `menuconfig` el GPIO del TTP223 verificado en el banco. Cargar la imagen de producto en una placa de laboratorio autorizada. Inhabilitar el eco y la captura de tramas USB que puedan contener contraseñas u ofertas.
2. Arrancar con y sin el TTP223 presionado. Sin pulsación, verificar `PROVISIONING_INACTIVE`. Con pulsación, comprobar `hello` y la huella de 64 caracteres en minúsculas. Repetir tras reiniciar y cortar la alimentación para comprobar persistencia de `device_id` y huella. Comprobar que el modo vence a los 300 000 ms.
3. Sin red, verificar que `hello` devuelve `host: null` y `offer.create` devuelve `NETWORK_REQUIRED`. En una WLAN de laboratorio, enviar `wifi.set` con `ssid` y `password`. Confirmar que obtiene IPv4, sobrevive a un reinicio y conserva el perfil anterior si la conexión nueva falla. Cortar y restaurar la WLAN para observar los reintentos y el comportamiento local mientras falta red.
4. Solicitar una oferta con `client_kind` válido. Verificar formato, huella, vigencia y repetición del último `request_id` activo antes y después de un `wifi.set` al mismo perfil. Repetir el identificador tras el vencimiento y esperar `OFFER_EXPIRED`. Guardar únicamente los códigos y observaciones, sin la trama ni el secreto.
5. Usar un cliente que compruebe la huella SPKI durante el handshake antes de enviar cualquier petición. Con la huella correcta, comprobar TLS 1.2 o superior y el mismo 401 para una credencial ausente o desconocida. Comprobar 413 para un cuerpo JSON de más de 1 024 bytes y 415 para un tipo no admitido o UTF-8 inválido. Con una huella incorrecta, observar el rechazo del handshake y la ausencia de tráfico de aplicación.
6. Medir en placa el tiempo de generación y handshake, el heap disponible y el comportamiento local con Wi-Fi y HTTPS activos. Tras integrar el ciclo 2, repetir con un cliente registrado para observar el 200, `boot_id` distinto tras reiniciar, `ALREADY_PAIRED` en USB y el 401 uniforme tras revocar.

## Decisiones para revisar

- Se usa `password` como prescribe el contrato USB. `GET /v1/state` admite una petición sin cuerpo y rechaza un cuerpo JSON válido con 400. Los límites de transporte siguen aplicándose si se envía cuerpo.
- USB permite repetir la última oferta activa y devuelve el tiempo que le queda. Al caducar se necesita un `request_id` nuevo. La capa de almacenamiento distingue un espacio NVS existente sin su registro y corta la operación ante ese error.
- La configuración guarda identidad y red en una partición NVS separada de los ajustes de mascota. El cifrado en reposo y la resistencia a lectura física de flash requieren decisiones y verificación aparte.
