# Pendientes de evidencia para el informe 2 · 11 de diciembre

Base: `main` en `d7026c0` y la [prueba integrada del 9-12](https://github.com/wmrDev/agentic-iot-pet/pull/88) (PR abierto). Entrega: 16-12. Todo lo de abajo está **NO EJECUTADO** salvo lo indicado. Un registro por prueba con la [plantilla](../pruebas/PLANTILLA_RESULTADO.md).

## Ya cubierto el 9-12 (falta solo versionar y revisar)

Emparejamiento verificado, aviso manual y retorno a automático con toque, solicitud sin toque rechazada, estudio con pausa y reanudación, OLED. Es un recorrido de banco, no las fichas formales. Falta: fusionar #88 y que alguien distinto de Winderson revise los registros.

## Faltante, por prioridad

| # | Qué | Ficha / indicador | Requiere | Estado |
|---|---|---|---|---|
| 1 | Cambio de umbral con toque, y rechazo de umbral inválido | E04, E05 · ind. 16, 24 | Placa + S24 | Pendiente (el 9-12 no se probó) |
| 2 | Segundo celular: instalar la misma APK, emparejar (oferta nueva), repetir E02–E06 | E01, E02 · ind. 8, 12, 29 | INFINIX + placa; el INFINIX ya no sirve si la placa tiene 4 clientes (borrar uno) | Pendiente |
| 3 | Corte de 5 min con placa alimentada, reconexión, eventos sin duplicados | E09 · ind. 18, 28 | Placa + un celular | Pendiente |
| 4 | Rechazos contra la placa: credencial revocada, otra huella, orden vieja, etc. (cliente de PC) | E08 · ind. 14, 16, 17 | Placa + PC | Pendiente |
| 5 | Orden con ACK y cara en OLED (`expression.set`) | E07 | Placa + PC | Pendiente |
| 6 | Consumo: C1–C6 con DT-830B y vídeo | E10, E11 · ind. 25 | Adaptador USB con VBUS accesible (no está en el inventario) | Pendiente; sin adaptador queda NO EJECUTADA |
| 7 | Identificar el prototipo: fotos, `flash_id`, 3 reinicios | E12 · ind. 12 | Placa | Pendiente (rápida) |
| 8 | INMP441: repetir el control con 3,3 V verificados y probar **otro módulo** | H01 · ind. 12, 27 | Otro INMP441 | Sin causa determinada; sin micrófono no hay E03 completo |
| 9 | MAX98357A y parlante: tono de prueba | H01, E06 | Módulo confirmado y pines elegidos | Sin ejecutar |
| 10 | E11: teléfono bloqueado 30 min | E11 · P18 | Placa + celular | Pendiente |

Si el tiempo no alcanza, el orden de valor para el informe es 7 → 1 → 2 → 3 → 4 → 6. Lo que no se pueda hacer se declara `NO EJECUTADA` con motivo; no se rellena.

## Antes de volver a la placa

- Los 5 defectos propuestos en el registro del 9-12 siguen sin decisión: «Confirmación física» en el historial al vencer sin toque, sonido «0 %» sin micrófono, sin señal visible al terminar el estudio, «No se pudo confirmar el resultado» a las 21:00 y toque > 300 ms ignorado sin aviso. Decidir cuáles se corrigen antes de repetir (cambian la APK/firmware y obligan a repetir en ambos celulares) y cuáles se declaran como límite en el informe.
- Congelar una sola APK y una sola imagen de firmware para toda la ronda; anotar los SHA-256 (los del 9-12 son `436c8a81…` y `c61026af…`).
- Placa a 4 clientes máximo; el cliente de PC cuenta.

## Para el texto del informe (sección 6 y tabla)

- Subir la fila «Funciones con la placa en dos Android» de NO EJECUTADA a «parcial» citando el registro del 9-12, y separar INMP441 «FALLÓ, causa sin determinar».
- Actualizar el borrador `EVA2-informe.md` y `EVA2-tabla-pruebas.md` solo con lo que quede registrado en `main`.
- Aún sin resolver fuera del hardware: respaldo escrito del profesor (ind. 4), revisión docente de interfaz (ind. 7), revisión cruzada (#86) y ensayo cronometrado (ind. 12, 13, 15).
