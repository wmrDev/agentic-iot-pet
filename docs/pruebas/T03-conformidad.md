# T03 · Conformidad HTTPS v1 en banco

**Estado contra placa: NO EJECUTADO.** Los mismos casos se ejecutan en `:simulator:test` con un servidor HTTPS en proceso sobre loopback. [Contrato v1](../../contracts/PROTOCOLO_INICIAL.md) · [Emparejamiento](../../contracts/EMPAREJAMIENTO.md) · [Issue #6](https://github.com/wmrDev/agentic-iot-pet/issues/6)

1. Usa una placa de pruebas en una red local aislada, con firmware que implemente el contrato v1. Prepara un cliente autorizado dedicado, otro ya revocado en esa placa y una credencial emitida para otro destino que jamás se registró en esta placa. Conserva esas credenciales fuera de Git. Detén cualquier app que haga peticiones a la placa durante la prueba.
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
| `restartInvalidatesLeaseAndPendingOperations` | El arranque nuevo parte sin permiso ni expresión temporal. Tras adquirir otra vez, la orden antigua retenida y la que quedó sin enviar devuelven [`409 STALE_BOOT`](../../contracts/examples/reply-stale-boot.json). |

La identidad se verifica por SPKI según D12. La prueba usa credenciales de banco y envía órdenes reales de expresión y control al destino indicado. Una credencial registrada en la placa con un `client_id` distinto en el cuerpo corresponde a `403 CLIENT_MISMATCH` en el contrato v1.
