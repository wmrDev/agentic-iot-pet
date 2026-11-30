# Contrato de sincronización incremental — propuesta v1

T05, paso 1 ([#9](https://github.com/wmrDev/agentic-iot-pet/issues/9)) y D13 ([#28](https://github.com/wmrDev/agentic-iot-pet/issues/28)). Describe el comportamiento para implementar y probar. Se aplican el [protocolo v1](PROTOCOLO_INICIAL.md), el [emparejamiento con la placa](EMPAREJAMIENTO.md) y los tipos de evento del [borrador de T04](ESTUDIO_Y_EVENTOS.md). La lectura de eventos y la réplica tienen cursores independientes.

## Placa → app: `GET /v1/events`

La placa origina y ordena sus eventos. Un cliente autenticado puede leerlos con HTTPS y la huella de la placa fijada, incluso sin permiso de control. La consulta omite ambos parámetros para la primera lectura, o envía `?boot_id=<uuid>&last_sequence=<entero>`. En el código corresponden a `SyncCursor(bootId, lastSequence)`. El par se valida completo. Se rechazan parámetros desconocidos, repetidos, incompletos o fuera de rango con 400 `INVALID_MESSAGE`. Los UUID se escriben en forma canónica minúscula y los enteros en decimal sin signo, fracción ni exponente.

La secuencia es consecutiva, comienza en 1 para cada arranque y tiene el rango de telemetría de T04 (hasta 4 294 967 295, sin reutilización dentro del arranque). El 0 representa el inicio. La placa lee la página de una vista coherente del búfer. El 200 JSON UTF-8 contiene:

| Campo | Regla |
|---|---|
| `version` | Entero 1 |
| `events` | Hasta 32 eventos en orden ascendente, estrictamente posteriores a `last_sequence`. Cada uno tiene `sequence`, `uptime_ms`, `kind` y `value` de T04. |
| `next_cursor` | `{boot_id, last_sequence}`, con la última secuencia entregada o la secuencia solicitada si la página está vacía. En una primera lectura vacía usa el arranque actual y 0. |
| `gap` | Booleano. Vale `true` si el búfer ya perdió eventos posteriores al cursor, es decir, si `last_sequence + 1` es menor que la primera secuencia disponible. En ese caso la página parte en el primer evento disponible. |

- Una secuencia futura en el arranque actual recibe 400 `INVALID_MESSAGE`. Si el `boot_id` difiere, la placa responde 409 `STALE_BOOT` según v1, con `request_id: null`. La app vuelve a consultar el estado, registra la discontinuidad del reinicio y empieza desde 0 para el nuevo arranque. Conserva el historial anterior.
- Cada app separa historiales por `device_id`. Dentro de una placa, el identificador de evento es `(boot_id, sequence)`. La app valida versión, arranque, orden, rangos, continuidad y cursor de respuesta antes de guardar. Una respuesta de otra placa o de un arranque distinto del solicitado se descarta.
- La app guarda eventos, brecha y cursor en una misma transacción Room. Una página repetida no duplica filas ni mueve el cursor hacia atrás. Una respuesta inválida, un fallo de escritura o una desconexión dejan vigente el último cursor confirmado localmente. Repetir una consulta puede entregar más eventos recién producidos o indicar una brecha si hubo sobreescritura. Recibir una página vacía deja al cliente al día en esa lectura.
- Una brecha queda visible en el historial y al enviar a Windows. La lectura posterior recupera lo disponible. El cursor del búfer de muestras de T04 es independiente. En la prueba de cinco minutos sin red se buscan al menos 300 muestras con la placa alimentada, o se registra la brecha observada si hubo sobreescritura o reinicio.

## Android → Windows: `POST /v1/sync/batches`

Android origina el envío desde su cola durable en Room. Encola eventos de placa ya persistidos, con su identificador de origen, brechas y cambios compartidos confirmados por el centro. Windows actúa como réplica de ese flujo y confirma después de guardar. La operación no transfiere el permiso de control. Ambos usan la red local con TLS verificado.

Durante el alta autorizada del diseño (sección 8, paso 4), cada app genera su propia identidad y vincula la identidad pública de la otra al cliente autorizado y al ámbito del emparejamiento. Android verifica la huella de la clave TLS de Windows fijada durante el alta antes de enviar datos. Windows verifica en cada petición que el emisor demuestre posesión de la identidad vinculada a Android y que siga autorizado para ese flujo. El receptor deriva el emisor de esa autenticación. Un identificador en el cuerpo, la IP o estar emparejados por separado con la misma placa son insuficientes. Las claves privadas permanecen locales. Las huellas se guardan en almacenamiento protegido y no se reemplazan automáticamente. El mecanismo de intercambio autenticado y la prueba de posesión se deben aprobar antes de habilitar la operación. Una identidad ausente, distinta o revocada bloquea el envío o la aplicación.

El cuerpo JSON UTF-8 tiene `version: 1`, `batch_id` UUID, `stream_id` UUID estable por flujo autorizado, `base_sequence` (último cursor confirmado, 0 al iniciar) y `records` (de 1 a 32 registros). El lote contiene las posiciones contiguas desde `base_sequence + 1`, en el orden del arreglo. Su cursor final es `base_sequence + records.length`. Estos enteros admiten hasta 9 007 199 254 740 991 sin desbordar la suma. El cursor se vincula al emisor autenticado, al destino y al flujo. Un cambio de arranque de la placa no cambia el flujo de Android.

Cada registro lleva un `event_id` UUID estable e inmutable. Un registro de entidad lleva además `entity_type`, `entity_id` UUID, `revision` entera positiva y `operation` (`upsert` o `delete`). `upsert` contiene `value`, y `delete` prescinde de ese campo. Los eventos de placa y brechas conservan su procedencia al replicarse. Los esquemas de contenido por tipo deben acordarse antes de admitir ese tipo.

- Android conserva un único lote en vuelo por flujo y lo reintenta con el mismo identificador y contenido hasta confirmar. Si no hay red, se pierde la respuesta o Windows está detenido, Android conserva lote y cursor y reintenta automáticamente al recuperar el enlace autenticado. El historial local y la autonomía de la placa continúan.
- Windows valida identidad, esquema, límites y posición antes de aplicar. Para un lote nuevo exige que `base_sequence` coincida con el cursor durable. Aplica los registros, deduplica por `event_id` dentro del flujo y guarda cursor y datos del último lote confirmado en una sola transacción Room. Un ID reutilizado con contenido distinto recibe 409 `ID_CONFLICT`; una base adelantada u obsoleta fuera del reintento del último lote recibe 409 `STALE_SEQUENCE`. Un lote rechazado o una escritura fallida no aplica efectos parciales.
- El 200 contiene `version: 1`, `batch_id`, `stream_id` y `confirmed_sequence`. Windows lo emite tras la escritura durable y lo devuelve otra vez ante una repetición exacta del último lote confirmado, incluso tras reiniciar. Android avanza y libera el lote en una única transacción solo si la respuesta autenticada coincide con su flujo, su lote pendiente y su cursor final exacto.

## Revisiones y marcas de borrado

El centro vigente autoriza cambios de notas, recordatorios y configuración, y asigna una revisión creciente por entidad. Se usa esa revisión para ordenar, incluida la versión de configuración, sin arbitrar mediante relojes de pared. Un acompañante sin red solo guarda borradores locales. Quedan fuera del flujo hasta que el centro valide el cambio como operación nueva.

Un borrado es un cambio confirmado con el mismo tipo e ID de entidad y una revisión posterior. Cada réplica lo guarda como marca durable y elimina el contenido visible. Repeticiones y versiones anteriores no restauran la entidad; una revisión igual con contenido incompatible se rechaza. En esta propuesta un ID borrado no se reutiliza: crear otro registro exige un ID nuevo. Se conserva la marca mientras no se acuerde una política verificable de eliminación.

## Ejemplos JSON

| Ejemplo | Resultado |
|---|---|
| [Página regular](examples/sync-events-page.json) | Para un cursor en 5 del mismo arranque, entrega 6 y 7 y avanza a 7 |
| [Página con brecha](examples/sync-events-gap.json) | Para un cursor en 5, faltan 6–9 y se avanza a 10 dejando constancia |
| [Página inválida](examples/sync-invalid-events-boot.json) | Para un cursor en 5 del arranque de la página regular, el cursor devuelto pertenece a otro arranque |
| [Lote de réplica](examples/sync-replica-batch.json) | Crea una nota sintética y replica su borrado |
| [Confirmación](examples/sync-replica-ack.json) | Windows confirma las dos posiciones tras la transacción |
| [Confirmación inválida](examples/sync-invalid-replica-ack.json) | El cursor excede el final del lote y Android conserva el pendiente |

## Preguntas abiertas

1. ¿Qué mensajes y canal autenticado del alta intercambian las identidades de las apps, cómo demuestra Android posesión de su identidad ante Windows y cómo se propaga una revocación o se rota una clave? Hasta acordarlo, la réplica permanece deshabilitada.
2. ¿Cómo se descubre el receptor de Windows y qué límites de bytes, esquemas por tipo y cadencia de reintento se aprueban? Hasta fijarlos, solo se intercambian datos sintéticos en pruebas.
3. ¿`/v1/events` sustituye la ruta de eventos de T04 o convive durante una transición? Este documento usa la ruta de T05 y mantiene las muestras en su flujo independiente.
4. ¿Cómo se acredita el centro y la continuidad de revisiones tras relevo, y cuándo se puede purgar una marca o iniciar un flujo nuevo tras pérdida de datos? Mientras tanto, se conservan las marcas y se bloquean cambios compartidos con autoridad incierta.
