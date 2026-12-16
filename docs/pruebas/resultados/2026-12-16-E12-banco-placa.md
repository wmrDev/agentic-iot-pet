# Registro de prueba

- ID de prueba / tarea: E12 · Banco de la placa ([ficha](../eva02/FICHAS.md#e12--banco-de-la-placa)) · #7, R02 #19.
- Fecha, hora y responsable: 16-12-2026, 19:30–19:40 (UTC−3), Walther (con Claude operando el puerto USB).
- Revisor: pendiente (integrante distinto de Walther).
- Commit o revisión exacta: repositorio en `main` `3426540`. Imagen cargada: `firmware/build/banco-producto/prueba_usb.bin`, compilada el 11-12 desde `2f08adc` con cambios sin commit (`project_version` = `2f08adc-dirty`: el `sdkconfig` del banco, ignorado por Git, desactiva micrófono y amplificador). SHA-256 `8d22b62c731850f088db398fb8f1ca3296666a323479aad745cf1cff1d6c4e27`.
- Entorno: físico, banco (placa sola, sin cliente de red).
- Hardware, sistema operativo y versiones: ESP32-S3 SuperMini en COM12 (`VID_303A&PID_1001`), PC Windows 11, esptool v4.14.0 del entorno ESP-IDF 5.5, pyserial.
- Condiciones iniciales, red, alimentación y permisos: alimentada y con consola por el USB-C del PC. La placa llevaba 154 s encendida (`reset_reason=POWERON`, `boot_count=1`).
- Comando o procedimiento reproducible:
  1. `python -m esptool --chip esp32s3 -p COM12 flash_id`.
  2. `python -m esptool --chip esp32s3 -p COM12 verify_flash 0x10000 prueba_usb.bin` (compara sin escribir).
  3. Tres reinicios con un pulso de RTS de 200 ms (DTR y RTS en bajo al abrir el puerto), separados por 18 s. Lectura del latido periódico del firmware, que repite motivo y contador de arranque. Observación a ojo de la OLED en cada arranque.
- Resultado esperado: identificación coincide con H01; arranque estable en los tres reinicios; cara en la OLED, centrada.
- Resultado observado:
  - **Chip:** ESP32-S3 (QFN56) revisión v0.2, 2 núcleos, cristal de 40 MHz, USB-Serial/JTAG, MAC `d0:cf:13:07:ad:2c`.
  - **Memoria:** flash integrada de 4 MB XMC (fabricante 20, dispositivo 4016, quad, 3,3 V por eFuse) y PSRAM integrada de 2 MB (AP_3v3).
  - **Imagen:** `verify OK (digest matched)` en 0x10000 para 1 011 744 bytes.
  - **Pinout de la imagen:** TTP223 GPIO4, LED GPIO5, OLED SDA GPIO8 / SCL GPIO9: los mismos comprobados en [H01 TTP223 y LED](2026-11-28-H01-ttp223-led.md) y [H01 OLED](2026-11-28-H01-oled.md). INMP441 y MAX98357A con pines en `-1` (desactivados): pendientes, no verificados.
  - **Reinicios:** tras el tercero, el latido informa `reset_reason=11 reset_name=USB boot_count=3`, memoria libre entre 99 632 y 99 668 B y latido cada 2 s. Ningún reinicio por pánico ni por watchdog.
  - **OLED:** en los tres arranques la cara apareció en unos 3 s (a ojo) y centrada.
- Estado: PASÓ EN HARDWARE, salvo las fotos (NO EJECUTADO el paso 1 en este registro).
- Evidencia: este registro con las líneas de esptool y del latido citadas arriba.
- Defecto asociado o ajuste acordado: la consola USB se cae con cada reinicio, así que el log de arranque no se captura (igual que en [T04 en placa](2026-12-11-T04-placa.md)); el motivo y el contador salen del latido. La imagen es `dirty`: no es reproducible desde Git sin el `sdkconfig` del banco.
- Qué no demuestra esta prueba: consumo (E10), sonido, micrófono ni el enlace con Android. Los 3 s hasta la cara no están cronometrados.
