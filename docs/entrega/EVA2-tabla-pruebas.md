# Tabla de pruebas para el informe EVA_02

Preparada por Maximiliano para [R02 #19](https://github.com/wmrDev/agentic-iot-pet/issues/19) según el reparto D21. Sirve para copiarla al informe. Revisión de referencia: `main` en `180ff5d` (04-12-2026). Solo cuenta evidencia que ya está en `main`; lo que está en un PR abierto se marca «en revisión».

## Cómo leerla

- **Nivel de evidencia:** el vocabulario de la [matriz de EVA2.md](EVA2.md#matriz-de-evidencia).
  - **CI/compilación:** se genera el artefacto.
  - **Test automático:** lógica o almacenamiento probados en el entorno indicado.
  - **Simulación:** HTTPS en loopback, navegador o QEMU.
  - **Banco:** placa real con sus periféricos, sin la app.
  - **Física, solo Android:** teléfono real sin la placa.
  - **Integrada:** Android real con la placa real.
  - **Documentación:** diseño o inspección de código.
- **Resultado:** los estados del [README](../../README.md#6-tabla-de-pruebas): PASÓ, FALLÓ o NO EJECUTADA. Una prueba solo «pasó» en el nivel indicado; no se extiende a otro nivel.
- **Ind.:** número del indicador de la rúbrica (29 indicadores) al que aporta.

**Al 04-12 no hay ninguna prueba integrada Android↔placa ejecutada.** La tabla lo muestra fila por fila para que el informe no lo esconda.

## Tabla

| Prueba | Ind. | Qué se verifica | Nivel de evidencia | Resultado | Registro | Pendiente |
|---|---|---|---|---|---|---|
| Compilación del proyecto | 3, 8 | Android, Windows, simulador y los tres proyectos de firmware compilan en CI y en Windows | CI/compilación | PASÓ | [CI #39](https://github.com/wmrDev/agentic-iot-pet/pull/39) · [compilación local](../pruebas/resultados/2026-11-27-compilacion-firmware-maximiliano.md) | — |
| Login local | 10, 11 | Registro con PBKDF2 y sal, acceso correcto, rechazo y bloqueo tras 5 fallos | Test automático (JVM) | PASÓ | [Login #58](../pruebas/resultados/2026-11-29-T05-login-local.md) | E02 en ambos Android: NO EJECUTADA |
| Secretos en el dispositivo | 10, 27 | Credencial y huella cifradas, sin respaldo Android | Test automático (DPAPI en Windows) · CI/compilación (Keystore en Android) | PASÓ en Windows; Android solo compila | [Almacenes #63](../pruebas/resultados/2026-11-30-t02-stores.md) | Keystore en teléfono real (E02/E08) |
| Identidad TLS fijada | 14, 26 | La app corta el handshake con otra huella antes de enviar HTTP | Simulación TLS | PASÓ | [Cliente #64](../pruebas/resultados/2026-11-30-t03-client-sim.md) · [conformidad #67](../pruebas/resultados/2026-11-30-sim-conformance.md) | E08 paso 2 en ambos Android: NO EJECUTADA |
| Emparejamiento | 10, 14 | Oferta de un uso, toque de 15 s, credencial por cliente y revocación | Test automático · simulación QEMU | PASÓ | [T02](../pruebas/resultados/2026-11-29-T02-tests-verde.md) · [firmware #66](../pruebas/resultados/2026-11-30-fw-emparejamiento.md) | Alta real con la placa: NO EJECUTADA |
| Alta por USB | 9, 10 | Wi-Fi y oferta por USB desde Windows; la contraseña no queda en registros | Test automático (puerto serie falso) | PASÓ | [Alta por USB #75](../pruebas/resultados/2026-12-01-usb-alta.md) | Con la placa: NO EJECUTADA |
| Rechazos sin efecto | 14, 16, 17 | 401 uniforme, 403, 409 (`STALE_*`, `ID_CONFLICT`, `LEASE_EXPIRED`), 400, 413 y 415 sin cambiar estado | Simulación HTTPS · simulación QEMU | PASÓ | [Conformidad #67](../pruebas/resultados/2026-11-30-sim-conformance.md) · [órdenes #70](../pruebas/resultados/2026-11-30-fw-ordenes.md) (93/93 en QEMU) | Batería contra la placa (E08): NO EJECUTADA; los casos que faltaban ya están en el simulador ([#82](https://github.com/wmrDev/agentic-iot-pet/pull/82)) |
| Orden con ACK | 16, 20, 21, 23, 24 | `expression.set` aplicada con respuesta `applied` correlacionada por `request_id` | Simulación HTTPS · simulación QEMU | PASÓ | [Órdenes #70](../pruebas/resultados/2026-11-30-fw-ordenes.md) | E07 con la placa: NO EJECUTADA |
| Umbral y aviso con toque | 16, 24 | `config.set` y `alert.set` esperan el toque (202), se aplican con él y se cancelan sin él | Simulación QEMU (105 pruebas Unity) · test automático (145 de escritorio y 19 del simulador) | PASÓ | [Firmware #77](../pruebas/resultados/2026-12-01-fw-estudio.md) · [panel #76](../pruebas/resultados/2026-12-01-app-panel.md) | E04–E06 con la placa: NO EJECUTADA |
| Lecturas e historial | 19, 21, 23 | Estado con `sound_level`, eventos por cursor con brecha visible e historial en Room | Test automático (JVM) · simulación QEMU | PASÓ | [Room #68](../pruebas/resultados/2026-11-30-t05-room.md) · [eventos #71](../pruebas/resultados/2026-11-30-sync-impl.md) | E03 con la placa: NO EJECUTADA |
| Reconexión | 18, 28 | Sondeo, reintentos y dirección alternativa con el pin guardado | Test automático · simulación TLS | PASÓ | [Reconexión #72](../pruebas/resultados/2026-11-30-reconexion.md) | E09 (corte de 5 min) en ambos Android: NO EJECUTADA |
| Autonomía de la placa | 24, 28 | Sesión, gestos, confirmación y marca de sesión sin red (T04 y D14) | Simulación QEMU | PASÓ | [T04/D14](../pruebas/resultados/2026-11-30-t04-d14.md) · [estudio #77](../pruebas/resultados/2026-12-01-fw-estudio.md) | [T04_PLACA](../pruebas/T04_PLACA.md) en la placa: NO EJECUTADA |
| Sincronización de la réplica | 22 | Cola durable y réplica local con confirmación | Documentación · test automático | PASÓ el protocolo sintético | [D13 #61](../pruebas/resultados/2026-11-30-d13-sync-spec.md) · [#71](../pruebas/resultados/2026-11-30-sync-impl.md) | Envío por red: recorte declarado en D19 |
| Instalación en dos Android | 8, 29 | Misma APK en INFINIX ZERO 30 (Android 14) y Galaxy S24 Ultra (Android 16) | Física, solo Android | PASÓ con la APK inicial | [E01 del 28-11](../pruebas/resultados/2026-11-28-EVA02-E01-infinix-galaxy.md) · [Galaxy](../pruebas/resultados/2026-11-26-E01-galaxy.md) | APK de entrega, API y ABI en ambos (el [Galaxy con una variante de `48662cb`](../pruebas/eva02/evidencia-sin-placa/verificacion.md) ya registra arm64-v8a) |
| Permiso de cámara y entrada inválida | 9 | Al denegar la cámara queda la entrada manual, y un texto inválido se rechaza | Física, solo Android | PASÓ en el Galaxy (variante de `48662cb`) | [Verificación sin placa](../pruebas/eva02/evidencia-sin-placa/verificacion.md) | Concesión con un QR real; INFINIX |
| Funciones con la placa en dos Android | 12, 29 | Login, lecturas, órdenes, rechazos y corte (E02–E09) | Integrada | NO EJECUTADA | [Fichas](../pruebas/eva02/FICHAS.md) | Todo el recorrido integrado |
| Placa sola | 12 | Arranque y puerto USB estables con el diagnóstico | Banco | PASÓ | [T00 USB, 28-11](../pruebas/resultados/2026-11-28-T00-prueba-usb.md) | — |
| TTP223 y LED | 12 | Toque simple, doble y sostenido; el LED sigue el contacto | Banco | PASÓ | [H01 TTP223 y LED](../pruebas/resultados/2026-11-28-H01-ttp223-led.md) | Calibrar ventanas de gestos en T04 |
| OLED | 6, 12 | Controlador SH1106 a 100 y 400 kHz; cara parpadeando | Banco | PASÓ | [H01 OLED](../pruebas/resultados/2026-11-28-H01-oled.md) · [parpadeo](../pruebas/resultados/2026-11-28-H01-oled-parpadeo.md) | — |
| INMP441 | 12, 27 | Nivel relativo en silencio y con palmadas | Banco | FALLÓ (sin reloj en SCK) | [H01 INMP441](../pruebas/resultados/2026-11-28-H01-inmp441.md) | Diagnóstico y repetición |
| MAX98357A y parlante | 12 | Tono de prueba y avisos sonoros | Banco | NO EJECUTADA | [H01_BANCO](../hardware/H01_BANCO.md) | Confirmar el módulo y probar |
| Mockup de la interfaz | 6 | Login, lecturas, umbral, aviso y estados de error | Simulación (navegador) | PASÓ (20/20) | [V01](../pruebas/resultados/2026-11-27-V01-mockup.md) | Revisión docente (ind. 7). [Capturas móviles](../pruebas/eva02/evidencia-sin-placa/verificacion.md#v01--mockup-móvil) hechas |
| Consumo | 25 | Corriente de la placa por modo y batería de los Android | Documentación | NO EJECUTADA | [CONSUMO.md](../pruebas/eva02/CONSUMO.md) | Medición E10/E11 con el DT-830B (Walther), con la metodología ya unida ([#79](https://github.com/wmrDev/agentic-iot-pet/pull/79)) |
| Revisión de seguridad | 14, 26, 27 | Medidas del README contrastadas con el código | Documentación (inspección) | PASÓ la inspección, con hallazgos H1–H4 declarados | [Q02](../pruebas/Q02-revision-seguridad.md) | Confirmar en la placa y los teléfonos (E02/E08) |

## Resumen por nivel

| Nivel | Filas que pasaron | Filas que fallaron | Sin ejecutar |
|---|---|---|---|
| Integrada | 0 | 0 | 1 (E02–E09) |
| Banco | 3 | 1 (INMP441) | 1 (MAX98357A) |
| Física, solo Android | 2 | 0 | 0 |
| Simulación o test automático | 12 | 0 | 0 |
| CI/compilación | 1 | 0 | 0 |
| Documentación | 2 (réplica con recorte D19; revisión Q02) | 0 | 1 (consumo) |

Cada fila que tenga pendiente con la placa se actualiza cuando Walther suba el registro correspondiente; la fila cambia de nivel, no se agrega una nueva.

## Para el texto del informe

- **Qué se puede afirmar:** la lógica del contrato, la seguridad del enlace y la autonomía están implementadas y probadas en simulación y QEMU, y los componentes TTP223, LED y OLED funcionan en el banco.
- **Qué no se puede afirmar todavía:** que el recorrido funcione entre un Android real y la placa real, el consumo y el micrófono.
- **Límites a declarar:**
  - la réplica sin envío por red (D19);
  - la partición de la placa sin cifrar ante acceso físico (Q02 H1);
  - el bloqueo del login, que se reinicia al cerrar la app (Q02 H3);
  - el restablecimiento físico sin implementar (Q02 H4).
