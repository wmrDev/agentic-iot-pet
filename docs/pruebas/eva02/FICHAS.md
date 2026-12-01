# Fichas de prueba EVA_02

**E02–E12: NO EJECUTADAS.** E01 tiene un [registro previo de instalación de la APK inicial](../resultados/2026-11-28-EVA02-E01-infinix-galaxy.md). Hay que repetirla con la APK que se lleve al banco. [Índice y reglas](README.md).

## Preparación común

1. Fijar la misma revisión de firmware y la misma APK para toda la ronda. En [DISPOSITIVOS.md](DISPOSITIVOS.md), anotar commits, hashes SHA-256 de la imagen y APK, versión de ESP-IDF, SO, API y ABI. Instalar la APK con E01 en INFINIX ZERO 30 5G (Android 14) y Galaxy S24 Ultra (Android 16).
2. Maximiliano verifica alimentación, pinout y periféricos según H01. La consola y la alimentación del PC comparten el USB-C de la SuperMini. Registrar fuente, presencia de consola y reloj de referencia. Con fuente externa, registrar la evidencia alternativa al log.
3. Preparar Wi-Fi local controlado sin aislamiento entre clientes. Registrar banda, tipo de red y si el hotspot debe mantenerse activo al cortar el enlace. Mantener la placa alimentada durante los cortes.
4. Aprovisionar por USB con el [banco de identidad HTTPS](../resultados/2026-11-30-fw-identidad-https.md#procedimiento-de-banco) y [emparejamiento](../resultados/2026-11-30-fw-emparejamiento.md#banco-físico--no-ejecutada). Con un Android autorizado, emitir una oferta nueva para el segundo según el [contrato de alta](../../../contracts/EMPAREJAMIENTO.md#ofertas-siguientes-post-v1pairoffers). Si la pantalla no emite ofertas, usar el cliente autorizado de banco y anotarlo. Verificar siempre la huella SPKI. Usar datos de prueba y excluir contraseñas, ofertas QR, credenciales, claves y certificados de Git, logs y capturas.
5. Usar un registro por caso y teléfono con la [plantilla](../PLANTILLA_RESULTADO.md). Copiar los campos de observado y evidencia de cada ficha. Un caso que requiere una pantalla, ruta o periférico ausente conserva **NO EJECUTADA** con el motivo. Registrar por separado la ejecución con placa sola, la integrada Android↔placa y cualquier simulación.

## E01 · Identificación, instalación y permisos

- **Matriz / issue:** A04 parcial · #1, #18.
- **Objetivo:** demostrar que ambos Android ejecutan la misma APK y registrar su entorno.
- **Entorno:** físico, solo Android y PC; no usa la placa. Se registra aparte de los casos integrados.
- **Precondiciones:** APK generada desde un commit identificado; SHA-256 calculado en el PC (`certutil -hashfile <apk> SHA256` en Windows).
- **Pasos:**
  1. Registrar en [DISPOSITIVOS.md](DISPOSITIVOS.md) fabricante, modelo, versión de Android, nivel de API, arquitectura y parche de seguridad de cada teléfono.
  2. Copiar la APK al teléfono y comprobar nombre y tamaño en el teléfono.
  3. Instalar; anotar si Android pidió permitir orígenes desconocidos y qué advertencias mostró Play Protect.
  4. Abrir la app y anotar cada permiso solicitado (red local, notificaciones, dispositivos cercanos, etc.) y la respuesta dada.
  5. Desinstalar y reinstalar una vez; anotar si conserva o pierde datos.
- **Esperado:** instalación y arranque en ambos teléfonos con el mismo hash; lista de permisos idéntica o diferencias explicadas por versión de Android.
- **Negativo:** intentar instalar una APK de otro commit encima; registrar el comportamiento (actualización o rechazo por firma).
- **Evidencia:** hash, captura de «Acerca del teléfono» sin IMEI ni serie, captura de la app abierta.
- **No demuestra:** conexión con la placa ni funcionamiento de ninguna función.

## E02 · Acceso local y alta

- **Estado:** NO EJECUTADA · **Entorno:** Android para el login e integrado Android↔placa para el alta · #5, #9, #10.
- **Previo:** instalación limpia o cuenta de prueba identificada; placa aprovisionada y oferta vigente para Android.

1. Abrir sin sesión y verificar que la pantalla de conexión y sus acciones quedan fuera del alcance.
2. Realizar cinco intentos incorrectos con el usuario de prueba. Verificar el rechazo uniforme, el bloqueo de 30 s y que girar el teléfono durante el bloqueo conserva la restricción.
3. Pasado el bloqueo, entrar con las credenciales correctas. En Android, denegar la cámara al pulsar «Escanear» y pegar una oferta fresca. Repetir el escaneo con permiso concedido en una ejecución con una oferta nueva.
4. Completar el alta según el [banco de emparejamiento](../resultados/2026-11-30-fw-emparejamiento.md#banco-físico--no-ejecutada). Confirmar con un toque nuevo dentro de 15 s. Consultar estado y cerrar sesión. Verificar que desaparecen la vista y las acciones de conexión.

- **Esperado:** el login habilita el acceso local. El alta queda pendiente hasta el toque y solo se guarda tras el 200 autenticado. Cerrar sesión bloquea la vista local. La revocación de la credencial de placa se comprueba en E08.
- **Fallo:** acceso sin sesión, usuario distinguible por mensaje, bloqueo eludido al rotar, alta sin toque, estado autenticado visible antes del alta o controles disponibles tras salir.
- **Observado por Android:** ______ · **Evidencia:** ______ (capturas saneadas, cronología y resultado del alta).

## E03 · Estado actual y lectura guardada

- **Estado:** NO EJECUTADA · **Entorno:** integrado Android↔placa · #6, #9, #28.
- **Previo:** E02, INMP441 validado para el tramo de intensidad, UI consumiendo el flujo de muestras e historial para el recorrido completo. En el corte b467621 se puede probar la consulta de estado desde la pantalla de conexión. La ruta de eventos y Room están disponibles en sus capas de producto; verificar su cableado a la app antes de evaluar el historial.

1. En Android, abrir Conexión y registrar el estado autenticado y el dispositivo seleccionado.
2. Anotar un estímulo de toque o cambio de estudio confirmado por la placa y comparar el evento con la página autenticada siguiendo [#71](../resultados/2026-11-30-sync-impl.md#banco--corte-de-red-de-cinco-minutos-con-la-placa). Registrar arranque y secuencia. Si se necesita un cliente de banco, consignar esa lectura aparte.
3. Cuando esté habilitado el recorrido de lecturas, generar ruido controlado a distancia registrada, comparar la muestra actual con una guardada y cerrar y reabrir la app para comprobar persistencia.

- **Esperado:** estado de la placa emparejada. Eventos confirmados una vez por dispositivo, arranque y secuencia, con cursor durable y brecha visible cuando corresponda. La intensidad de muestra es relativa (0–1).
- **Fallo:** estado de otra placa, dato obsoleto mostrado como actual, evento duplicado, historial perdido o brecha ocultada. Si falta la ruta de muestras o la vista, el tramo correspondiente queda NO EJECUTADO.
- **Observado por Android:** ______ · **Evidencia:** ______ (captura, arranque, secuencia y comparación de datos).

## E04 · Ajuste de umbral

- **Estado:** NO EJECUTADA · **Entorno:** integrado Android↔placa · #6, #8.
- **Previo:** E02 e INMP441 verificado. Disponer de la orden `config.set` expuesta en el firmware y de su control en la APK. En b467621, #70 expone `expression.set` en v1. Si falta `config.set`, registrar el tramo integrado como NO EJECUTADO y usar [T04 en placa](../T04_PLACA.md) para validar la lógica local por separado.

1. Anotar umbral e histéresis vigentes y obtener permiso de control.
2. Solicitar un umbral válido, por ejemplo 0,50 con histéresis inferior. Ejecutar E05 antes de dar el cambio por aplicado.
3. Confirmar el valor por estado, y comprobar la reacción con estímulos por debajo y por encima del umbral.
4. Solicitar umbral cero, superior a uno y una combinación donde umbral menos histéresis sea menor o igual a cero. Si la UI impide el envío, registrar ese resultado de UI por separado.

- **Esperado:** cambio atómico tras toque válido. Una configuración inválida se rechaza con `INVALID_MESSAGE` cuando llega a la placa y no altera lo guardado. [Contrato T04](../../../contracts/ESTUDIO_Y_EVENTOS.md#órdenes-nuevas-en-post-v1commands).
- **Fallo:** éxito antes del toque, mutación parcial o inválida, o reacción incompatible con el umbral y la histéresis vigentes.
- **Observado por Android:** ______ · **Evidencia:** ______ (estado antes/después, estímulos y respuesta saneada).

## E05 · Confirmación física de cambios protegidos

- **Estado:** NO EJECUTADA · **Entorno:** integrado Android↔placa · #8.
- **Previo:** E02, TTP223 verificado, permiso vigente y orden protegida soportada. El toque de alta de E02 se registra aparte. Reutilizar los bordes de [T04/D14 en placa](../T04_PLACA.md#d14--cierre-escritura-de-la-marca-y-vencimiento).

1. Solicitar umbral o aviso y observar señal en placa y estado `pending_confirmation` sin efecto aplicado.
2. Hacer una pulsación nueva y soltar antes de 15 s. Consultar `GET /v1/state` para verificar estado final y efecto único.
3. Repetir con una solicitud nueva por variante: sin toque, contacto iniciado antes de reservar, contacto soltado al vencer o después, y segundo toque durante una sesión.
4. Repetir perdiendo el permiso durante la espera. Registrar la cancelación o el bloqueo del recorrido si esa integración no está en la revisión.

- **Esperado:** una sola reserva, toque nuevo y dentro del plazo, y estado applied una sola vez. Al vencer, queda cancelled sin aplicar. Un toque tardío que pertenecía a la reserva tampoco activa un gesto local. El permiso perdido no autoriza el cambio. [Contrato T04](../../../contracts/ESTUDIO_Y_EVENTOS.md#respuestas).
- **Fallo:** cambio antes del toque, duplicación, aplicación fuera de la ventana o con permiso vencido, o gesto local provocado por el toque tardío reservado.
- **Observado por Android:** ______ · **Evidencia:** ______ (vídeo conjunto y cronología por variante).

## E06 · Aviso manual y vuelta a automático

- **Estado:** NO EJECUTADA · **Entorno:** integrado Android↔placa · #8, #10.
- **Previo:** E02, E05, INMP441, LED, OLED y MAX98357A con parlante comprobados. Verificar soporte de `alert.set` en la APK y en la ruta de órdenes. El aviso local se puede verificar por separado con [T04 en placa](../T04_PLACA.md).

1. Desde automático, solicitar `alert.set` con mode manual. Confirmar según E05.
2. Observar el efecto y provocar ruido por encima del umbral. Anotar si se superpone otro aviso.
3. Pedir mode auto, confirmar y repetir el estímulo. Si se prueba un reintento exacto, usar el mismo cuerpo e ID bajo el permiso vigente.

- **Esperado:** modo manual después del toque, sin duplicación del aviso. Al confirmar el retorno, la placa reacciona al umbral vigente. [Contrato T04](../../../contracts/ESTUDIO_Y_EVENTOS.md#órdenes-nuevas-en-post-v1commands).
- **Fallo:** cambio sin toque, doble efecto o ausencia de reacción automática con el banco de sensores y actuadores previamente validado.
- **Observado por Android:** ______ · **Evidencia:** ______ (vídeo, estado antes/después y log saneado).

## E07 · Orden, ACK y OLED

- **Estado:** NO EJECUTADA · **Entorno:** banco con cliente HTTPS de PC; integrado solo si la APK bajo prueba origina la orden · #6.
- **Previo:** E02, pin verificado, OLED y pines comprobados. La vista de conexión de b467621 consulta estado. Si la APK no ofrece la orden ni el diagnóstico requerido, dejar el tramo Android NO EJECUTADO.

1. Usar el [procedimiento de órdenes #70](../resultados/2026-11-30-fw-ordenes.md#banco-t03--no-ejecutado) con las condiciones de permiso y la configuración de OLED allí descritas. Si se prueba desde Android, conservar la misma secuencia de verificación.
2. Identificar solicitud y respuesta por `request_id` y registrar época y secuencia desde el cliente que las originó. Observar OLED y regreso a la expresión base.
3. Registrar latencia, heap y pila de OLED según la guía. Medir la latencia sin el log temporal de pila. Separar explícitamente el ACK lógico de la observación física.

- **Esperado:** ACK applied correlacionado y estado lógico conforme a v1; visualmente happy y retorno a idle con OLED habilitada. [Contrato v1](../../../contracts/PROTOCOLO_INICIAL.md#orden-post-v1commands).
- **Fallo:** ACK con ID ajeno, efecto repetido, cambio sin permiso o ausencia del resultado visual con OLED operativa.
- **Observado (PC / INFINIX / Galaxy):** ______ · **Evidencia:** ______ (tabla de correlación, vídeo y registro de mediciones).

## E08 · Rechazos sin efecto

- **Estado:** NO EJECUTADA · **Entorno:** banco HTTPS desde PC para los casos de cable; Android↔placa para el caso de identidad de la app · #5, #6, #16.
- **Previo:** placa aprovisionada, clientes de prueba, OLED/LED/parlante y estado inicial registrados. Para una orden que necesita permiso vigente usar la preparación de [#70](../resultados/2026-11-30-fw-ordenes.md#banco-t03--no-ejecutado).

1. Ejecutar la [batería de conformidad física](../T03-conformidad.md), incluida la credencial desconocida con cuerpo inválido, reinicio, secuencia antigua y orden nueva con época antigua.
2. Desde cada Android, probar que un destino de prueba con otra huella para la identidad fijada interrumpe TLS. Mantener la verificación habilitada. Comprobar que termina en el estado de identidad cambiada, sin petición HTTP ni reintento automático.
3. Con el cliente de banco, completar los casos de la tabla con el protocolo vigente y observar los actuadores antes y después. Usar un `request_id` nuevo al cambiar voluntariamente una solicitud, salvo el caso dedicado `ID_CONFLICT`.

| Caso | Esperado | Observado | Evidencia |
|---|---|---|---|
| Bearer ausente, desconocido o revocado | 401 `UNAUTHENTICATED` uniforme, sin ID ni estado | | |
| Bearer válido con `client_id` de otro cliente | 403 `CLIENT_MISMATCH` | | |
| Clave duplicada, campo extra o tipo inválido | 400 `INVALID_MESSAGE`; el rechazo léxico previo al parser puede llevar `request_id` null | | |
| Tamaño > 1 024 bytes o Content-Type ajeno | 413 `MESSAGE_TOO_LARGE` o 415 `UNSUPPORTED_MEDIA_TYPE`, en solicitudes separadas | | |
| Orden de otro arranque o de época anterior con ID y secuencia nuevos | 409 `STALE_BOOT` o `STALE_EPOCH` | | |
| ID nuevo con secuencia consumida, o ID retenido y cuerpo distinto | 409 `STALE_SEQUENCE` o `ID_CONFLICT` | | |
| Cliente sin propiedad, o propietario con permiso vencido | 403 `NOT_OWNER` o 409 `LEASE_EXPIRED` según el caso | | |
| Reintento exacto, retenido y con permiso vigente | ACK original, efecto único | | |
| Reintento exacto retenido de otra época | Rechazo sin efecto; registrar `STALE_EPOCH` o `STALE_SEQUENCE` y conservar la decisión abierta | | |

- **Fallo:** respuesta que revele estado a un cliente no autorizado, petición HTTP con pin incorrecto, cualquier rechazo que cambie estado u otro efecto en un reintento exacto.
- **Observado Android (identidad):** ______ · **Evidencia:** ______ (estado de la app, HTTP y log saneado por caso).

## E09 · Corte de cinco minutos, recuperación y eventos

- **Estado:** NO EJECUTADA · **Entorno:** integrado Android↔placa · #8, #9, #11, #28.
- **Previo:** E02, una sesión local comprobable, cronómetro y alimentación continua de placa. Registrar cursor inicial si la APK consume eventos; si falta esa conexión con Room, separar la consulta de banco.

1. Ejecutar el [corte de cinco minutos de #71](../resultados/2026-11-30-sync-impl.md#banco--corte-de-red-de-cinco-minutos-con-la-placa). Anotar inicio, estímulos funcionales y estado local sin red.
2. En cada teléfono, seguir el [banco de reconexión #72](../resultados/2026-11-30-reconexion.md#banco-con-esp32-s3--no-ejecutado) para observar reintento, vuelta a red, reanudación y dirección alternativa verificada. Distinguir el corte con pantalla activa del ensayo de pausa/reanudación.
3. Si la APK consume eventos, comprobar páginas, cursor, deduplicación, brecha y página vacía según #71. Repetir aparte con reinicio de placa y documentar el nuevo `boot_id`.
4. Tratar el flujo de muestras y la réplica Windows como tramos separados. Mantener NO EJECUTADO el criterio de 300 muestras mientras falte el flujo de muestras, y la réplica de producción mientras D13 permanezca abierto.

- **Esperado:** la placa sigue la sesión local. Android señala el corte y recupera el estado autenticado mediante GET sin reproducir órdenes. Con consumidor disponible, Room incorpora eventos disponibles una vez por arranque y expone brechas. El reinicio separa cursores.
- **Fallo:** pérdida de autonomía, estado obsoleto presentado como nuevo, falta de recuperación bajo las condiciones de #72, nueva orden automática, duplicación o brecha ocultada.
- **Observado por Android:** ______ · **Evidencia:** ______ (cronología, capturas, estados/cursores y brechas).

## E10 · Consumo de la placa

- **Matriz / issue:** P18 parcial · #7, #8.
- **Entorno:** banco (placa con sus periféricos; el teléfono solo provoca los estados C3 y C6).
- Procedimiento completo en [CONSUMO.md](CONSUMO.md#placa). Se ejecuta una vez por revisión de firmware, no por teléfono.

## E11 · Teléfono bloqueado 30 minutos

- **Matriz / issue:** P18 · #11, #28.
- **Entorno:** integrado (Android real con la ESP32-S3 real). Una repetición contra el simulador se registra aparte como simulada.
- **Pasos:**
  1. Batería entre 50 % y 90 %, sin cargar; ahorro de batería activado; anotar el modo exacto.
  2. Con la app conectada, bloquear el teléfono 30 min sin tocarlo.
  3. Producir tres estímulos conocidos en la placa a los 10, 20 y 29 min.
  4. Desbloquear; comprobar estado de conexión, estímulos en el historial y si la app se reinició.
  5. Registrar batería inicial y final según [CONSUMO.md](CONSUMO.md#telefono).
- **Esperado:** servicio activo o recuperación documentada; los tres estímulos presentes una vez; sin reinicios de la placa.
- **Evidencia:** capturas antes y después, log serie, datos de batería.

## E12 · Banco de la placa

- **Matriz / issue:** P01 parcial · #7.
- **Objetivo:** dejar identificado el prototipo que usan E01–E11. Esta ficha es de banco; no se mezcla con resultados integrados.
- **Entorno:** banco (placa sola, alimentada y con log por el puerto USB del PC).
- **Pasos:**
  1. Fotografiar el montaje completo y cada módulo con su serigrafía visible.
  2. Registrar la identificación del diagnóstico USB (chip, revisión y flash) y el commit del firmware cargado. El diagnóstico no informa la PSRAM, porque se compila con SPIRAM desactivada: tomarla de `python -m esptool --chip esp32s3 -p COMx flash_id` (paso 1.2 de la [hoja de banco](../../entrega/2026-11-28-hoja-banco.md)).
  3. Registrar el pinout verificado por H01. Si un pin no está verificado, escribirlo como pendiente; no completarlo con el previsto.
  4. Reiniciar la placa tres veces; anotar `reset_reason`, tiempo hasta la primera expresión y si el OLED se ve centrado.
- **Esperado:** arranque estable en los tres reinicios; identificación coincide con la de H01.
- **Evidencia:** fotos, log serie, enlace al registro de H01.
- **No demuestra:** consumo (E10) ni enlace con Android.
