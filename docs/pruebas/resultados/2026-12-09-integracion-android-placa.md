# Registro de prueba · Integración Android y placa

- ID de prueba / tarea: recorrido integrado de banco (#7, #29). No sustituye las fichas E01–E12.
- Fecha, hora y responsable: 9 de diciembre de 2026, de 20:25 a 21:06, Winderson.
- Revisor: pendiente.
- Commit o revisión exacta: `d7026c0`, árbol sin cambios al registrar. Firmware `prueba_usb.bin`, SHA-256 `c61026afa15476977d5d4101b86781c7daee456b0f903f25527c4df665a0fee0`. APK de depuración, SHA-256 `436c8a810a9414f351139d589bf51ebf60bc768fca14b2973eb2341b5a048f0a`.
- Entorno: físico.
- Hardware, sistema operativo y versiones: ESP32-S3 SuperMini, OLED, TTP223, LED; Galaxy S24 Ultra; laptop CachyOS; ESP-IDF 5.5.6. Sin micrófono ni amplificador.
- Condiciones iniciales, red, alimentación y permisos: TTP223 GPIO4, LED GPIO5, OLED GPIO8/9. Zona Wi-Fi del S24, 2,4 GHz, WPA2. Placa alimentada por USB.
- Comando o procedimiento reproducible:
  1. Cargar `firmware/` con los pines indicados e instalar la APK con `adb install`.
  2. Configurar el Wi-Fi por USB con un script temporal fuera del repositorio que envía `wifi.set` (la app de escritorio exige Windows según su código).
  3. `./gradlew :shared:benchPair` y escanear el QR con el S24.
  4. Desde la app: aviso manual, retorno a automático, solicitud sin toque y sesión de estudio.
- Resultado esperado: conexión con identidad verificada; los cambios protegidos se aplican solo con toque físico; la sesión de estudio termina al cumplir el tiempo.
- Resultado observado:
  - Emparejamiento: dos intentos fallidos (`UNCONFIRMED`; `CONFIRMATION_EXPIRED` con `Read timed out`) y el tercero correcto: cliente de PC, cliente revocado y Android. El toque de confirmación debe durar 300 ms o menos.
  - App: «Conectada · identidad verificada».
  - Aviso manual con toque: aplicado, LED encendido. Retorno a automático con toque: aplicado, LED apagado.
  - Solicitud sin toque: no cambió el modo.
  - Estudio de 1 minuto: en curso a las 4:56 y terminado a las 5:56 del arranque. Pausa registrada en el historial.
  - Pausa y reanudación (repetición, 21:06): en curso a las 10:16, en pausa a las 10:22, en curso a las 10:25 y terminada a las 10:32 del arranque, antes de cumplirse el minuto.
  - Ping de la laptop a la placa: entre 76 y 351 ms, con un paquete perdido de cinco.
- Estado: PASÓ EN HARDWARE (solo lo listado como aplicado; cambio de umbral NO EJECUTADO).
- Evidencia: [capturas de la app](../eva02/integrado-2026-12-09/README.md); las de terminal, en poder de Winderson (no versionadas).
- Defecto asociado o ajuste acordado (propuestas, sin acordar):
  1. El historial muestra «Confirmación física» también cuando la confirmación vence sin toque (entrada de las 4:20). El firmware registra el mismo evento al aplicar y al cancelar.
  2. Sin micrófono la app muestra nivel de sonido «0 %» en vez de «sin lectura».
  3. Al terminar el estudio la mascota no da señal visible (solo sonido) y la app no permite cambiar la expresión.
  4. A las 21:00 la app mostró «No se pudo confirmar el resultado de la orden» aunque el historial indicaba el cambio aplicado. No investigado.
  5. Un toque de más de 300 ms se ignora sin aviso al confirmar.
- Qué no demuestra esta prueba: sensor de sonido, parlante, reconexión tras cortes, rechazos del protocolo, consumo ni funcionamiento en otra red o teléfono.
