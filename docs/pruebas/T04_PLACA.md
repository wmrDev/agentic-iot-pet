# T04 · Pruebas en la placa

Procedimiento del paso 6 de T04 ([#8](https://github.com/wmrDev/agentic-iot-pet/issues/8)). **Estado: NO EJECUTADO.** Requiere la placa y los pines verificados en el [banco H01](../hardware/H01_BANCO.md).

Cada ejecución genera un registro con la [plantilla](PLANTILLA_RESULTADO.md), nombrado `AAAA-MM-DD-T04-<prueba>.md`.

## 1. Tests Unity en la placa

Desde la terminal ESP-IDF:

```powershell
cd firmware
idf.py -C test set-target esp32s3
idf.py -C test -p COM12 flash monitor
```

- **Esperado:** el resumen final de Unity con `0 Failures` sobre 64 tests. Copiar al registro las líneas finales del monitor.
- **Ojo:** `test_settings.c` borra la NVS de la placa. Después de los tests, volver a cargar el firmware de producto (paso 2).
- `test_env_esp_timer_ignores_settimeofday` es una prueba del entorno, no de la lógica de sesión: comprueba que `esp_timer` no cambia al mover la hora civil con `settimeofday`. Cambia la hora civil de la placa una hora y la restaura al terminar.

Si algún test falla, registrar cuál, el mensaje de Unity y la revisión. No corregir el test para que pase sin revisar antes la lógica.

## 2. Configurar y cargar el firmware de producto

```powershell
cd firmware
idf.py menuconfig
idf.py -p COM12 flash monitor
```

En `menuconfig` → **Pet hardware**, escribir solo los pines verificados en H01. Dejar **Sound capture calibrated** desactivado hasta hacer el paso 4.

Al arrancar, el monitor muestra `PET_SENSORS: touch=… led=… mic=…`, la configuración cargada y, si hubo un reinicio con sesión activa, `Previous session was interrupted by a reboot`.

## 3. Gestos y sesión (P02, P12 parcial, P15 parcial)

| Caso | Procedimiento | Esperado en el monitor |
|---|---|---|
| Toque breve | Tocar y soltar rápido | `study … phase=1` (en curso) y un sonido corto |
| Doble toque | Dos toques seguidos | `phase=2` (pausa); repetir: `phase=1` |
| Mantener | Mantener más de 0,8 s y soltar | `voice requested`, LED encendido; al soltar `voice released`, LED apagado. La sesión no cambia |
| Toque intermedio | Mantener unos 0,5 s | Nada |
| Fin de sesión | Esperar la duración por defecto (25 min), o bajarla temporalmente a 60 000 ms en `settings_defaults()` mientras no exista `config.set` | `phase=3` (terminada) y el sonido de fin |
| Reinicio con sesión | Iniciar una sesión y pulsar RESET | Al arrancar, `interrupted` y `phase=4`; sin duración inventada |
| Sin red | Todo lo anterior sin Wi-Fi configurado | Funciona igual: la sesión no depende de la red |

Anotar las duraciones reales de cada gesto (el banco H01 las mide) y comparar con las ventanas provisionales 300/350/800 ms de `gestures.h`. Si no coinciden, ajustar `GESTURE_WINDOWS_PROVISIONAL`, registrar los valores y repetir los tests.

### D14 · Cierre, escritura de la marca y vencimiento

1. Con el MAX98357A habilitado y sin Wi-Fi, iniciar una sesión y pausarla con doble toque. Anotar el tiempo acumulado y dejarla en pausa varios segundos. Dar un toque breve medido, dentro de la ventana provisional. Comprobar un solo evento `study_changed` con `phase=3`, el mismo tiempo acumulado y un solo sonido de fin. Una vez guardada la marca inactiva, reiniciar y comprobar que no aparece `interrupted`. Repetir con la sesión en curso y comprobar que el toque breve no la cambia. Registrar también los toques fuera de ventana, incluido el antecedente de 315 ms de H01, antes de proponer una calibración.
2. En copias de banco de la revisión anterior y de D14, instrumentar `settings_set_session_marker` con `esp_timer_get_time()` justo antes y después de la llamada. Registrar en RAM la hora de solicitud, el inicio y fin de escritura y los intervalos entre iteraciones alrededor de cada inicio y cierre. Volcar los datos fuera del ciclo medido. Anotar revisión, cantidad de repeticiones, duraciones en µs y máximo intervalo observado. En D14 comprobar que las escrituras se ejecutan en `pet_marker` y que el ciclo puede despachar el siguiente gesto sin esperar una respuesta de NVS. Medir los intervalos reales aunque la escritura esté en otra tarea.
   En la tarea `pet_marker`, recoger `uxTaskGetStackHighWaterMark(NULL)` después de varias escrituras de inicio y cierre, incluyendo un reintento si se instrumenta un fallo. Registrar el mínimo observado en bytes (pila asignada de 3 072 B), junto a la revisión, las repeticiones y las condiciones. Estado D10 **NO EJECUTADA**.
3. Mientras T03 no exponga confirmaciones, usar una compilación temporal de banco que programe `pet_request_confirmation` en la tarea de la mascota y registre el instante monotónico de creación, vencimiento y ambos bordes del TTP223. Con una confirmación de 15 s, soltar un toque breve justo antes del plazo y dejar que termine la ventana de doble toque después del plazo. Esperar una sola confirmación y ningún cambio de estudio. Repetir soltando en el vencimiento o después, tanto sin sesión como en pausa. Esperar cancelación sin inicio, reanudación ni cierre. Probar también un doble toque cuyo segundo contacto se suelte tarde. Dar un toque nuevo después del vencimiento y comprobar que recupera su función local. Guardar las marcas de tiempo observadas y retirar la instrumentación de banco.

## 4. Calibrar la captura de sonido

1. Con **Sound capture calibrated** desactivado, la placa guarda el nivel pero no reacciona.
2. Dejar la placa 60 s en silencio y luego producir el ruido de referencia (palmada a distancia fija, anotada). Leer los niveles en el banco H01 (prueba del INMP441), que imprime cinco valores por segundo.
   **Ojo:** esos niveles salen del firmware de banco H01, no del firmware de producto. No está verificado que el firmware H01 calcule el nivel igual que `sensors.c` (RMS sin componente continua sobre 24 bits, relativo a la escala digital); anotar en el registro la revisión del firmware H01 usada y comprobar después, con el firmware de producto, que el umbral elegido reacciona a la palmada y no al silencio.
3. Elegir un umbral entre el ruido de fondo y la palmada, con margen mayor que la histéresis (0,05). Anotarlo en el registro.
4. Mientras no exista `config.set` (T03), cambiar el valor por defecto en `settings_defaults()` o cargarlo por NVS, y activar **Sound capture calibrated**.

## 5. Sonido sin bucle (A01)

| Caso | Procedimiento | Esperado |
|---|---|---|
| Reacción | Palmada por encima del umbral | Un evento `sound_reaction` y un solo sonido de aviso |
| Ruido persistente | Ruido continuo por encima del umbral durante 10 s | Un solo aviso; no se repite mientras el ruido no baje |
| Silencio | `muted = true` en la configuración | Sin sonido; la sesión y los gestos siguen |
| Estabilidad | 20 avisos seguidos | Sin reinicios (`reset_reason` igual tras la prueba) |

Medir el tiempo entre el fin del sonido y la siguiente reacción posible. Si 200 ms no basta para evitar que la mascota reaccione a su propio sonido, ajustar `SOUND_DEFAULT_POST_PLAYBACK_MS` y registrar el valor medido.

## Evidencia de compilación

**Estado: compilación correcta; ejecución en placa NO EJECUTADA.** La compilación no equivale a prueba física.

| Campo | Valor |
|---|---|
| Revisión (commit) | `b503c73` |
| Entorno (ESP-IDF, sistema) | ESP-IDF v5.5.6, Xtensa GCC 14.2.0, Python 3.11.2 (entorno de ESP-IDF), Windows 11 Home 25H2 build 26200. Compiló Claude el 27-11-2026 por encargo de Walther. |
| `idf.py build` (producto) | Código 0. `prueba_usb.bin` de `0x447f0` bytes, 73 % libre en la partición de 1 MB; imagen total de 280 445 bytes. |
| `idf.py -C test build` (tests) | Código 0. `pet_state_test.bin` de `0x35420` bytes, 79 % libre. Los 61 tests no se ejecutaron: requieren la placa. |
| Advertencias relevantes | Ninguna en `firmware/main` ni en `firmware/test/main`. |

## Qué no demuestran estas pruebas

Órdenes desde Android o Windows (P03 completo, T03), confirmación de una operación real de la app (P12 completo), recuperación de telemetría por la red (P16, T05) ni consumo (E10 de EVA_02).

## Órdenes HTTPS y confirmación TTP223

**NO EJECUTADO.** Usar un cliente emparejado que acepte el estado ampliado de T04, con huella fijada. Registrar la revisión y las condiciones de banco.

1. Adquirir permiso y ejecutar inicio, pausa, reanudación y fin. Consultar estado y eventos. Cortar la red durante una sesión, restablecerla y verificar que el temporizador siguió avanzando. En pausa, un toque breve debe producir el mismo cierre que la orden.
2. Enviar una configuración con umbral y volumen. Verificar HTTP 202, LED intermitente y estado sin cambios. Mantener el permiso con renovaciones, tocar y consultar el resultado aplicado. Repetir la petición con el mismo ID y comprobar que no hay un segundo evento de configuración. Reiniciar y verificar que se conserva el umbral. Probar un par umbral/histéresis inválido que incluya otro cambio y comprobar que no se aplica ningún campo.
3. Pedir aviso manual, dejar vencer el permiso sin renovar y consultar la confirmación cancelada. Repetir con liberación explícita. Mantener el dedo apoyado desde antes de la caducidad y soltarlo después. No debe iniciarse una sesión ni activarse el aviso. Verificar también exclusión con una confirmación de emparejamiento.
4. Confirmar un aviso manual y volver a automático con otro toque. Verificar señal física, nivel relativo en el estado y recuperación por cursor de los eventos. Validar el INMP441 y el MAX98357A en el montaje y comprobar que la reproducción no provoca un bucle de reacción.
5. Medir el ciclo alrededor de las escrituras de NVS y los mínimos de pila libre en la tarea de la mascota, los escritores y HTTPS durante una consulta de eventos. Registrar las observaciones en la ficha de resultados de banco.
