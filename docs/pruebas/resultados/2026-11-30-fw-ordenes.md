# Registro de prueba · C3-A fw-ordenes

- ID de prueba / tarea — T03, frente C3-A, [issue #6](https://github.com/wmrDev/agentic-iot-pet/issues/6).
- Fecha, hora y responsable — 1 de diciembre de 2026, 10:41 (UTC−03:00) durante la verificación final, Codex CLI por encargo de Walther.
- Revisor — agente de revisión de código. El recorrido físico queda pendiente.
- Commit o revisión exacta — base `4fce163`, implementación verificada `6d35739`. La fase roja inicial se ejecutó sobre la base con los casos de prueba y las declaraciones incorporadas. Los casos añadidos durante la revisión fallaron antes de corregirlos.
- Entorno — compilación en Windows, emulación ESP32-S3 en QEMU y simulación JVM por HTTPS local.
- Hardware, sistema operativo y versiones — Windows 11, ESP-IDF 5.5.6, Python 3.11.2, Xtensa GCC 14.2.0, QEMU Espressif 9.2.2 (`esp_develop_9.2.2_20260417`), Microsoft OpenJDK 17.0.20.1 y Gradle 8.13.
- Condiciones iniciales, red, alimentación y permisos — flash y UART virtuales, QEMU sin red, reloj inyectado para autoridad y consumidor de prueba para la cola. Las pruebas JVM usaron la sesión normal de Windows para DPAPI y el SDK Android instalado.
- Resultado esperado — un único centro, caducidad y precedencia v1, reintentos sin efectos extra, estado aplicado y entrega asíncrona a la OLED.

## Comandos y resultado observado

| Comando o fase | Resultado observado | Estado |
| --- | --- | --- |
| `idf.py -C firmware build` | Código 0. Generó `firmware/build/prueba_usb.bin`. | COMPILA |
| `idf.py -C firmware/test build` | Código 0. Generó `firmware/test/build/pet_state_test.bin`. | COMPILA |
| Unity en QEMU, rojo inicial | Seis casos nuevos y seis fallos esperados. Las rutas aún devolvían 400 donde se esperaba 200 o 401, y la cola aún no estaba disponible. Los 85 casos previos pasaron. | FALLÓ (esperado) |
| Unity en QEMU, rojo de revisión | Tres de siete casos nuevos fallaron. El tipo JSON sin espacio antes de `charset` devolvía 415 y dos respuestas de revocación tenían un estado fijo. | FALLÓ (esperado) |
| Unity en QEMU, verde final | 92 pruebas, cero fallos y cero omitidas. Pasaron 67 casos de comportamiento local, 7 de identidad/HTTPS, 11 de emparejamiento y los 7 nuevos de control. | PASÓ EN SIMULADOR |
| `.\gradlew.bat :androidApp:assembleDebug :desktopApp:compileKotlin :simulator:test :shared:desktopTest --console=plain` | Código 0. APK y compilación de escritorio. Los resultados JUnit registraron 11 pruebas del simulador y 108 de escritorio aprobadas. La prueba de sistema operativo no compatible se omitió en Windows. | COMPILA / PASÓ EN SIMULADOR |
| `.\gradlew.bat :simulator:test :shared:desktopTest --console=plain` | Código 0. Ambas tareas de prueba estaban `UP-TO-DATE` tras el comando anterior. | PASÓ EN SIMULADOR |

La compilación local usó ccache desactivado tras detener dos intentos bloqueados. La primera ejecución JVM aislada encontró ocho fallos en pruebas que usan DPAPI. La sesión normal de Windows pasó esas pruebas. La suite de control cubre los límites de duración, expiración de permiso y expresión, 401 uniforme, precedencia de secuencia y época, expulsión de caché, revocación y entrega del último fotograma sin reenviar un reintento.

## Reproducir Unity en QEMU

Tras activar ESP-IDF 5.5.6 con Python 3.11 en `PATH`, desde la raíz del repositorio:

```powershell
$q = Join-Path (Get-Location) 'firmware/test/build/qemu-orders-nocache'
New-Item -ItemType Directory -Force $q | Out-Null
Set-Content -Encoding ASCII "$q/uart.defaults" 'CONFIG_ESP_CONSOLE_UART_DEFAULT=y','# CONFIG_ESP_CONSOLE_USB_SERIAL_JTAG is not set'
$env:CMAKE_BUILD_PARALLEL_LEVEL = '1'
idf.py --no-ccache -C firmware/test -B "$q" -D "SDKCONFIG=$q/sdkconfig" -D "SDKCONFIG_DEFAULTS=sdkconfig.defaults;$q/uart.defaults" build
Set-Location $q
python -m esptool --chip esp32s3 merge_bin --fill-flash-size 4MB -o unity-final.bin '@flash_args'
qemu-system-xtensa -M esp32s3 -drive file=unity-final.bin,if=mtd,format=raw -global driver=timer.esp32s3.timg,property=wdt_disable,value=true -nic none -display none -monitor none -serial stdio -no-reboot
```

Finalizar QEMU cuando aparezcan los cuatro resúmenes de Unity. Las salidas locales se guardaron en `firmware/test/build/qemu-orders-nocache/unity-*.log`. Los resultados JVM están en `simulator/build/test-results/test/` y `apps/shared/build/test-results/desktopTest/`.

## Banco T03 · NO EJECUTADO

1. Conectar la SH1106 de 128×64 a 3,3 V y GND. Configurar `CONFIG_PET_OLED_SDA_GPIO=8` y `CONFIG_PET_OLED_SCL_GPIO=9` para el montaje H01. Los pines vienen en `-1`. El firmware usa la dirección `0x3C` y 400 kHz, comprobados por el equipo en la estación H01. [Registro físico H01](2026-11-28-H01-oled.md).
2. Preparar la revisión `6d35739` en la placa de banco. Usar el aprovisionamiento de pruebas y la huella SPKI obtenida por un canal de confianza. Ejecutar `.\gradlew.bat :simulator:conformance --console=plain` desde la raíz y reiniciar la placa cuando lo pida la tarea. [Procedimiento de conformidad](../T03-conformidad.md).
3. Con el cliente autorizado y la identidad TLS fijada, adquirir el permiso y enviar `happy` por 1.000 ms. Comprobar visualmente la cara y el retorno a `idle`. Confirmar `applied`, `state.expression=happy` y su posterior retorno a `idle` en `GET /v1/state`. Liberar el permiso y repetir desde el otro cliente en el recorrido Android y Windows.
4. Con ambos GPIO de la OLED en `-1`, repetir la orden. El JSON debe registrar la expresión aplicada y la respuesta debe incluir `X-Pet-Display: unavailable`. Registrar la revisión, los resultados observados y las condiciones de banco.

Quedan por medir en placa el tiempo de confirmación con TLS, la actualización visible y el heap disponible con la OLED activa. La tarea de pantalla encola el último estado y puede omitir estados intermedios de una ráfaga. El ACK confirma el estado lógico. Los dibujos son fotogramas fijos adaptados de V01. [Referencia visual V01](../../diseno/cara-mascota.html).

## Pregunta abierta del contrato

¿Qué política debe adoptar el contrato para un reintento exacto de un rechazo retenido tras un cambio de época? La implementación reproduce `DeviceAuthority`, que comprueba el contenido antes de la época del resultado guardado y devuelve `STALE_EPOCH` si la época cambió.
