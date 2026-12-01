# Tasks

## 1. T01 Contrato y autoridad simulada de control
- [x] 1.1 Revisar contrato, dependencias y alcance del issue [#4](https://github.com/wmrDev/agentic-iot-pet/issues/4).
- [x] 1.2 Implementar o documentar el resultado solicitado y sus pruebas pertinentes.
- [x] 1.3 Verificar un solo propietario, expiración a 6000 ms, reintentos sin duplicar efectos y ejemplos válidos e inválidos.
- [x] 1.4 Adjuntar evidencia y revisión cruzada antes de cerrar.
  - [Casos de prueba](../../../docs/pruebas/T01-contrato.md) y [resultado local](../../../docs/pruebas/resultados/2026-11-26-T01-contrato.md). Revisión de código de agente en el PR #33 (D10); 21 casos con 0 fallos en `8267a0b` y CI verde. La semántica de duplicados de un rechazo queda en #37.

## 2. T02 Identidad, emparejamiento USB y credenciales
- [ ] 2.1 Revisar contrato, dependencias y alcance del issue [#5](https://github.com/WaltherMoraRivera/agentic-iot-pet/issues/5).
- [ ] 2.2 Implementar o documentar el resultado solicitado y sus pruebas pertinentes.
  - [Contrato de emparejamiento](../../../contracts/EMPAREJAMIENTO.md) aprobado el 27-11-2026 (D12): flujo USB y oferta, `POST /v1/pair`, revocación y errores; responde las 10 preguntas de los casos. Paso 1 de T02 hecho; sin implementación.
  - Paso 2 (28-11-2026): [`PairingTest`](../../../apps/shared/src/commonTest/kotlin/pet/pairing/PairingTest.kt) con los 23 casos compartidos y esqueleto de API sin lógica; los 23 fallan con `NotImplementedError` y los 21 de T01 pasan; revisión D10 aplicada en `f880c86` y reglas de D15 en `ed5393a` ([resultado en rojo](../../../docs/pruebas/resultados/2026-11-28-T02-tests-rojo.md)).
  - Paso 3 (28-11-2026): `PairingDevice` y `PairingClient` implementados en el código compartido, con SHA-256 en Kotlin común. Los 23 casos de T02, los 21 de T01 y 2 de SHA-256 pasan en `e84616f`. Tras la revisión D10 del PR #59, en `9a2a134`, pasan 47 (un caso nuevo de 200 perdido). Tras la segunda revisión, en `67ffd72`, `PairingTest` tiene 29 casos y la suite completa 69, y el comando del CI termina bien ([resultado en verde](../../../docs/pruebas/resultados/2026-11-29-T02-tests-verde.md)). Se corrigió el reloj del segundo caso de T02-10 sin cambiar aserciones. Falta el paso 4 (`AndroidSecretStore`, `WindowsSecretStore` y TLS de plataforma).
  - Paso 4 (30-11-2026): almacenes Android (Keystore) y Windows (DPAPI) conectados al login local. T02-22 cubre los dos alias y la detección de corrupción en Windows. Quedan pendientes la prueba manual de Android, el transporte TLS de plataforma y la validación con placa. [Evidencia](../../../docs/pruebas/resultados/2026-11-30-t02-stores.md)
  - Corrección D10 ([PR #63](https://github.com/wmrDev/agentic-iot-pet/pull/63)): migración del verificador de T05 y estado de recuperación de cuenta. La detección de alteraciones se verifica automáticamente en Windows. La ejecución en Android y placa queda pendiente.
  - Segunda revisión D10 (PR #63): limpieza del temporal huérfano de un primer registro. La regresión de escritorio y la regla compartida se verifican en Windows/JVM. [Evidencia y prueba manual pendiente](../../../docs/pruebas/resultados/2026-11-30-t02-stores.md#segunda-revisión-d10--temporal-huérfano)
  - C2-A ([PR #66](https://github.com/wmrDev/agentic-iot-pet/pull/66)): oferta USB/HTTPS, alta, consulta y revocación, con confirmación TTP223 integrada tras #65. La corrección D10 vacía el registro de clientes si falta la identidad TLS al arrancar. Quedan pendientes el banco con placa y el gesto de restablecimiento de H01. [Pruebas y pendientes de banco](../../../docs/pruebas/resultados/2026-11-30-fw-emparejamiento.md#revisión-d10-del-pr-66)
- [ ] 2.3 Verificar: Primera app autorizada con identidad verificada; QR vencido/reutilizado y cliente revocado rechazados; no se desactiva TLS.
- [ ] 2.4 Adjuntar evidencia y revisión cruzada antes de cerrar.
  - [Casos preparados sin placa](../../../docs/pruebas/T02-casos.md): 31 casos planificados (23 compartidos, 1 manual en Android, 3 de simulador y 4 de placa) y preguntas abiertas del contrato. Sin implementación ni resultados.

## 3. T03 Expresión confirmada de extremo a extremo por HTTPS
- [ ] 3.1 Revisar contrato, dependencias y alcance del issue [#6](https://github.com/WaltherMoraRivera/agentic-iot-pet/issues/6).
- [ ] 3.2 Implementar o documentar el resultado solicitado y sus pruebas pertinentes.
  - Avance parcial de los pasos 1 y 2 del plan en el [PR #64](https://github.com/wmrDev/agentic-iot-pet/pull/64): cliente y simulador HTTPS con huella fijada, reintento exacto, secuencia persistente y recuperación de resultados inciertos. [Registro de verificación](../../../docs/pruebas/resultados/2026-11-30-t03-client-sim.md).
  - Avance parcial del paso 5: casos de expulsión del caché, autenticación, cambio de época y reinicio por HTTPS en CI y tarea `:simulator:conformance` para el banco. [Procedimiento](../../../docs/pruebas/T03-conformidad.md) y [registro](../../../docs/pruebas/resultados/2026-11-30-sim-conformance.md). Pendiente ejecutar contra la placa.
  - Corrección D10 ([PR #67](https://github.com/wmrDev/agentic-iot-pet/pull/67)): ejemplos fijos de los rechazos, 401 uniforme también ante JSON inválido con credencial desconocida y caso de época anterior con ID y secuencia nuevos.
  - C3-A [#6](https://github.com/wmrDev/agentic-iot-pet/issues/6): autoridad v1 y órdenes de expresión en el firmware HTTPS, con cola para la SH1106. El registro incluye Unity en QEMU y el procedimiento pendiente de conformidad y verificación visual en placa. [Evidencia y procedimiento de banco](../../../docs/pruebas/resultados/2026-11-30-fw-ordenes.md).
  - Revisión D10 ([PR #70](https://github.com/wmrDev/agentic-iot-pet/pull/70)): eco del UUID válido en rechazos, cobertura del 401 uniforme en renovación y liberación y procedimiento de medición de pila OLED. [Evidencia de la revisión](../../../docs/pruebas/resultados/2026-11-30-fw-ordenes.md#revisión-d10-del-pr-70).
- [ ] 3.3 Verificar: Android y Windows solicitan expresión y ven el estado confirmado; repetir en placa real, sin presentar simulación como hardware.
- [ ] 3.4 Adjuntar evidencia y revisión cruzada antes de cerrar.

## 4. H01 Recepción, pinout y pruebas individuales de componentes
- [ ] 4.1 Revisar contrato, dependencias y alcance del issue [#7](https://github.com/WaltherMoraRivera/agentic-iot-pet/issues/7).
- [ ] 4.2 Implementar o documentar el resultado solicitado y sus pruebas pertinentes.
- [ ] 4.3 Verificar: Registrar lote, memoria, OLED/controlador, pines, TTP223, INMP441, LED y amplificador; medir continuidad y alimentación antes del montaje completo.
- [ ] 4.4 Adjuntar evidencia y revisión cruzada antes de cerrar.
  - Avance 2026-11-25 (parcial): mediciones eléctricas preliminares de TTP223 y LED; placa identificada. Pendiente: confirmar pines, continuidad, prueba por GPIO, OLED, INMP441, amplificador y revisión. [Evidencia](../../../docs/pruebas/resultados/2026-11-25-H01-preliminar.md).
  - Avance 2026-11-28 (junta): placa sola estable con firmware; la flash estaba en blanco, la explicación con más evidencia de las caídas USB del 25-11 (hipótesis respaldada) ([paso 1](../../../docs/pruebas/resultados/2026-11-28-T00-prueba-usb.md)). Pasaron en hardware el TTP223 y el LED en GPIO4 y GPIO5 ([2.1](../../../docs/pruebas/resultados/2026-11-28-H01-ttp223-led.md)) y la OLED SH1106 en 0x3C, con GPIO8 y GPIO9 a 100 y 400 kHz ([2.2](../../../docs/pruebas/resultados/2026-11-28-H01-oled.md)). El INMP441 falló: todas las muestras llegaron en cero y en su pin SCK se midieron 0 V; diagnóstico en curso ([2.3](../../../docs/pruebas/resultados/2026-11-28-H01-inmp441.md)). Pendientes: 2.3, MAX98357A (2.4), aprobación del pinout y revisión.

