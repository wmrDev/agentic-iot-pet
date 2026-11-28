# Registro de prueba

- ID de prueba / tarea: demo de banco «OLED blinking eyes»: cara «Normal» del boceto V01 (#3) en la OLED real, sobre el banco H01 (#7).
- Fecha, hora y responsable: 28-11-2026, junta del equipo. Código y carga de Walther con Claude Code; observación y video del equipo.
- Revisor: pendiente (revisión de agente en el PR).
- Commit o revisión exacta: código del commit `f15e99f` (rama `feat/H01-oled-blink`, sobre `main` en `18ed965`). Se compiló y cargó antes del commit, con el mismo contenido. Los ajustes posteriores de la revisión (registro del primer error y reprogramación a 100 kHz) solo se compilaron; no se cargaron en la placa. Configuración: `CONFIG_H01_TEST_OLED_BLINK=y`, SDA GPIO8, SCL GPIO9, `CONFIG_H01_I2C_SPEED_HZ=400000`, `CONFIG_H01_OLED_ADDR=0x3C`, `CONFIG_H01_OLED_SH1106=y`. Imagen `h01_banco.bin` con SHA-256 `352d9bfcaee0a96664444e554652fabd7c3c23f1193a06bbe686403b72a30a5b`.
- Entorno: físico.
- Hardware, sistema operativo y versiones: ESP32-S3 SuperMini (`FH4R2`) y OLED azul de 1,3" `IIC V2.2` (SH1106 confirmado en la estación 2.2). Windows 11, ESP-IDF v5.5.6, `COM12`.
- Condiciones iniciales, red, alimentación y permisos: el mismo montaje de la estación 2.2, alimentado por USB. El TTP223 y el LED siguen conectados, pero no participan.
- Comando o procedimiento reproducible: en `menuconfig` → *H01 bench* → *Test to run*, elegir «OLED blinking eyes (V01 sketch, bench demo)» con los pines y la dirección de la estación 2.2. Después `idf.py -p COM12 flash` y lectura del puerto.
- Resultado esperado: la cara «Normal» de `docs/diseno/cara-mascota.html`, es decir:
  - ojos redondeados de 28×36 px en x = 40 y x = 88;
  - mirada que se corre 8 px a cada lado cada 900 ms;
  - un parpadeo de 180 ms cada 3 200 ms.

  Sin errores de escritura por I²C.
- Resultado observado:
  - Log: `Blink demo running: 252 frames, 0 write errors in 10039 ms`, y después 250 cuadros y 0 errores en cada intervalo de 10 s, durante unos 35 s. Son unos 25 cuadros por segundo, sin reinicios ni caídas del puerto. La placa arrancó sola después de la carga.
  - Observación del equipo: la animación «quedó bien». Ojos redondeados, mirada a los lados y parpadeo como en el boceto. Hay un video corto en el chat del equipo; no se sube al repositorio.
- Estado: **PASÓ EN HARDWARE** (demo de banco).
- Evidencia: video de WhatsApp del equipo (sin subir) y este extracto del log serie:

  ```text
  I (10164) H01_I2C: Blink demo running: 252 frames, 0 write errors in 10039 ms
  I (20164) H01_I2C: Blink demo running: 250 frames, 0 write errors in 10000 ms
  I (30164) H01_I2C: Blink demo running: 250 frames, 0 write errors in 10000 ms
  ```

  El desplazamiento de 8 px y los tiempos de 180 ms y 3 200 ms vienen del código. A la vista solo se confirmó que la animación se parece al boceto; no se midieron.
- Defecto asociado o ajuste acordado: es una demo de banco aprobada en la junta (opción A) para mostrar V01 en la pantalla real. No sustituye a `firmware/main/display.c` de T03, que implementará las expresiones del producto.
- Qué no demuestra esta prueba: las demás expresiones del boceto, la prioridad entre expresiones, la cara del producto ni el consumo de la pantalla.
