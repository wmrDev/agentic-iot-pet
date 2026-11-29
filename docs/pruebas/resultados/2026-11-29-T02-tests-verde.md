# T02 · Paso 3: tests compartidos de emparejamiento en verde

- ID de prueba / tarea: [#5 T02](https://github.com/wmrDev/agentic-iot-pet/issues/5), paso 3 del plan. Los 23 casos del entorno Compartido de [T02-casos.md](../T02-casos.md) (T02-01 a T02-07, T02-10, T02-12 a T02-18, T02-20, T02-22 y T02-26 a T02-31) en `apps/shared/src/commonTest/kotlin/pet/pairing/PairingTest.kt`, contra la implementación de `PairingDevice` y `PairingClient`. Se suman 2 tests nuevos de SHA-256 (`Sha256Test`) y, tras las dos revisiones D10, 6 casos nuevos en `PairingTest`: 200 perdido y recuperado, toque informado tarde, petición colgada, respuesta ajena o demasiado grande, reemparejamiento con borrado previo y oferta sin red.
- Fecha, hora y responsable: ejecutado la noche del 28 de noviembre de 2026, hora local, en el entorno de Walther. Este registro se redactó para el 29-11-2026. Un agente (Claude) hizo las ejecuciones por encargo de Walther.
- Revisor: agente, [revisión D10 en el PR #59](https://github.com/wmrDev/agentic-iot-pet/pull/59#issuecomment-7249311976). Se aplicaron sus 5 hallazgos en `9a2a134`. Una [segunda revisión D10](https://github.com/wmrDev/agentic-iot-pet/pull/59#issuecomment-7249293184) (M1 y B1 a B7) se aplicó en `67ffd72`.
- Commit o revisión exacta: `e84616f` (primera ejecución) `9a2a134` (tras la primera revisión D10) y `67ffd72` (tras la segunda, con `origin/main` unido en `b71b40f`, que trae el login local del PR #58), en la rama `claude/feat-t02-pairing-shared-03c25d`. Esa rama parte de `589a0ae` (rama de tests del PR #50) y tiene unido `origin/main` en `f8dfdea`, que incluye D15 y sus aclaraciones (#52 y #53).
- Entorno: simulado. Sin placa, sin red y sin proveedores.
- Hardware, sistema operativo y versiones: Windows 11 Home (build 26200), Microsoft OpenJDK 17.0.20.1, Gradle Wrapper 8.13, Kotlin 2.2.21 y `ANDROID_HOME` en `%LOCALAPPDATA%\Android\Sdk`.
- Condiciones iniciales, red, alimentación y permisos: las mismas del [registro en rojo](2026-11-28-T02-tests-rojo.md). Dispositivo simulado nuevo por caso, reloj monotónico igual al tiempo virtual de `runTest`, toque simulado, transporte TLS simulado que informa la huella, `SecretStore` en memoria y datos `TEST-ONLY-*`.
- Comando o procedimiento reproducible:
  1. `.\gradlew.bat :shared:desktopTest --rerun-tasks --console=plain`
  2. Con `ANDROID_HOME` definido: `.\gradlew.bat :androidApp:assembleDebug :desktopApp:compileKotlin :simulator:test :shared:desktopTest :simulator:run --console=plain`, el comando de `.github/workflows/build.yml`.
  3. Mutaciones manuales para comprobar que T02-10 vigila sus bordes (cambiar un `<` por `<=`, ejecutar el comando 1 y restaurar el archivo).
- Resultado esperado: pasan los tests de T02, los 21 de T01 y los 2 de SHA-256. El comando del CI termina bien.
- Resultado observado:

| Verificación | Resultado |
|---|---|
| Comando 1 (`e84616f`) | `BUILD SUCCESSFUL`. 46 casos, 0 fallos. Informes XML: `PairingTest` 23/0, `DeviceAuthorityTest` 15/0, `ProtocolTest` 5/0, `ContractExamplesTest` 1/0 y `Sha256Test` 2/0 |
| Comando 2 (`e84616f`) | Código 0, `BUILD SUCCESSFUL in 20s`, 57 tareas. `:simulator:test` no tiene fuentes. Sin advertencias `w:` del compilador |
| Comando 1 (`9a2a134`) | `BUILD SUCCESSFUL`. 47 casos, 0 fallos: `PairingTest` 24/0 y el resto igual |
| Comando 2 (`9a2a134`) | Código 0, `BUILD SUCCESSFUL in 15s`, 57 tareas. Sin advertencias `w:` |
| Comando 1 (`67ffd72`) | `BUILD SUCCESSFUL`. 69 casos, 0 fallos: `PairingTest` 29/0, `DeviceAuthorityTest` 15/0, `ProtocolTest` 5/0, `ContractExamplesTest` 1/0, `Sha256Test` 2/0 y, del PR #58, `LocalLoginTest` 16/0 y `DesktopCredentialStoreTest` 1/0 |
| Comando 2 (`67ffd72`) | Código 0, `BUILD SUCCESSFUL in 24s`, 57 tareas. Sin advertencias `w:` |
| Tests de la segunda revisión, contra `9a2a134` | Fallan los de B3 (toque soltado en 14 999 e informado en 15 350), B4 (`UncompletedCoroutinesError`: la petición colgada nunca vencía), B6 (no se borraban los alias) y B7 (se aceptaba otro `request_id`). El de M1 ya pasaba desde `9a2a134` y queda como regresión |
| Tests nuevos de la primera revisión, contra el código anterior | El caso del 200 perdido falla con `IllegalStateException` sin capturar. La aserción nueva de T02-07, un `PairedDevice` con otra huella, falla porque la credencial se enviaba |
| Mutación: retención con `now <= final_at_ms + 30 000` | Fallan T02-03 y T02-10. Los tests detectan el borde de la retención |
| Mutación: toque soltado en `reserved_at_ms + 15 000` aceptado (`<=`) | En `e84616f` pasaba todo: era una mutación equivalente porque `touch` vencía la ventana antes de evaluar el toque (hallazgo B3). Desde `67ffd72` el toque se evalúa primero y lo cubre `lateTouchReportIsDecidedByRelease_T02_10` |
| SHA-256 | Los 6 resúmenes coinciden con `hashlib` de Python |

- Estado: **PASÓ EN SIMULADOR.**
- Evidencia: `apps/shared/build/test-results/desktopTest/*.xml`. No está versionado; se regenera con el comando 1.
- Defecto asociado o ajuste acordado: la revisión D10 encontró cinco defectos, corregidos en `9a2a134`. La reserva guardaba el cuerpo con el secreto y el 200 con la credencial más allá de la retención. `checkAccess` confiaba en la huella del argumento. Una respuesta perdida terminaba el alta sin repetir. La emisión por red sin `host` tenía efectos antes de fallar. Una trama malformada fuera del modo de aprovisionamiento no recibía `PROVISIONING_INACTIVE`. La segunda revisión encontró que un toque informado tarde se perdía, que una petición colgada no vencía, que el reemparejamiento no borraba los alias antes de escribir y que el cliente no limitaba ni correlacionaba la respuesta; corregidos en `67ffd72`. Además, en el segundo caso de T02-10, el test usaba instantes absolutos (`touch(14_000, 15_000)` y `delay(44_999 - now)`), pero el primer caso del mismo `runTest` ya había avanzado el reloj virtual hasta 15 000 ms. El toque empezaba antes de la reserva, así que el borde de 15 000 ms no se probaba, y la retención real duraba hasta 60 000 ms. Se anclaron los instantes a la reserva de ese caso. Las aserciones no cambiaron.
- Qué no demuestra esta prueba: TLS real, la huella de una clave real ni el almacenamiento de plataforma (`AndroidSecretStore` y `WindowsSecretStore`, paso 4). Tampoco cubre la placa, el firmware ni los casos del simulador y de Android de T02-casos.md. El SHA-256 de Kotlin común solo se usa en la placa simulada; el firmware usará el de ESP-IDF.
