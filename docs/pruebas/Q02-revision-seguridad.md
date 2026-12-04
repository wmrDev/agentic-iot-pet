# Q02 · Revisión de seguridad y fallos de integración

Revisión de [#16](https://github.com/wmrDev/agentic-iot-pet/issues/16) sobre `main` en `48662cb` (02-12-2026), según el reparto D21: contraste de la sección 5 del README con el código, seguimientos D10 de #70, #71 y #72, y preparación de E08. Responsable: Maximiliano, con su agente. **Es una revisión de código y documentos: no ejecuta nada en la placa ni en un teléfono.**

## 1. Sección 5 del README frente al código

| Medida del README | Comprobado en el código | Resultado |
|---|---|---|
| Login local con PBKDF2-HMAC-SHA256 y sal | `LocalLogin.kt`: sal de 16 bytes, 600 000 iteraciones, verificador y usuario comparados en tiempo constante, valor derivado borrado tras comparar, bloqueo de 30 s tras 5 fallos | Coincide. Ver hallazgo H3 sobre el bloqueo |
| Credenciales y huella protegidas, respaldo desactivado | `AndroidSecretStore.kt`: AES-GCM con clave de AndroidKeyStore, alias como AAD, archivos en `noBackupFilesDir`. Manifest: `allowBackup="false"`, `fullBackupContent="false"` y reglas que excluyen todos los dominios de la nube y de la transferencia | Coincide |
| HTTPS TLS 1.2+ con identidad SPKI SHA-256 fijada | `PinnedTls.kt`: compara el SHA-256 del SPKI del certificado hoja con `MessageDigest.isEqual`; cadena vacía o huella distinta lanzan `PinMismatchException` en el handshake; el verificador de nombre exige la misma huella; solo TLS 1.2 y 1.3. Placa: `CONFIG_MBEDTLS_SSL_PROTO_TLS1_2=y` | Coincide |
| Oferta de un uso, confirmación física y credencial revocable | `pairing.c`: secreto de la oferta comparado por hash con `mbedtls_ct_memcmp` y borrado al consumirlo. `credentials.c`: la placa guarda solo el SHA-256 de cada credencial y compara en tiempo constante | Coincide. Ver hallazgos H1 y H4 |
| Autenticación y control exclusivo con época, secuencia e idempotencia | `authority.c` sigue el orden de `DeviceAuthority.kt`: un reintento con otro contenido da `ID_CONFLICT` y uno retenido de otra época da `STALE_EPOCH` (D18) | Coincide |
| Formato estricto, límites y rechazos de transporte | `api.c`: autenticación antes que transporte en las rutas protegidas; 415 por tipo, 413 por tamaño, 415 por UTF-8 inválido, 400 por `Transfer-Encoding` o cuerpo en GET; tiempo máximo de 3 s para el cuerpo; validación léxica de números y profundidad antes de cJSON | Coincide |
| Rangos de configuración y toque para cambios protegidos | `settings.c` y `sound_reaction.c` rechazan límites inválidos sin cambiar lo guardado; `pet_state.c` aplica D14 | Coincide |
| Solo intensidad relativa y sin secretos en registros | `sensors.c` calcula el nivel y no guarda ni envía muestras. En `firmware/main` ningún `ESP_LOG` imprime credenciales, contraseñas, secretos de oferta ni claves; `api.c` baja el log de `httpd_parse` a WARN para que no salgan cabeceras. Los búferes de cabecera, cuerpo y respuesta se borran con `mbedtls_platform_zeroize` | Coincide. El log estándar de Wi-Fi de ESP-IDF sí muestra el SSID |

## 2. Hallazgos

| ID | Severidad | Hallazgo | Recomendación |
|---|---|---|---|
| H1 | Media | **La partición `pet_secure` no está cifrada.** `partitions_4mb.csv` la declara como NVS normal y `sdkconfig.defaults` no activa el cifrado de flash ni el de NVS. La clave privada TLS, el certificado, la contraseña Wi-Fi y los hashes de las credenciales quedan legibles para quien conecte la placa por USB y lea la flash (`esptool read_flash`, el mismo comando del respaldo de la hoja de banco). Con la clave privada, otro equipo podría hacerse pasar por la placa ante las apps | No activar el cifrado de flash ahora: es prácticamente irreversible en la placa de desarrollo y no hay tiempo para probarlo. **Declararlo como límite en R02 (#19)**: el modelo de amenazas supone que quien tiene la placa en la mano ya es de confianza (coherente con D05 y D12). Tratar los respaldos de flash hechos después del aprovisionamiento como secretos y no compartirlos |
| H2 | Baja (aceptado por contrato) | Con acceso físico, mantener el TTP223 al arrancar abre el aprovisionamiento USB y permite `wifi.set` aunque haya clientes emparejados. `offer.create` sí se rechaza con `ALREADY_PAIRED` | Coincide con `EMPAREJAMIENTO.md`. Mencionarlo junto a H1 en el informe |
| H3 | Baja | **El bloqueo del login se reinicia al cerrar la app.** `failedAttempts` y `lockedUntilMs` viven en memoria: matar el proceso permite otros 5 intentos. Las 600 000 iteraciones de PBKDF2 frenan igual la fuerza bruta | Guardar el contador y el instante de bloqueo junto al registro del login, o declararlo en el informe. No bloquea la demo |
| H4 | Baja | **El restablecimiento físico del contrato no existe en el firmware.** `EMPAREJAMIENTO.md` lo presenta como la vía de recuperación si se pierden todos los clientes, pero no hay gesto ni código que borre credenciales, red e identidad. D12 lo dejó pendiente de H01 | Hasta implementarlo, la recuperación es borrar `pet_secure` con `esptool erase_region 0x210000 0x6000` y volver a aprovisionar. Anotarlo en el contrato o en la guía de instalación (R01) |
| H5 | Documental | La ficha E08 decía «conservar la decisión abierta» para el reintento retenido de otra época, pero D18 ya la cerró: manda `DeviceAuthority` y la placa responde `STALE_EPOCH` | Corregido en este PR (`FICHAS.md`, E08) |

## 3. Seguimientos D10 de #70, #71 y #72

| PR | Seguimiento | Estado tras la revisión | Quién |
|---|---|---|---|
| #70 | Medir la latencia sin el log temporal de pila, y aparte el heap, el mínimo de pila de la OLED y la respuesta visual | **Requiere placa.** No se puede resolver revisando código | Walther, en el banco |
| #71 | Saturación silenciosa de eventos | **Aceptable.** `telemetry_add_event` deja de emitir al llegar a `UINT32_MAX` eventos en un arranque. A un evento por segundo serían más de 100 años, y la cola de 64 eventos ya informa la brecha con `gap`. Se recomienda cerrarlo con una nota | Decisión del equipo |
| #71 | Precedencia de 413, 415 y 400 entre placa y simulador | **Coinciden por inspección.** Ambos comprueban primero el tipo de contenido (415), después el tamaño (413) y después el UTF-8 (415); el 400 queda para el cuerpo. `api.c` usa la longitud declarada y el simulador los bytes leídos, pero el resultado es el mismo con cuerpos completos. Falta confirmarlo con la batería en la placa | Walther, con E08 |
| #71 | Pruebas de transporte inestables | No se reprodujo el 04-12 en [10 repeticiones](resultados/2026-12-04-transporte-repeticiones.md) de `:shared:desktopTest`. En la revisión del 02-12 no se había ejecutado | Sin reproducir; reabrir si reaparece |
| #72 | Medir en el banco el impacto del sondeo cada 10 s | **Requiere placa.** Encaja con C3 de [CONSUMO.md](eva02/CONSUMO.md) (app conectada) | Walther, en el banco |

## 4. E08: qué cubre la batería y qué queda manual

> La tabla describe `main` en `48662cb`. [#82](https://github.com/wmrDev/agentic-iot-pet/pull/82) agrega los casos que aquí se proponen; al integrarse, la batería cubre E08 salvo la identidad cambiada en cada Android.

La [batería de conformidad](T03-conformidad.md) (`:simulator:conformance`) ya automatiza contra la placa cuatro casos de E08. El resto de la tabla de E08 se ejecuta a mano o requiere ampliar la batería.

| Fila de E08 | Cubierto por la batería en placa | Cómo ejecutarlo hoy |
|---|---|---|
| Bearer ausente, desconocido o revocado | Sí: `foreignAndRevokedCredentialsGetUniform401` | Batería |
| Bearer válido con `client_id` de otro cliente | No | Manual, o ampliar la batería |
| Clave duplicada, campo extra o tipo inválido | No en placa (sí en `ConformanceTest`, solo simulador) | Ampliar la batería |
| Tamaño > 1 024 bytes o tipo de contenido ajeno | No en placa (sí en `ConformanceTest`, solo simulador) | Ampliar la batería |
| Otro arranque o época anterior | Sí: `restartInvalidatesLeaseAndPendingOperations` y `oldEpochIsRejected` | Batería |
| Secuencia consumida o ID retenido con otro cuerpo | Parcial: `evictedRetryIsStale` cubre la secuencia; `ID_CONFLICT` no | Ampliar la batería |
| Cliente sin propiedad o permiso vencido | No | Ampliar la batería |
| Reintento exacto con permiso vigente | No en placa | Ampliar la batería |
| Reintento retenido de otra época | No en placa | Ampliar la batería (esperado `STALE_EPOCH`, D18) |
| Identidad cambiada en Android | No (es de la app) | Manual con cada teléfono, como dice la ficha |

**Propuesta:** agregar a `ContractV1Cases.kt` los seis casos que faltan, para que corran en el simulador (`:simulator:test`) y contra la placa (`:simulator:conformance`) con el mismo código. Así Walther ejecuta E08 completo con un solo comando y los resultados quedan comparables. Requiere un JDK en el PC de quien lo implemente, para compilar y ver los tests primero en rojo contra un simulador modificado y después en verde.

## Qué no demuestra esta revisión

Ningún comportamiento en la placa ni en un teléfono, la ausencia de otros fallos fuera del código revisado, ni la resistencia a ataques con acceso físico (ver H1). Las pruebas de E08 siguen `NO EJECUTADA`.
