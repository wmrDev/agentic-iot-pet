# Depuración de la placa · lista de tareas de hardware

Lista de trabajo para Walther y Winderson, a partir de la sesión del 05-12. El orden y el procedimiento de cada bloque siguen en la [hoja de hardware](../entrega/2026-12-04-hoja-hardware.md). Marcar cada casilla solo con un registro en `docs/pruebas/resultados/`.

**Guía visual de mediciones:** abrir [`mediciones-dt830b.html`](mediciones-dt830b.html) en el navegador (doble clic tras clonar). Muestra la perilla y los bornes del DT-830B, dónde apoyar cada punta en la protoboard, evalúa cada lectura y copia un resumen para pegarlo en el chat o en el registro. Es un esquema: la serigrafía de la placa y de cada módulo manda.

## Estado al 05-12

| Bloque | Estado | Registro |
|---|---|---|
| A · Unity en la placa | **PASÓ EN HARDWARE**: 105 tests, 0 fallos | [T04 Unity](../pruebas/resultados/2026-12-05-T04-unity.md) |
| B · Gestos, sesión y LED | Gestos y LED pasan; aviso de sesión interrumpida y fin a los 25 min sin verificar | [T04 gestos](../pruebas/resultados/2026-12-05-T04-gestos.md) |
| B · OLED | **FALLÓ**: apagada; el diagnóstico `h01-oled`, que pasó el 28-11, responde `OLED did not answer` | Mismo registro |
| C · Wi-Fi, emparejamiento, E01–E09 | NO EJECUTADA | — |
| D · INMP441 | NO EJECUTADA; sigue sin reloj en SCK desde el 28-11 | [H01 INMP441](../pruebas/resultados/2026-11-28-H01-inmp441.md) |
| E · MAX98357A, E06 | **NO EJECUTABLE**: el amplificador no se adquirió por falta de stock. No conectar el parlante a la placa | — |
| F · Consumo C1–C6 | NO EJECUTADA; necesita un adaptador USB con VBUS accesible. C5 queda sin amplificador | — |
| G · E07, E08, E11 | NO EJECUTADA | — |

La placa quedó con la imagen de diagnóstico `h01-oled` cargada.

## Tareas

### 1. OLED (bloquea la cara de la demo)

- [ ] Con el USB desconectado, pestaña **OLED** de la guía: puntas, riel + contra riel −, VCC, GND, SCK (morado → pin 9), SDA (verde → pin 8), SCK contra SDA.
- [ ] Con USB: 3,3 V entre VCC y GND de la pantalla.
- [ ] Corregir el primer punto que falle y reconectar el USB: con `h01-oled` deben verse un borde y dos ojos.
- [ ] Recargar `producto` y comprobar la cara. Actualizar el registro de gestos.

Montaje revisado el 05-12: morado y verde en la columna **b** (equivale a la **a**: a–e de una fila están unidas); rojo y gris en los rieles a la altura de la fila 30. El rojo y el gris deben ir en los **rieles**, no en la fila 30 central, que es el pin de 5V.

### 2. INMP441

- [ ] Pestaña **Micrófono**, pasos 1 a 8, sin USB.
- [ ] Cargar `h01-sck` y, tocando el TTP223, medir 3,3 V en la soldadura del pin 10, la fila 24 y el SCK del micrófono. El primer punto sin 3,3 V es el corte.
- [ ] Corregir, cargar `h01-mic` y medir VDD, L/R (0 V) y SCK (~1,6 V). Repetir silencio y palmadas.

### 3. Gestos pendientes

- [ ] Reinicio con sesión activa: ver `interrupted` y `phase=4` (la captura del 05-12 perdió el arranque; abrir el monitor antes de pulsar reset).
- [ ] Reinicio sin sesión: sin `interrupted`.
- [ ] Tres reinicios para E12.

### 4. Red y Android (bloque C)

- [ ] Router o hotspot sin aislamiento entre clientes; INFINIX cargado.
- [ ] Emparejar **primero** el cliente de banco (`:shared:benchPair`), después el INFINIX.

### 5. Consumo (bloque F)

- [ ] Conseguir el adaptador USB con VBUS accesible, o dejar E10 `NO EJECUTADA` con ese motivo.

## Notas de la sesión

- Antes de cada carga, comprobar que `COM12` es `VID_303A`. Cerrar cualquier monitor serie antes de cargar: el puerto ocupado da `Acceso denegado`.
- Cargar con esptool usando `--after no_reset` deja la placa en el cargador; reiniciarla con `--after hard_reset`.
- [T04_PLACA §1](../pruebas/T04_PLACA.md) dice 64 tests; la imagen actual ejecuta 105.
- Componentes sin uso previsto en el diseño: elevador HW-668 (SX1308) y disipadores. No conectarlos.
