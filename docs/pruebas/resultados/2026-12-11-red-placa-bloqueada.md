# Registro de prueba · Enlace de red con la placa (E02–E09 bloqueadas)

- ID de prueba / tarea: preparación de E01–E12 (#29). Resultado: no se pudo establecer el enlace de red con la placa.
- Fecha y responsable: 11 de diciembre de 2026, Walther con Claude. Revisor: pendiente.
- Commit o revisión exacta: `d7026c0`. Firmware `prueba_usb.bin` compilado el 04-12 desde `45ecf5e` (sin cambios de firmware hasta `d7026c0`), SHA-256 `2a0680098827b5dba6614f15d11938a0c39f2d92b65786d6b8d4004b6c0a4f91`. APK de depuración SHA-256 `04638facb02606d0898ee518c1d1271a446edeadf8ad4870a25c91972139bac4`.
- Entorno: físico. ESP32-S3 SuperMini en protoboard (OLED, TTP223, LED, INMP441 sin datos), alimentada por USB del PC; INFINIX X6731 (Android 14, API 34, arm64-v8a, parche 2025-06-05); ESP-IDF 5.5.6 en Windows.
- Procedimiento: se borraron `nvs` y `pet_secure`, se cargó la imagen `producto`, se configuró el Wi-Fi por USB con `wifi.set` sosteniendo el TTP223 al arrancar (script temporal fuera del repositorio) y se intentó alcanzar el puerto 443 desde el PC y desde el INFINIX.
- Resultado observado:
  - E12 (identificación): ESP32-S3 (QFN56) rev v0.2, flash embebida 4 MB (XMC), PSRAM 2 MB, MAC `d0:cf:13:07:ad:2c`. Faltan los tres reinicios de la ficha. Fotos del montaje en poder de Walther (no versionadas).
  - E01 (INFINIX): APK anterior (0.1.0, minSdk 24, del 28-11) desinstalada e instalada la actual (0.1.0, minSdk 26); solo se concedió INTERNET al instalar. Falta anotar los permisos pedidos al abrir.
  - `wifi.set` fue `applied` con el hotspot del INFINIX (canal 12, 2,4 GHz; IP 10.161.97.146) y con el router HUAWEI (IP 192.168.1.103). En ambos casos la placa asoció y recibió IP.
  - Alcance: ni el PC ni el INFINIX pudieron resolver la dirección de la placa (ARP sin respuesta), hacer ping ni abrir el puerto 443, en ambas redes y con la placa cerca. Con el router, la señal varió entre -48 y -89 dBm según el arranque (canales 5 y 6) y en algunos arranques no hubo IP en 30 s.
  - Se probó una imagen con el ahorro de energía del Wi-Fi desactivado (`esp_wifi_set_ps(WIFI_PS_NONE)`, el log mostró `pm type: 0`; SHA-256 `4a85cd046cd6eaa4ed3855194f4e88669d79a5ef46f358268d80a36d1b2afcad`): sin cambio. El cambio no se conservó; la placa quedó con la imagen `2a068009…`.
  - Se despejaron los cables del lado de la antena: sin cambio.
  - Log de arranque con `E i2c.master: I2C bus is still busy but software timeout detected`; la OLED mostró los ojos cortados y desplazados.
  - Un segundo intento de alta (con la imagen nueva) falló por falta de toque al arrancar (`PROVISIONING_INACTIVE`).
- Estado: E02–E09 NO EJECUTADAS (sin enlace de red). E12 parcial (identificación hecha, reinicios pendientes). E01 parcial.
- Causa: sin determinar. Hipótesis sin confirmar: aislamiento del punto de acceso, ahorro de energía del Wi-Fi (descartada con la prueba anterior), mala recepción de la antena o defecto de la placa. El 9-12 el mismo tipo de enlace funcionó con una imagen compilada en CachyOS y otro teléfono (Galaxy S24 Ultra); no hay hasta ahora evidencia que explique la diferencia.
- Defecto asociado: error I2C y ojos mal dibujados en la OLED (no confirmado si afecta a la funcionalidad).
- Qué no demuestra: nada sobre la lógica del firmware ni de la app; solo que en esta sesión no se logró el enlace.

## Intento de emparejamiento con el INFINIX (tarde del 11-12) · NO LOGRADO

Se quiso emparejar el INFINIX con la placa. No se obtuvo ninguna oferta ni QR; el INFINIX no llegó a escanear nada. Estado: emparejamiento NO EJECUTADO en Windows/INFINIX. Observaciones, todas sin causa confirmada:

- **App de escritorio («Alta por USB»).** Con la placa en modo de aprovisionamiento, «Generar QR para Android» devolvió «La placa no respondió a tiempo» y, tras reiniciar la placa, «Se interrumpió la comunicación con el puerto USB». Un programa de prueba con la misma librería (jSerialComm 2.11.4) mostró que abrir `COM12` reinicia la placa (apareció el banner `ESP-ROM:esp32s3-20210327`). Como el modo de aprovisionamiento depende de un toque en el arranque, la app queda sin ese toque en cuanto abre el puerto. La prueba del 1-12 declaraba esta comunicación como no verificada con la placa real. Winderson no usó la app de escritorio el 9-12: usó un script temporal y `:shared:benchPair` desde CachyOS.
- **USB de la placa.** Tras un reinicio, `PROVISIONING_INACTIVE` y `NETWORK_REQUIRED` llegaron a los 0–3 s. A partir de unos 4–6 s las escrituras por USB dan tiempo agotado hasta el siguiente reinicio (repetido tres veces, también sin tocar el sensor y con DTR activo o no). En una captura pasiva de 20 s, el último log fue a los 3,6 s y no aparecieron los `Heartbeat` siguientes (se emiten cada 2 s). Puede ser un bloqueo del firmware o del USB de la placa; no se distinguió. No se comprobó si ocurre con otra imagen.
- **Oferta por red.** `offer.create` respondió `NETWORK_REQUIRED` a los 3 s del arranque (la placa aún no tenía IP) y, después, ya no admitió escrituras; no se pudo pedir de nuevo con red.
- **Zona Wi-Fi del PC.** Windows no la activó («el equipo no tiene ninguna conexión Ethernet, Wi-Fi o de datos móviles»): el único Wi-Fi disponible era el hotspot del INFINIX, sin datos.
- **Toque de arranque.** Con el dedo mantenido durante minutos la placa respondió `PROVISIONING_INACTIVE`. Hipótesis sin confirmar: el TTP223 se recalibra tras un toque continuo largo.
- En el último arranque la placa asoció con `HUAWEI-dX7z` (canal 5, -68 a -72 dBm) con `pm type: 1`.

Siguientes pasos propuestos (sin acordar): repetir el procedimiento de Winderson tal cual (portátil con Linux, zona Wi-Fi de un Samsung); investigar el bloqueo del USB a los pocos segundos con una compilación de depuración; corregir en `SerialPort.kt` la apertura del puerto (esperar el reinicio y no abrir con DTR/RTS activos).

## Actualización posterior (11-12, tarde)

La explicación de «bloqueo del USB» de arriba quedó descartada como causa: con el micrófono activo, la primera escritura a la OLED fallaba a los ~0,3 s y dejaba colgado el bus I2C; con el micrófono desactivado la placa respondió a 40 de 40 pings durante 2 minutos y el puerto 443 abrió. La causa dentro del montaje (acoplamiento del I2S a SCL u otra) no está confirmada. Detalle y estado por prueba en `2026-12-11-oled-parpadeo-i2s.md`. El emparejamiento con el INFINIX sigue NO EJECUTADO.
