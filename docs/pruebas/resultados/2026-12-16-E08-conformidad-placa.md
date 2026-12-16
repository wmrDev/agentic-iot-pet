# Registro de prueba

- ID de prueba / tarea: E08 · Rechazos sin efecto ([ficha](../eva02/FICHAS.md)) y tramo de E07 (orden `expression.set` con ACK), ejecutados con el cliente de PC. Batería [T03](../T03-conformidad.md) contra la placa real. #19.
- Fecha, hora y responsable: 16-12-2026, 19:41–19:44 (UTC−3), Walther (Claude lanzó la tarea; Walther hizo el corte de alimentación).
- Revisor: pendiente (integrante distinto de Walther).
- Commit o revisión exacta: batería de `main` `3426540` (`simulator/src/test/kotlin/pet/simulator/ContractV1Cases.kt`, `benchOrder`). Firmware: la misma imagen de [E12 del 16-12](2026-12-16-E12-banco-placa.md), SHA-256 `8d22b62c…6c4e27` (`2f08adc-dirty`).
- Entorno: físico, PC↔placa por HTTPS. Sin Android.
- Hardware, sistema operativo y versiones: ESP32-S3 SuperMini en 192.168.1.103 (router del 11-12), PC Windows 11 en la misma red, Gradle del repositorio.
- Condiciones iniciales, red, alimentación y permisos: clientes de banco dados de alta el 11-12 con `:shared:benchPair` (cliente de PC, credencial ajena y credencial a revocar). `simulator/local-data/conformance.properties` ignorado por Git; ninguna credencial ni huella se copia aquí. Ping 3/3 y puerto 443 abierto antes de empezar.
- Comando o procedimiento reproducible: `./gradlew :simulator:conformance`. En el último caso, desenchufar y volver a enchufar el USB-C de la placa cuando la tarea lo pide.
- Resultado esperado: los 11 casos pasan; la placa rechaza sin efecto y aplica una sola vez lo válido.
- Resultado observado: `BUILD SUCCESSFUL in 2m 49s`, 11 de 11 casos aprobados, en este orden:
  1. `evictedRetryIsStale`: `expression.set` aplicada (`happy`), vencida a `idle`, y su repetición tras llenar la caché de 64 entradas rechazada como `STALE_SEQUENCE` sin cambiar la expresión.
  2. `foreignAndRevokedCredentialsGetUniform401`: credencial ajena y revocada reciben el mismo 401.
  3. `oldEpochIsRejected`.
  4. `clientMismatchIsForbidden` (403).
  5. `malformedBodiesAreRejectedWithoutEffect` (400).
  6. `oversizedAndForeignMediaAreRejectedWithoutEffect` (413 y 415).
  7. `reusedIdWithOtherBodyConflicts` (409 `ID_CONFLICT`).
  8. `ownershipAndExpiryAreEnforced` (permiso ajeno y vencido).
  9. `exactRetryReturnsTheOriginalAck`: la repetición exacta devuelve el mismo ACK correlacionado.
  10. `retainedRetryFromOldEpochIsStaleEpoch`.
  11. `restartInvalidatesLeaseAndPendingOperations`: tras el corte de alimentación, nuevo `boot_id`; el permiso y lo pendiente quedan invalidados.
- Estado: PASÓ EN HARDWARE (PC↔placa).
- Evidencia: este registro. La salida de Gradle solo contiene los nombres de los casos y el resultado.
- Defecto asociado o ajuste acordado: ninguno.
- Qué no demuestra esta prueba: E08 desde los Android (la fila de la ficha pide ambos teléfonos), el corte del handshake con otra huella desde la app (cubierto en simulación, #64), ni que la cara cambiara en la OLED: nadie miró la pantalla durante el caso 1.
