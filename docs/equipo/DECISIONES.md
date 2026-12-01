# Registro de decisiones

## Aprobadas el 17 de noviembre de 2026

| ID | Decisión | Motivo |
|---|---|---|
| D01 | Entregas integradas, repositorio único | Detectar problemas de integración pronto |
| D02 | Android y Windows iniciales; Linux como entorno compatible | Equipos disponibles y plazo |
| D03 | KMP/Compose; ESP-IDF; Room al incorporar historial | Arquitectura docente y control de periféricos/HTTPS |
| D04 | Placa autónoma y centro único con permiso temporal | Continuidad y exclusión de órdenes incompatibles |
| D05 | Primer aprovisionamiento USB; siguientes altas con confianza y toque | Resolver el primer emparejamiento sin identidad previa |
| D06 | Claves API ingresadas por separado, fuera del repositorio | Evitar sincronización de secretos en la primera versión |
| D07 | API opcional y pausa pagada tras relevo abrupto sin conciliación | Funcionamiento local y control conservador del gasto |
| D08 | Sonidos breves con MAX98357A y parlante; OLED familia SH1106 por verificar | Cambios de componentes acordados tras la v3 |
| D09 | Voz móvil delegada cuando Windows sea centro | Conservar la alternativa prevista en la v3 |

La aprobación corresponde al diseño inicial. Las restricciones de micrófono/segundo plano siguen sujetas a evidencia y posible ajuste con el docente.

## Decisiones de implementación del plan

Se proponen módulos Gradle `shared`, `androidApp`, `desktopApp` y `simulator`; contrato inicial limitado a estado, control temporal y expresión; archivos y pruebas según el plan. No representan código ya escrito. Los cambios menores durante T00 se registran y actualizan coherentemente; los cambios de alcance se discuten con el equipo.

## Por resolver en el arranque

- Integrantes responsables de A/B/C y acceso físico al prototipo.
- Segundo Android, versiones de sistemas y condiciones de red.
- Cuenta propietaria y visibilidad de GitHub; nombres de usuario para invitar colaboradores.
- Llegada del MAX98357A, controlador OLED real y mapa de pines.
- Versiones compatibles de herramientas después de la compilación mínima.
- Importe del presupuesto de ejecución y perfiles de proveedor antes de llamadas reales.

## Cómo registrar un cambio

Añadir fecha, ID, problema, decisión, alternativas relevantes, tareas afectadas y aprobación cuando cambie el alcance. Vincular evidencia si responde a una prueba. No reemplazar un fallo observado por una promesa ni reescribir acuerdos históricos para ocultar un recorte.

## Organización y plan aprobados posteriormente

Walther aprobó inicialmente el plan ejecutable y autorizó conectar y publicar en `WaltherMoraRivera/agentic-iot-pet`. Walther lidera con flexibilidad; Maximiliano colabora con foco en pruebas físicas; Winderson se enfoca en gráficos e interfaz. Los responsables nominales vigentes están en BACKLOG.md y los issues. OpenSpec organiza requisitos y escenarios; MoSCoW organiza prioridades. Las etiquetas Modelo/Esfuerzo describen capacidad y razonamiento, no horas.

## Decisiones del 27 de noviembre de 2026

| ID | Problema | Decisión | Alternativas descartadas | Afecta | Aprobación |
|---|---|---|---|---|---|
| D10 | La regla de cierre pedía revisión de otro integrante, mientras el diseño aprobado ya permitía que revisara un agente. Eso bloqueaba cerrar issues terminados, como #1 y #4. | La revisión de código puede hacerla un agente, registrada en el PR con sus hallazgos corregidos o derivados a un issue. Con evidencia y tasks.md al día, el líder cierra el issue. Las pruebas físicas siguen siendo necesarias donde el issue las pide. | Mantener la revisión humana obligatoria; confirmación humana breve en la junta. | Todos los issues; plantillas de PR e issue; `OPENSPEC_GITHUB.md`, `INICIO_EQUIPO.md`, README. Los «Criterios de cierre» de los issues creados antes de esta fecha se leen según D10. | Walther, 27-11-2026 |
| D11 | Los PR no nombraban su issue y no cerraban nada al unirse. | Primera línea del PR: `Closes #N` si completa el issue, o `Parte de #N` si es un avance parcial. | `Closes` en todo PR, que cerraría issues con pruebas físicas pendientes. | Plantilla de PR, `OPENSPEC_GITHUB.md`. | Walther, 27-11-2026 |
| D12 | T02 no podía implementarse sin fijar el emparejamiento (10 preguntas abiertas en `T02-casos.md`). | Se aprueba [`contracts/EMPAREJAMIENTO.md`](../../contracts/EMPAREJAMIENTO.md) v1: huella SHA-256 de la clave TLS fijada en la app; token portador por cliente; oferta de 60 s y toque de 15 s; máximo 4 clientes. El USB empareja solo al primer cliente o tras un restablecimiento (respeta D05). Autorrevocación sin toque; revocar a otro cliente exige el toque. | TLS mutuo; revocación de otros sin toque; USB que agrega clientes con clientes ya emparejados. | T02 (#5), T03 (#6), Q02 (#16); `T02-casos.md`. Pendiente de medición: ECDSA P-256, memoria para 4 clientes y gesto de restablecimiento (H01). | Walther, 27-11-2026 |

La explicación de la terna sigue siendo necesaria para la rúbrica (indicador 13 y R02, tarea 2.3); se prepara en el ensayo, no como condición para cerrar cada issue.

## Decisiones del 28 de noviembre de 2026

| ID | Problema | Decisión | Alternativas descartadas | Afecta | Aprobación |
|---|---|---|---|---|---|
| D13 | #28 e indicador 22 piden que Android sincronice un lote pendiente con un «destino externo local autorizado», y no había destino acordado. | El destino es la **app de Windows emparejada**, que actúa como réplica local. Android envía el lote por HTTPS en la red local a la app de Windows y esta lo guarda en su Room. La sincronización es idempotente: usa identificadores de evento y cursor confirmado, y un reintento no duplica. Se autentica con las identidades que las apps intercambian al emparejarse (diseño, sección 8, punto 4), con huella fijada y sin desactivar TLS. Ningún contrato define todavía ese intercambio ni el receptor HTTPS de Windows: `EMPAREJAMIENTO.md` solo cubre a cada cliente con la placa. Sin nube, broker ni servicios de terceros. Antes de implementar, se especifican en OpenSpec (`03-study-sync`) la operación nueva y el intercambio de identidades. | Exportar el lote a un archivo e importarlo en Windows: es manual y no muestra reintento automático. Usar como destino el servidor de `simulator/`: es una herramienta de prueba y no un destino autorizado. Usar un NAS o un servicio externo: agrega infraestructura y está fuera del alcance de `AGENTS.md`. | #28, T05 (#9), T06 (#11), T02 (#5) para las identidades; OpenSpec `03-study-sync`; fila 22 de `EVA2.md`. Depende de T02 y del historial de T05. | Walther, 28-11-2026 |
| D14 | En #37 quedaron tres comportamientos de T04 sin definir: cómo terminar la sesión desde la placa, el `nvs_commit` dentro del ciclo de 10 ms y el toque soltado después de que vence una confirmación. [Propuesta de Maximiliano](https://github.com/wmrDev/agentic-iot-pet/issues/37#issuecomment-7230856354). | 1) Con la sesión **en pausa**, un toque breve termina la sesión (`study_finish`) con los mismos efectos que el cierre en `pet_tick`: sonido de fin, borrado de la marca de sesión y evento registrado. Con la sesión en curso, el toque breve sigue sin efecto. 2) La marca de sesión se guarda fuera del ciclo: una tarea de baja prioridad guarda el último estado pedido, con una cola de un valor y `xQueueOverwrite`. Esa sobrescritura vale solo para la marca. Las escrituras de D12 (alta y revocación) no pueden perderse ni sobrescribirse y deben devolver su resultado (`STORAGE_FAILED`), así que si comparten la tarea usan una petición con respuesta, no esa cola. Se mide en la placa cuánto dura hoy `settings_set_session_marker`. Riesgo aceptado: un corte de energía entre pedir y escribir la marca deja la sesión como `idle` en lugar de `interrupted`. 3) Un toque que **empezó** con una confirmación pendiente le pertenece a esa confirmación: si se suelta tarde se ignora y nunca inicia estudio. Vale también para las confirmaciones de emparejamiento de D12. Ninguna confirmación pendiente termina la sesión. | Mantener pulsado para terminar (ya se usa para pedir la voz); triple toque; dejar `nvs_commit` en el ciclo sin medirlo; conservar el comportamiento actual del toque tardío. | T04 (#8), con tests Unity nuevos en `firmware/test`; `contracts/ESTUDIO_Y_EVENTOS.md`; T02 (#5) por el espacio de confirmación compartido. | Walther, 28-11-2026 |
| D15 | Los tests del paso 2 de T02 (PR #50) mostraron cinco huecos en `EMPAREJAMIENTO.md`: dónde guarda la app la huella fijada y la dirección; qué responde `offer.create` sin red; el instante exacto de la retención de 30 000 ms; el cuerpo del 401; y qué hace el cliente con su plazo local `expiresAt`. | 1) La credencial va en `pairing/<device_id>` y un registro con huella, host, puerto, `client_id` y `client_kind` va en `pairing/<device_id>/pin`, ambos en `SecretStore`. Se escribe primero `/pin`; sin los dos alias, el dispositivo no cuenta como emparejado. La huella nunca se reemplaza, y la revocación recibida borra los alias solo tras dos 401 seguidos. 2) `offer.create` sin `host` se rechaza con `NETWORK_REQUIRED`, después de comprobar `ALREADY_PAIRED`. 3) El resultado se retiene mientras `now_ms < final_at_ms + 30 000`, contado desde que la placa fija el resultado. 4) El 401 es un cuerpo único de forma v1, con `request_id:null`, sin eco ni campos de la ruta, igual para credencial ausente, desconocida o revocada. 5) El cliente no envía la primera petición con el plazo local vencido. Tras un 202 repite hasta recibir 200 o un rechazo, con tope de 20 000 ms desde la primera petición. Si se pierde el 200 del único cliente, la recuperación es el restablecimiento físico (riesgo aceptado). | Guardar la huella en un archivo o en Room sin protección (otro proceso podría sustituirla); emitir la oferta con `host` nulo; un 401 con cuerpo vacío o distinto según la causa; cortar las repeticiones al vencer `expiresAt` en lugar de dejar que decida la placa. | T02 (#5), tests del PR #50 y pasos 3 y 4; `contracts/EMPAREJAMIENTO.md`. | Walther, 28-11-2026 (encargó resolverlos) |
| D16 | El login local de T05 usa `PBKDF2WithHmacSHA256`, que Android ofrece solo desde la API 26, y minSdk era 24. En Android 7.x la app no podría crear el usuario ni iniciar sesión, y como el control del dispositivo exige sesión, quedaría inutilizable. | Subir minSdk a **26** (Android 8.0) en `gradle/libs.versions.toml`, compartido por `androidApp` y `shared`. Los teléfonos del equipo usan Android 14. | Mantener minSdk 24 e implementar PBKDF2 propio sobre `HmacSHA256` para las API 24 y 25: es criptografía propia que el plan pide evitar, y no tiene pruebas en esas versiones. | T05 (#9) y PR #58; indicador 29 de `EVA2.md`; `docs/equipo/ENTORNOS.md`. | Walther, 28-11-2026 |

## Decisiones del 1 de diciembre de 2026

| ID | Problema | Decisión | Alternativas descartadas | Afecta | Aprobación |
|---|---|---|---|---|---|
| D17 | La revisión D10 de #70 dejó abierto qué `request_id` responde la placa si rechaza el cuerpo antes de poder leer el identificador, por ejemplo por un error léxico. | Si la placa no pudo leer un `request_id` válido, responde `request_id: null`. Si lo leyó y el UUID es válido, lo devuelve aunque rechace el resto del cuerpo (#70). | Intentar recuperar el identificador de un cuerpo inválido, que obliga a analizar datos no validados. | `firmware/main/authority.c`, `contracts/PROTOCOLO_INICIAL.md`, T03 (#6). | Walther, 01-12-2026 |
| D18 | Contrato: qué responde un reintento de otra época que todavía está en la caché de idempotencia (`STALE_EPOCH` o `STALE_SEQUENCE`). | La referencia es `DeviceAuthority` de Kotlin: la placa y el simulador siguen su orden de validación y su precedencia entre secuencia y época. Las pruebas de conformidad lo comprueban. | Fijar otra precedencia solo en la placa, que haría divergir las dos implementaciones. | T01 (#4), T03 (#6), `:simulator:conformance`. | Walther, 01-12-2026 |
| D19 | D13 deja abiertos el intercambio de identidades entre las apps y los esquemas de la réplica hacia Windows. | **Recorte declarado para esta entrega:** la réplica D13 queda implementada como almacenamiento y protocolo, sin envío por red (#71). El indicador 22 se presenta con la prueba sintética del protocolo y declara la falta del envío por red en la LAN. | Habilitar ahora el alta por huella entre las apps y el envío por la LAN: suma riesgo sin tiempo para probarlo en los dos Android. | #28, indicador 22 de `EVA2.md`, OpenSpec `03-study-sync`. | Walther, 01-12-2026 |
| D20 | `contracts/ESTUDIO_Y_EVENTOS.md` tenía tres puntos «pendientes de decidir con T03». | 1) Las órdenes de estudio, `config.set` y `alert.set` usan el mismo `POST /v1/commands`. 2) La placa asocia su `operation_id` interno al `request_id` y responde con este último. 3) Una orden que espera el toque se cancela cuando vence o se libera el permiso de control. | Rutas propias por orden; conservar la orden pendiente sin permiso vigente. | T03 (#6), T04 (#8), V02 (#10). | Walther, 01-12-2026 |
| D21 | Walther tiene el hardware, y la cuota de Codex termina tras una última ventana de 5 h. | Walther ejecuta las pruebas de hardware y de banco: H01, T04 en placa, E02–E09, consumo y el recorrido con los dos Android. Codex hace tres frentes finales: órdenes de estudio en la placa, pantallas de la app con el simulador y alta por USB en Windows. Winderson se encarga de las capturas del mockup, las guías de instalación (R01), la usabilidad (V03) y de prestar el Galaxy para las fichas. Maximiliano se encarga de la metodología de consumo, la revisión de seguridad Q02, la tabla de pruebas y el guion de la demo. La entrega es en recuperación. | Mantener el banco en manos de Maximiliano sin acceso al hardware. | #7, #8, #15, #16, #17, #18, #19, #29, #30. | Walther, 01-12-2026 |

## Riesgos abiertos

- **30-11-2026, cuenta local (T02/T05).** Falta definir un restablecimiento autenticado si se pierde de forma irreversible el registro protegido o su clave. En ese caso, la app conserva los datos, indica que se requiere recuperación y bloquea el acceso y el alta de otra cuenta. Queda por acordar cómo comprobar que quien solicita el restablecimiento es el titular. [PR #63](https://github.com/wmrDev/agentic-iot-pet/pull/63)
