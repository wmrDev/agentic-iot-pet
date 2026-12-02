# Contrato de estudio, configuración y eventos

T04 (#8) amplía la API de T03 (#6) con órdenes de estudio, configuración y aviso. Usa HTTPS, autenticación, permiso, época, secuencia, idempotencia y los límites de [v1](PROTOCOLO_INICIAL.md). D14 y D17–D20 fijan la interacción del toque, la correlación y la caducidad.

## Órdenes en `POST /v1/commands`

Los campos comunes son `version`, `request_id`, `client_id`, `boot_id`, `lease_epoch`, `sequence`, `action` y params. Todas las órdenes requieren un permiso de control vigente.

| Acción | Parámetros | Toque físico | Efecto |
|---|---|---|---|
| `study.start` | `duration_ms`, entero de 60 000 a 7 200 000 | No | Inicia una sesión si no hay otra en curso o en pausa |
| `study.pause` | Objeto vacío | No | Pausa la sesión en curso |
| `study.resume` | Objeto vacío | No | Reanuda la sesión en pausa |
| `study.finish` | Objeto vacío | No | Cierra la sesión en curso o en pausa |
| `config.set` | Al menos uno de `sound_threshold`, `sound_hysteresis`, `study_default_ms`, `volume_pct` o `muted` | Sí, si incluye umbral o histéresis | Persiste y aplica la configuración completa |
| `alert.set` | mode, `manual` o `auto` | Sí | Cambia el modo de aviso hasta otro cambio o reinicio |

En `config.set`, `sound_threshold` es un número en (0, 1], `sound_hysteresis` es un número sin signo negativo y menor que el umbral, `study_default_ms` es un entero de 60 000 a 7 200 000, `volume_pct` es un entero de 0 a 100 y `muted` es un booleano. Todos los números deben ser finitos. Los campos enteros usan la representación decimal de v1. Solo umbral e histéresis admiten fracción o exponente.

Se valida la configuración resultante completa, incluidos los campos conservados y la representación en la placa. Si el resultado no cumple `sound_threshold` − `sound_hysteresis` > 0, si hay claves desconocidas o repetidas, o si `params` está vacío, se devuelve `INVALID_MESSAGE` sin guardar cambios. Si la orden mezcla campos con y sin toque, todos esperan el toque. Mientras una configuración protegida está pendiente se rechazan otras configuraciones. Durante un alta o revocación que espera toque, la placa también rechaza `config.set` para que el guardado no demore la captura física.

Ejemplos [inicio](examples/study-start.json), [configuración](examples/config-set.json) y [aviso](examples/alert-set.json).

## Respuestas de las órdenes nuevas

| HTTP | status | Campos |
|---|---|---|
| 200 | `applied` | `state` con el resultado, `code` y `confirmation` en `null` |
| 202 | `pending_confirmation` | `state` previo al efecto, `code` en `null` y objeto `confirmation` |
| 4xx/5xx | `rejected` | `state` y `confirmation` en `null`, `code` estable |

Los rechazos de autenticación y los errores tempranos que impiden identificar la orden conservan la forma v1. Esos rechazos tempranos, como una acción desconocida o un error léxico, no incluyen `confirmation`. Si el cuerpo se rechaza antes de leer un UUID válido, `request_id` es null. Si se leyó un UUID válido, la respuesta lo correlaciona aunque el resto de la orden sea inválido.

El objeto `confirmation` de la respuesta 202 tiene esta forma:

```json
{
  "id": 12,
  "request_id": "11111111-1111-4111-8111-000000000002",
  "lease_epoch": 3,
  "expires_in_ms": 15000
}
```

La placa asocia el `operation_id` interno con el `request_id` de la orden y devuelve el UUID. Un reintento idempotente autorizado conserva la respuesta original, incluido un eventual 202. GET /v1/`state` muestra la confirmación más reciente y su resultado hasta que se reserva otra. La app debe seguir el `request_id` y mostrar el cambio como aplicado solo al observar ese resultado. Los reintentos de otra época siguen la precedencia de `DeviceAuthority` de Kotlin.

### Confirmación física

- Hay una sola reserva física a la vez, compartida con alta y revocación de clientes. Otra orden que la necesite recibe CONFIRMATION_BUSY. El LED parpadea mientras la placa espera el toque de estudio o configuración.
- La ventana de toque dura 15 000 ms. El toque debe empezar después de la solicitud y soltarse antes del límite. La liberación dentro de la ventana cuenta aunque la clasificación del gesto llegue después, siempre que el permiso siga vigente al procesar el gesto.
- Al vencer, liberar o perder el permiso, se cancela la orden que aún espera toque. Un toque que comenzó con esa reserva le sigue perteneciendo aunque se informe después de cancelar o de abrir otra reserva. Mientras se espera confirmación, el toque no inicia, pausa ni termina estudio ni solicita voz.
- La configuración confirmada se guarda completa en segundo plano. Tras aceptar el toque, el estado sigue pendiente con `expires_in_ms` en cero mientras termina la escritura. Si falla el guardado, el resultado es `cancelled` y la configuración activa se conserva. Una configuración sin toque devuelve `STORAGE_FAILED` si falla el guardado.
- Con estudio en pausa y sin confirmación pendiente, un toque breve cierra la sesión como `study.finish`, con sonido, evento y borrado de la marca. Con estudio en curso, ese toque no cambia la fase.

### Códigos de error añadidos

| HTTP | `code` | Significado |
|---|---|---|
| 409 | `WRONG_PHASE` | La orden de estudio no corresponde a la fase actual |
| 409 | `CONFIRMATION_BUSY` | La ranura física está ocupada o una configuración protegida está pendiente |

Los errores de forma o rango conservan INVALID_MESSAGE. `STORAGE_FAILED` (500) también cubre un guardado de configuración que falla antes de responder.

## Estado en `GET /v1/state`

A los campos de v1 se suman estos campos en el estado de la API, incluidos los ACK que contienen un estado.

```json
{
  "study": {
    "session_id": 4,
    "phase": "running",
    "elapsed_ms": 125000,
    "target_ms": 1500000
  },
  "alert_mode": "auto",
  "sound_threshold": 0.5,
  "sound_level": 0.021,
  "confirmation": null
}
```

- `phase` puede ser `idle`, `running`, `paused`, `finished` o interrupted. Una marca activa recuperada tras un reinicio produce `interrupted` con identificador y tiempos en cero. El tiempo transcurrido solo usa el reloj monotónico de la placa. El identificador crece al iniciar sesiones en el mismo arranque y se combina con boot_id.
- `alert_mode` es `manual` o auto. El aviso `manual` enciende el LED y evita un segundo aviso por reacción acústica. El arranque comienza en auto.
- `sound_threshold` es el umbral activo. La placa lo guarda como `float` y lo emite con 9 cifras significativas (por ejemplo, 0.6 sale como 0.600000024), así que el cliente lo compara con tolerancia. `sound_level` es la última intensidad relativa a escala digital, entre 0 y 1, e inicia en cero. La placa no entrega audio ni mide dB SPL.
- `confirmation` es `null` antes de la primera reserva o tiene `id`, `request_id`, `lease_epoch`, `expires_in_ms` y state. `state` es `pending`, `applied` o cancelled. `expires_in_ms` vale cero tras resolver la confirmación.

## Eventos y muestras

`GET /v1/events` usa el cursor y formato de [Sincronización](SINCRONIZACION.md). Requiere autenticación sin permiso de control y sirve hasta 32 eventos por página de un búfer de 64. El arranque y la secuencia identifican cada evento, y el cursor anuncia la brecha si alguna entrada fue sobrescrita.

Cada evento tiene `sequence`, `uptime_ms`, `kind` y `value`, igual que en [Sincronización](SINCRONIZACION.md). Se conservan `touch`, `sound_reaction`, `study_changed` y confirmation. `study_changed` lleva la fase (0 `idle`, 1 `running`, 2 `paused`, 3 `finished`, 4 `interrupted`). `confirmation` registra el identificador interno al aplicar o cancelar la reserva. Los cambios de estado por órdenes y por acciones locales alimentan el mismo búfer.

- `config_changed` identifica los campos de la configuración aplicada mediante la máscara 1 (umbral), 2 (histéresis), 4 (duración predeterminada), 8 (volumen) y 16 (silencio).
- `alert_changed` lleva 0 para `auto` y 1 para manual.

### Propuesta pendiente para las muestras históricas

La placa mantiene localmente las últimas 600 muestras a 1 Hz. Cada muestra guarda `seq`, `uptime_ms`, `sound_level` y `study_phase`. La ruta de consulta propuesta es `GET /v1/telemetry/samples?after=<seq>&limit=<n>`, autenticada, con límite de 1 a 50. La página incluiría `version`, `boot_id`, `first_seq`, `next_seq`, `dropped`, `gap` e `items`. El consumidor reiniciaría el cursor al cambiar el arranque y deduplicaría por `boot_id` y `seq`. Se rechazarían cursores posteriores a la última secuencia emitida. El endpoint de eventos publicado es `GET /v1/events`.
