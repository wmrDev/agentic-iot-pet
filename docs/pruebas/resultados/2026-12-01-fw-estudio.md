# Registro de prueba · Órdenes de estudio, configuración y aviso en la placa

- ID de prueba / tarea: T04 (#8) y T03 (#6), frente `fw-estudio`. También el seguimiento D10 de #71 (test Unity de `handle_events`).
- Fecha, hora y responsable: 1 y 2 de diciembre de 2026. Codex CLI implementó la mayor parte y se detuvo por el límite de uso antes de hacer commit. Claude Code guardó el trabajo, ajustó la app de pruebas, verificó en QEMU y abrió el PR.
- Revisor: revisión D10 por un agente distinto, registrada en el PR.
- Commit o revisión exacta: `130bb63` (trabajo de Codex guardado sin cambios) y `4241793` (ajustes de la app de pruebas), sobre `main` 0dcbaaa.
- Entorno: simulado. Emulación ESP32-S3 en QEMU, sin red ni placa.
- Hardware, sistema operativo y versiones: Windows 11, ESP-IDF 5.5.6, Python 3.11.2, Xtensa GCC 14.2.0 y QEMU de Espressif.
- Condiciones iniciales, red, alimentación y permisos: flash y UART virtuales, consola por UART y QEMU sin red.
- Comando o procedimiento reproducible: `idf.py -C firmware build`, `idf.py -C firmware/test build` y Unity en QEMU con la receta de [fw-ordenes](2026-11-30-fw-ordenes.md#reproducir-unity-en-qemu), en un directorio de compilación nuevo.
- Resultado esperado: ambos proyectos compilan y Unity pasa sin fallos.
- Resultado observado:
  - **Fase roja.** El binario de Codex `unity-red.bin`, compilado antes de conectar las órdenes, dio 4 fallos esperados en `test_control.c`: la placa devolvía HTTP 400 donde los casos nuevos esperaban 409, 200 o 202. Los demás grupos pasaron.
  - **Ajustes de Claude.** La primera compilación del trabajo de Codex no enlazaba: la app de pruebas excedía `dram0_0_seg` en unos 36 KB, porque cada prueba reservaba un `telemetry_t` de 16 KB en `.bss`. Esos buffers pasaron al heap. Además:
    - `test_identity_https` esperaba el formato anterior de `GET /v1/state`;
    - `test_paused_tap_finishes_with_close_effects` no conectaba la telemetría a `events.c`, como sí lo hace `pet_app_init`, llamado desde `pet_app_start` (`pet_app.c:451`).
    
    Las pruebas siguen comprobando lo mismo.
  - **Verde.** 105 pruebas en cinco grupos (67, 7, 11, 14 y 6), sin fallos ni omitidas.
  - **Tamaño.** El firmware de producto compila y `prueba_usb.bin` ocupa 0xf2100 bytes, con el 53 % libre en la partición de 0x200000.
- Estado: PASÓ EN SIMULADOR.
- Evidencia: `firmware/test/build/qemu-claude/unity-claude.log` (local, no versionado).
- Defecto asociado o ajuste acordado: ninguno abierto.
- Qué no demuestra esta prueba: el TTP223, la NVS y el INMP441 reales, la latencia con TLS ni el recorrido desde la app. Los pasos de banco están en [T04_PLACA.md](../T04_PLACA.md), marcados NO EJECUTADO.
