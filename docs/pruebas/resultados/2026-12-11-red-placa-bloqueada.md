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
