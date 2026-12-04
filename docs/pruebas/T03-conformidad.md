# T03 · Conformidad HTTPS v1 en banco

**Estado contra placa: NO EJECUTADO.** Los mismos casos se ejecutan en `:simulator:test` con un servidor HTTPS en proceso sobre loopback. [Contrato v1](../../contracts/PROTOCOLO_INICIAL.md) · [Emparejamiento](../../contracts/EMPAREJAMIENTO.md) · [Issue #6](https://github.com/wmrDev/agentic-iot-pet/issues/6)

1. Usa una placa de pruebas en una red local aislada, con firmware que implemente el contrato v1. Prepara un cliente autorizado dedicado, otro ya revocado en esa placa y una credencial emitida para otro destino que jamás se registró en esta placa. Conserva esas credenciales fuera de Git. Detén cualquier app que haga peticiones a la placa durante la prueba.
Con una placa **sin clientes registrados**, la herramienta de banco prepara el paso 2 completo:

- Configura el Wi-Fi desde la app de Windows («Alta por USB» → «Configurar Wi-Fi») y ciérrala para liberar el puerto.
- Inicia la placa en modo de aprovisionamiento (sosteniendo el sensor) y ejecuta `.\gradlew.bat :shared:benchPair --console=plain`.
- Toca el sensor cuando lo pida (dos veces). La tarea empareja un cliente de PC, crea y revoca un segundo y escribe `conformance.properties` sin mostrar credenciales.
- Al final abre un QR de un solo uso para emparejar un Android (60 s y un tercer toque), porque el USB ya no emite ofertas.

Si un toque se pierde, repite la tarea: conserva lo ya guardado. Si borras la placa, borra también el archivo. Probada solo contra la placa simulada (`pet.bench.BenchPairingTest`).

Para prepararlo a mano:

2. Obtén la huella SPKI SHA-256 por el canal de emparejamiento de confianza. Crea `simulator/local-data/conformance.properties`, ignorado por Git. Cada clave va en una línea `clave=valor`, sin comillas:

   | Clave | Valor local |
   | --- | --- |
   | `url` | Origen HTTPS de la placa con puerto si corresponde, sin ruta (salvo `/`), usuario, consulta ni fragmento |
   | `spki` | Huella SHA-256 del SPKI en 64 hexadecimales minúsculos |
   | `clientId` | UUID canónico en minúsculas del cliente autorizado |
   | `credential` | Credencial vigente del cliente autorizado |
   | `foreignCredential` | Credencial de otro destino, desconocida para esta placa |
   | `revokedCredential` | Credencial de un cliente que esta placa ya revocó |

3. Reinicia la placa antes de ejecutar cada intento. Esto deja libre el permiso anterior y permite empezar las secuencias desde 1. Espera a que el HTTPS local esté disponible. En la raíz del repositorio, ejecuta `.\gradlew.bat :simulator:conformance --console=plain`.
4. Cuando aparezca `Power-cycle the bench target now`, corta y restablece la alimentación. La tarea espera un `boot_id` distinto durante un máximo de 120 segundos. Conserva el aprovisionamiento y la identidad TLS, y comprueba que el origen HTTPS vuelva a estar disponible en la misma URL. Si la tarea falla con un permiso aún activo, deja que expire o reinicia la placa de pruebas antes de repetir.
5. Registra la revisión del firmware, el entorno y los casos observados con la [plantilla](PLANTILLA_RESULTADO.md). Incluye solo los mensajes de caso y el resultado, sin copiar el archivo local.

| Caso | Resultado esperado |
| --- | --- |
| `evictedRetryIsStale` | Tras 64 renovaciones nuevas, el reintento exacto devuelve [`409 STALE_SEQUENCE`](../../contracts/examples/reply-stale-sequence.json) y la expresión sigue en `idle`. |
| `foreignAndRevokedCredentialsGetUniform401` | Credencial ausente, ajena al destino y revocada devuelven el mismo [`401 UNAUTHENTICATED`](../../contracts/examples/reply-unauthenticated.json) en consulta y reintento. Una orden con JSON inválido y credencial ajena al destino recibe el mismo 401, sin estado ni eco del ID. |
| `oldEpochIsRejected` | Tras liberar y adquirir otra vez en el mismo arranque, una orden con ID y secuencia nuevos y la época anterior devuelve [`409 STALE_EPOCH`](../../contracts/examples/reply-stale-epoch.json). |
| `clientMismatchIsForbidden` | Una orden con el `client_id` de otro cliente devuelve `403 CLIENT_MISMATCH`, la expresión sigue en `idle` y la misma secuencia se aplica después con otro ID. |
| `malformedBodiesAreRejectedWithoutEffect` | Clave duplicada, propiedad desconocida y `sequence` como texto devuelven `400 INVALID_MESSAGE` (`request_id` propio o `null`, D17); la expresión no cambia y la secuencia sigue libre. |
| `oversizedAndForeignMediaAreRejectedWithoutEffect` | Un cuerpo de 1 025 bytes devuelve `413 MESSAGE_TOO_LARGE` y uno con `Content-Type: text/plain` devuelve `415 UNSUPPORTED_MEDIA_TYPE`; sin efecto y sin consumir la secuencia. |
| `reusedIdWithOtherBodyConflicts` | Repetir un `request_id` retenido con otros parámetros devuelve `409 ID_CONFLICT` y no aplica la expresión nueva. |
| `ownershipAndExpiryAreEnforced` | Tras liberar, una orden de la época vigente devuelve `403 NOT_OWNER`; tras dejar vencer el permiso (6,1 s sin renovar), `409 LEASE_EXPIRED`. Ninguna cambia la expresión. |
| `exactRetryReturnsTheOriginalAck` | El reintento exacto dentro del mismo permiso devuelve el mismo ACK, idéntico byte a byte en JSON, y la secuencia siguiente se aplica. |
| `retainedRetryFromOldEpochIsStaleEpoch` | El reintento exacto de una orden retenida de una época anterior devuelve `409 STALE_EPOCH` (D18) y no cambia la expresión. |
| `restartInvalidatesLeaseAndPendingOperations` | El arranque nuevo parte sin permiso ni expresión temporal. Tras adquirir otra vez, la orden antigua retenida y la que quedó sin enviar devuelven [`409 STALE_BOOT`](../../contracts/examples/reply-stale-boot.json). Se ejecuta al final, porque pide el corte de alimentación. |

Los once casos cubren la tabla de E08 de [FICHAS.md](eva02/FICHAS.md) salvo la identidad cambiada en cada Android, que se prueba desde la app. Contra el simulador corren con `.\gradlew.bat :simulator:test`, uno por uno y además seguidos en el orden de banco (`benchOrderRunsOnOneTarget`). Liberar el permiso no borra la expresión: los casos que exigen `idle` esperan primero a que venza la anterior.

La identidad se verifica por SPKI según D12. La prueba usa credenciales de banco y envía órdenes reales de expresión y control al destino indicado. Una credencial registrada en la placa con un `client_id` distinto en el cuerpo corresponde a `403 CLIENT_MISMATCH` en el contrato v1.
