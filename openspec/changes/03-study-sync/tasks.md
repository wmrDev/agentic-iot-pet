# Tasks

## 1. T04 Mascota autónoma, temporizador, gestos y sonidos
- [x] 1.1 Revisar contrato, dependencias y alcance del issue [#8](https://github.com/WaltherMoraRivera/agentic-iot-pet/issues/8).
- [ ] 1.2 Implementar o documentar el resultado solicitado y sus pruebas pertinentes.
  - 2026-12-01: El frente firmware integra las órdenes HTTPS, el estado ampliado, la confirmación TTP223 y los eventos de estudio y configuración. [Evidencia y pendientes](../../../docs/pruebas/resultados/2026-12-01-fw-estudio.md). La integración con el cliente y el banco siguen abiertos.
  - 2026-11-30: D14 implementada en el firmware local. El toque breve en pausa comparte los efectos del fin por temporizador, una tarea de menor prioridad guarda la última marca solicitada y un gesto que cruza el vencimiento de la confirmación se descarta. [Resultados de D14](../../../docs/pruebas/resultados/2026-11-30-t04-d14.md) y [procedimiento de banco](../../../docs/pruebas/T04_PLACA.md#d14--cierre-escritura-de-la-marca-y-vencimiento). La casilla general de T04 queda abierta por la integración y el banco.
  - Parcial: firmware local completo en `firmware/main/` (sesión, gestos, confirmación, modo de aviso, reacción acústica, telemetría, configuración en NVS, TTP223, INMP441, LED, MAX98357A con sonidos propios y ciclo principal) y 61 tests Unity en `firmware/test/`. Compila tras las correcciones de revisión del PR #36 (ver 1.4); no se ha ejecutado en la placa. Contrato propuesto en `contracts/ESTUDIO_Y_EVENTOS.md`. Faltan la API (T03), la parte Kotlin y las pruebas de `docs/pruebas/T04_PLACA.md`.
- [ ] 1.3 Verificar: Sesión continúa sin red; audio no genera bucle acústico; gestos y confirmaciones producen un solo efecto; montaje y consumo documentados.
- [ ] 1.4 Adjuntar evidencia y revisión cruzada antes de cerrar.
  - 2026-11-27: PR #36 unido con revisión de código de agente (D10). Producto y tests compilan en Windows (`b503c73` y `8f0c83a`); los 61 tests y `T04_PLACA.md` quedan pendientes de ejecutar en la placa.
  - 2026-11-28: D14 fija tres cambios para T04: un toque breve en pausa termina la sesión con sus efectos de cierre, la marca de sesión se guarda fuera del ciclo de 10 ms y se ignora un toque soltado después de que vence la confirmación. Falta implementarlos con tests Unity y medirlos en la placa.
  - 2026-11-30: seguimiento de la [revisión D10 del PR #65](https://github.com/wmrDev/agentic-iot-pet/pull/65). La evidencia de robustez del escritor se registra en [resultados de D14](../../../docs/pruebas/resultados/2026-11-30-t04-d14.md). Queda pendiente medir la pila de `pet_marker` y verificar D14 en la placa.

## 2. T05 Historial, acceso local y sincronización incremental
- [x] 2.1 Revisar contrato, dependencias y alcance del issue [#9](https://github.com/WaltherMoraRivera/agentic-iot-pet/issues/9).
- [ ] 2.2 Implementar o documentar el resultado solicitado y sus pruebas pertinentes.
  - 2026-12-01: Parcial (C3-B). Firmware y simulador sirven `GET /v1/events` y el cliente fijado guarda página, brecha y cursor en Room. D13 conserva lote, confirmación y borrados en las pruebas sintéticas. La réplica real sigue deshabilitada hasta aprobar el alta de identidades y los esquemas. [Registro y procedimiento de banco](../../../docs/pruebas/resultados/2026-11-30-sync-impl.md).
  - 2026-11-30: Parcial (paso 1). El [contrato propuesto](../../../contracts/SINCRONIZACION.md), sus ejemplos JSON y los escenarios de este cambio especifican los cursores, las marcas de borrado y la réplica hacia Windows emparejado (D13, #28). Pendientes la aprobación de las preguntas abiertas, la implementación y las pruebas de integración.
  - 2026-11-29: Parcial (paso 4, acceso local). `pet/auth/LocalLogin.kt` implementa el alta del usuario local, el verificador PBKDF2-HMAC-SHA256 con sal aleatoria y 600 000 iteraciones, la comparación en tiempo constante, el bloqueo de 30 s tras 5 fallos y el cierre de sesión. Hay almacenamiento privado en Android y en Windows, y la UI oculta los controles sin sesión. Tiene 17 tests y la evidencia está en [2026-11-29-T05-login-local.md](../../../docs/pruebas/resultados/2026-11-29-T05-login-local.md). Faltan Room, el historial, la sincronización, el cifrado con Keystore o el almacenamiento protegido de Windows y medir el costo en los teléfonos. D16 sube minSdk a 26.
- [ ] 2.3 Verificar: Room persiste en ambas plataformas; páginas repetidas no duplican; borrados no reaparecen; al menos 300 muestras tras corte de cinco minutos.
  - 2026-12-01: Parcial (pasos 2 y 3, frente C2-B). `pet.history` incorpora almacenamiento local Room para sesiones, eventos, brechas, arranques, cursores y marcas de borrado de notas. La página, la brecha y el cursor comparten una transacción. [Registro de pruebas](../../../docs/pruebas/resultados/2026-11-30-t05-room.md). Quedan pendientes la conexión con el cliente HTTPS y la interfaz, la réplica autenticada y la prueba de cinco minutos con la placa.
- [ ] 2.4 Adjuntar evidencia y revisión cruzada antes de cerrar.

## 3. V02 Implementar interfaz compartida y estados de error
- [ ] 3.1 Revisar contrato, dependencias y alcance del issue [#10](https://github.com/WaltherMoraRivera/agentic-iot-pet/issues/10).
- [ ] 3.2 Implementar o documentar el resultado solicitado y sus pruebas pertinentes.
  - Avance (rama `ui-ux-eva2`): correcciones de UI y auditoría de UX/accesibilidad sin placa en [EVA2-ui-ux.md](../../../docs/entrega/EVA2-ui-ux.md). Panel con datos reales y TalkBack: NO PROBADO.
- [ ] 3.3 Verificar: Implementar componentes Compose sobre contratos reales de T04/T05/T07, entregándolos por función; mostrar loading, error, sin IA y confirmación sin simular éxito.
- [ ] 3.4 Adjuntar evidencia y revisión cruzada antes de cerrar.

## 4. T06 Descubrimiento y relevo Android/Windows
- [ ] 4.1 Revisar contrato, dependencias y alcance del issue [#11](https://github.com/WaltherMoraRivera/agentic-iot-pet/issues/11).
- [ ] 4.2 Implementar o documentar el resultado solicitado y sus pruebas pertinentes.
  - [x] C3-C: recuperar el enlace HTTPS con huella fijada, dirección manual verificada y estado visible en Android y Windows. El [registro de reconexión](../../../docs/pruebas/resultados/2026-11-30-reconexion.md) cubre el tramo de #11 y #28. El banco, el descubrimiento y el relevo siguen pendientes.
- [ ] 4.3 Verificar: Windows toma control autorizado y Android lo recupera tras suspensión/corte; nunca dos centros; salida abrupta marca contabilidad incierta.
- [ ] 4.4 Adjuntar evidencia y revisión cruzada antes de cerrar.

