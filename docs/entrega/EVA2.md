# Evaluación 2 del Pet agéntico IoT

**Evaluación:** Evaluación 13, Sumativa, Aplicación Android + Hardware Microcontrolador. La terna gestiona el calendario.

**Equipo:** Walther, Maximiliano y Winderson. Walther confirmó el 26 de noviembre que el profesor aprobó la terna, la sustitución del prototipo simulado de EVA1 por el Pet agéntico IoT y la adaptación de la pauta mediante equivalencias funcionales.

## Recorrido propuesto

El Pet acompaña el estudio y reacciona al ruido cerca del escritorio. Android permite consultar la intensidad relativa del sonido y el historial, ajustar el umbral y controlar un aviso. La ESP32-S3 ejecuta el modo automático aunque se corte el enlace. El INMP441 aporta una medida relativa de intensidad y el TTP223 sirve para confirmar físicamente los cambios protegidos.

1. Iniciar sesión y conectar el Android a la ESP32-S3 por Wi-Fi local con HTTPS e identidad verificada.
2. Mostrar una lectura actual y una anterior guardada en Room. Registrar el mismo flujo en un segundo Android, con modelo y versión.
3. Cambiar el umbral y encender o apagar el aviso. Mostrar la solicitud, el toque de confirmación, la respuesta de la placa y el estado aplicado.
4. Cortar Wi-Fi con la placa encendida. Observar el modo automático, la señalización de la desconexión y la recuperación de lecturas tras la reconexión.
5. Mostrar un intento rechazado sin efecto y explicar cómo se protegen las credenciales y los datos.

## Requisitos originales y equivalencias base

La pauta oficial (Evaluación 13) toma el prototipo de la EVA1 y reemplaza el **segundo microcontrolador** por una **app Android en Kotlin** que lo monitorea y lo controla de forma segura:
- **La app:** login con usuario y contraseña; conexión por Bluetooth, Wi-Fi o MQTT justificada; lecturas guardadas y consultables; comandos de umbral y de actuador manual; al menos dos Android.
- **El microcontrolador:** modo automático, comunicación en ambos sentidos, y validación y confirmación de cada comando.
- **Seguridad ISO 27400:** credenciales que no se guardan en texto plano, control de acceso y conexión o comandos protegidos.

Se entrega un enlace a un repositorio público que compile, con un README que tenga integrantes y problema, herramientas, enlace elegido, formato de mensajes (un ejemplo de lectura y uno de comando), medidas de seguridad con su ubicación en el código y tabla de pruebas. Se cierra con una demostración en clase. Los documentos docentes completos se conservan fuera de Git.

| Concepto de la pauta | Equivalente en el Pet |
|---|---|
| Sensor | INMP441: nivel relativo de ruido, procesado en la placa, sin guardar ni enviar audio. En el contrato es `sound_level` (de 0 a 1, no dB; [ESTUDIO_Y_EVENTOS](../../contracts/ESTUDIO_Y_EVENTOS.md)). El firmware de banco informa `rms` y `peak` |
| Actuador | Aviso: LED, sonido por el MAX98357A y expresión en la OLED |
| Umbral y modo automático | Umbral de ruido y reacción autónoma con sesión de estudio (T04) |
| Segundo microcontrolador de la EVA1 | App Android (y Windows) |
| «Comunicación serial» | Wi-Fi local con HTTPS y JSON. Las lecturas son el estado (`GET /v1/state`) y la telemetría (`GET /v1/telemetry/samples`, con `sound_level`); los comandos son las rutas de control y de órdenes. El USB serie se usa solo para el aprovisionamiento y el banco |
| Checksum | Integridad de TLS más análisis estricto del JSON (tamaños, campos y duplicados) |
| Comando firmado y contador anti-repetición | Credencial por cliente sobre TLS con huella fijada, más época, secuencia e idempotencia por `request_id` (T01) |
| Rechazos 401 y 409 | `UNAUTHENTICATED` (401) y `STALE_SEQUENCE` / `STALE_EPOCH` (409) |
| Confirmación del comando | Respuesta `applied` / `rejected` y, en cambios protegidos, toque en el TTP223 dentro de 15 s |
| Login con SQLite | Login local con verificador PBKDF2 (diseño, sección 8) e historial en Room |
| Dos dispositivos (dos emuladores en Hertzbench) | INFINIX ZERO 30 (Android 14) y Galaxy S24 Ultra (Android 16), físicos |
| Login: SQLite, Firebase o API (a justificar) | Login local sin nube, porque el Pet debe funcionar sin Internet y no se agregan servicios propios. Así lo pide el diseño |
| Evidencia de Hertzbench (`.ino`, `eva2.yaml`, `RESULT: PASS`) | Firmware ESP-IDF en `firmware/`, simulador y tests en CI (`.github/workflows/build.yml`), más registros de placa real en `docs/pruebas/resultados/` |
| Contingencia: la app muestra «Reconectando» y reintenta | La placa sigue en modo automático. La app indica que no hay conexión y reintenta con espera creciente (T06 #11, #28) |
| Escenario emulado | Simulador del proyecto y tests compartidos, más la placa real |
| Trabajo en dupla | Terna aprobada por el profesor (26-11) |

## Matriz de evidencia

Corte de producto: [main en b467621](https://github.com/wmrDev/agentic-iot-pet/commit/b467621631c1cfb22d928e5f6e18258e78c7be51), con los PR #57–#72 unidos. La numeración y el puntaje máximo siguen los 29 indicadores de la rúbrica. La evidencia de cada frente se atribuye a su revisión original.

**Niveles.** CI/compilación verifica que se genera el artefacto. Test automático cubre lógica o almacenamiento en el entorno indicado. Simulación cubre loopback HTTPS, navegador o QEMU. Banco usa la placa con sus periféricos, sin depender de la app Android. La instalación física solo Android y la documentación se indican aparte. **Pruebas integradas Android↔placa ejecutadas: ninguna.**

| N.º | Pts | Indicador resumido | Equivalencia en el Pet | Evidencia disponible | Nivel de evidencia | Pendiente y responsable |
|---|---|---|---|---|---|---|
| 1 | 1,8 | Delimitar el problema y los dispositivos | Acompañamiento de estudio y reacción al ruido con Android y ESP32-S3. | [README](../../README.md) y [diseño](../superpowers/specs/2026-11-17-diseno-software.md). | Documentación | Diagrama y problema en R02 · Walther |
| 2 | 1,8 | Definir las funciones que atienden el problema | Acceso, conexión, lecturas, historial, umbral, aviso y continuidad local. | [Diseño](../superpowers/specs/2026-11-17-diseno-software.md), [conexión #69](https://github.com/wmrDev/agentic-iot-pet/pull/69) y [fichas](../pruebas/eva02/FICHAS.md). | Documentación · simulación de conexión | Explicitar funciones disponibles y pendientes en R02 · Walther |
| 3 | 3 | Fundamentar las herramientas de desarrollo Android | Kotlin/Compose, Gradle Wrapper y ESP-IDF para la placa. | [Versiones y comandos](../equipo/ENTORNOS.md), [workflow de CI](../../.github/workflows/build.yml). | Documentación · CI/compilación | Incorporar la justificación al informe · Walther |
| 4 | 1,8 | Presentar la propuesta y obtener comentarios | Propuesta del Pet y equivalencias de la terna. | Aprobación comunicada por Walther el 26-11, consignada arriba. | Documentación testimonial | Obtener respaldo escrito y registrar comentarios · Walther |
| 5 | 1,8 | Comparar alcance, gasto y estabilidad del enlace | Wi-Fi local con HTTPS frente a BLE y MQTT. | [Comparación en README](../../README.md#3-conexión-inalámbrica-elegida) y [conformidad #67](../pruebas/resultados/2026-11-30-sim-conformance.md). | Documentación · simulación HTTPS | Registrar alcance del montaje, estabilidad y consumo E09–E11 · Maximiliano |
| 6 | 3 | Diseñar un mockup con navegación, control y datos | Vistas del Pet y flujo EVA_02 con datos de muestra. | [V01](../pruebas/resultados/2026-11-27-V01-mockup.md), 20/20 en navegador; [cara en OLED](../pruebas/resultados/2026-11-28-H01-oled-parpadeo.md). | Simulación · banco de OLED | Capturas móviles del recorrido y sus estados · Winderson |
| 7 | 1,8 | Revisar interfaz y acceso con el docente | Validación del mockup y del flujo de inicio de sesión. | Sin evidencia docente registrada. | Sin evidencia | Registrar revisión y cambios · Winderson y Walther |
| 8 | 1,8 | Construir y organizar la app Kotlin | Módulos Android, escritorio y código compartido. | [Instalación E01](../pruebas/resultados/2026-11-28-EVA02-E01-infinix-galaxy.md) de la APK inicial; [build #72](../pruebas/resultados/2026-11-30-reconexion.md). | Física, solo Android (APK inicial) · CI/compilación | Instalar la APK funcional identificada en ambos Android · Maximiliano |
| 9 | 1,8 | Configurar los permisos de conexión y recursos | INTERNET para HTTPS y cámara a demanda para QR con pegado alternativo. | [Manifest](../../apps/androidApp/src/main/AndroidManifest.xml), [registro #69](../pruebas/resultados/2026-11-30-app-conexion.md). | Inspección documental · CI/compilación | Probar concesión, denegación y alternativa en ambos Android · Maximiliano y Winderson |
| 10 | 1,8 | Proteger credenciales y restringir acceso según la pauta ISO | PBKDF2 con sal, protección local y credencial por cliente. | [Login #58](../pruebas/resultados/2026-11-29-T05-login-local.md), [almacenes #63](../pruebas/resultados/2026-11-30-t02-stores.md) con DPAPI nativa en Windows y compilación de Keystore en Android. | Test automático · CI/compilación | Verificar Keystore y acceso en E02/E08 · Maximiliano y Walther |
| 11 | 3 | Probar acceso, comunicación y manejo de datos | Tests de inicio de sesión, órdenes, validación y eventos. | [T02](../pruebas/resultados/2026-11-29-T02-tests-verde.md), [órdenes #70](../pruebas/resultados/2026-11-30-fw-ordenes.md) y [sync #71](../pruebas/resultados/2026-11-30-sync-impl.md). | Test automático · simulación HTTPS/QEMU | Ejecutar E02–E09 y registrar los fallos · Maximiliano |
| 12 | 1,8 | Demostrar el enlace y los datos en clase | Recorrido de Android con el Pet físico. | [Arranque USB](../pruebas/resultados/2026-11-28-T00-prueba-usb.md), [TTP223/LED](../pruebas/resultados/2026-11-28-H01-ttp223-led.md) y [OLED](../pruebas/resultados/2026-11-28-H01-oled.md). | Banco de componentes | Ensayar y presentar con evidencia integrada · los tres, coordina Walther |
| 13 | 1,8 | Explicar el proyecto y sus decisiones técnicas | Arquitectura, contrato, elecciones y responsabilidades. | [README](../../README.md), [decisiones](../equipo/DECISIONES.md) y [guion](GUION.md). | Documentación | Completar informe y ensayar explicación cruzada · Walther y equipo |
| 14 | 3 | Mostrar las protecciones e integridad implementadas | Huella SPKI en TLS, 401 uniforme y almacenamiento protegido. | [Identidad #62](../pruebas/resultados/2026-11-30-fw-identidad-https.md), [cliente #64](../pruebas/resultados/2026-11-30-t03-client-sim.md) y [almacenes #63](../pruebas/resultados/2026-11-30-t02-stores.md). Las 5 pruebas Unity preexistentes que fallaron en las revisiones de #62 y #66 quedaron resueltas: [#70](../pruebas/resultados/2026-11-30-fw-ordenes.md) registra 93 de 93 en QEMU tras la revisión D10. | Simulación TLS/QEMU · test automático | E08 en hardware y revisión Q02 · Maximiliano y Walther |
| 15 | 1,8 | Responder al docente e incorporar ajustes | Preguntas de la demo y cambios acordados. | Sin registro de la demo. | Sin evidencia | Registrar respuestas y ajustes · Walther y equipo |
| 16 | 1,8 | Comprobar el envío seguro de órdenes | HTTPS verificado, permiso temporal, secuencia y reintento exacto. | [Cliente #64](../pruebas/resultados/2026-11-30-t03-client-sim.md) y [autoridad #70](../pruebas/resultados/2026-11-30-fw-ordenes.md). | Simulación HTTPS/QEMU · test automático | Repetir contra placa y practicar E07/E08 · Maximiliano |
| 17 | 1,8 | Comprobar integridad de codificación y recepción | JSON estricto, límites y respuestas correlacionadas. | [T01](../pruebas/resultados/2026-11-26-T01-contrato.md), [conformidad #67](../pruebas/resultados/2026-11-30-sim-conformance.md), [validación #70](../pruebas/resultados/2026-11-30-fw-ordenes.md). | Test automático · simulación HTTPS/QEMU | Conformidad contra ESP32-S3 y E08 · Maximiliano |
| 18 | 1,8 | Recuperar automáticamente una conexión perdida | Sondeo en primer plano, reintentos y dirección alternativa con el pin guardado. | [Reconexión #72](../pruebas/resultados/2026-11-30-reconexion.md). | Test automático · simulación TLS | E09 en ambos Android con cronología observada · Maximiliano |
| 19 | 3 | Evaluar almacenamiento temporal en ambos extremos | Room y ventana RAM de eventos en la placa. | [Room #68](../pruebas/resultados/2026-11-30-t05-room.md) y [eventos #71](../pruebas/resultados/2026-11-30-sync-impl.md). | Test automático en JVM · simulación QEMU | E03/E09 con eventos, cursores y brechas; verificar flujo de muestras cuando esté disponible · Maximiliano y Walther |
| 20 | 1,8 | Enviar instrucciones desde Android | Cliente Wi-Fi/HTTPS para control y órdenes v1. | [DeviceClient #64](../pruebas/resultados/2026-11-30-t03-client-sim.md). | Simulación HTTPS · CI/compilación Android | Demostrar emisión desde Android en E07 cuando exista el flujo de control · Walther y Maximiliano |
| 21 | 1,8 | Recibir respuestas y lecturas en Android | Estado autenticado, ACK correlacionado y consumo de eventos. | [Conexión #69](../pruebas/resultados/2026-11-30-app-conexion.md) y [sync #71](../pruebas/resultados/2026-11-30-sync-impl.md). | Simulación HTTPS · test automático | Verificar estado, lectura y ACK en E03/E07 · Maximiliano y Walther |
| 22 | 2,4 | Retener datos y sincronizarlos al recuperar enlace | Cola durable y réplica local Windows con confirmación. | [D13 #61](../pruebas/resultados/2026-11-30-d13-sync-spec.md) y [implementación parcial #71](../pruebas/resultados/2026-11-30-sync-impl.md). | Documentación · test automático/simulación | Acordar identidades y esquemas; mantener la réplica de producción deshabilitada hasta cerrar D13 · Walther |
| 23 | 1,8 | Emitir información desde el microcontrolador | HTTPS devuelve estado, ACK y páginas de eventos. | [HTTPS #62](../pruebas/resultados/2026-11-30-fw-identidad-https.md), [eventos #71](../pruebas/resultados/2026-11-30-sync-impl.md). | CI/compilación · simulación QEMU de lógica | Registrar emisión en placa y recepción en Android E03/E07 · Maximiliano |
| 24 | 1,8 | Recibir instrucciones en el microcontrolador | Validación y aplicación de órdenes v1 en la ESP32-S3. | [Órdenes #70](../pruebas/resultados/2026-11-30-fw-ordenes.md) y [T04/D14 #65](../pruebas/resultados/2026-11-30-t04-d14.md). | CI/compilación · simulación QEMU | Banco de expresión/OLED; E04–E08 cuando corresponda · Maximiliano y Walther |
| 25 | 3 | Evaluar consumo de placa y móvil | Corriente de placa por modo y observación de batería Android. | [Plan de consumo](../pruebas/eva02/CONSUMO.md) e [inventario DT-830B](../hardware/INVENTARIO.md). | Documentación (medición pendiente) | Confirmar montaje seguro y medir E10/E11 · Maximiliano |
| 26 | 1,8 | Verificar la seguridad del enlace según los controles ISO aplicables | TLS con pin SPKI, autenticación y rechazo antes de HTTP con otro pin. | [Contrato](../../contracts/EMPAREJAMIENTO.md), [conformidad #67](../pruebas/resultados/2026-11-30-sim-conformance.md). | Documentación · simulación TLS | Verificar con ESP32-S3 y revisar Q02 · Maximiliano y Walther |
| 27 | 1,8 | Evaluar privacidad durante la conexión | Solo nivel relativo, sin audio bruto; almacenes protegidos y sin respaldo Android. | [Sensores](../../firmware/main/sensors.c), [manifest](../../apps/androidApp/src/main/AndroidManifest.xml), [pruebas #63](../pruebas/resultados/2026-11-30-t02-stores.md). | Inspección documental · test automático Windows | Revisar datos y logs saneados en el recorrido integrado · Walther y Maximiliano |
| 28 | 1,8 | Mantener el servicio ante fallos de comunicación | Autonomía local y recuperación de conexión e historial. | [T04/D14 #65](../pruebas/resultados/2026-11-30-t04-d14.md), [sync #71](../pruebas/resultados/2026-11-30-sync-impl.md) y [reconexión #72](../pruebas/resultados/2026-11-30-reconexion.md). | Test automático · simulación QEMU/HTTPS | Corte alimentado de cinco minutos y recuperación E09 · Maximiliano |
| 29 | 1,8 | Comprobar compatibilidad de versiones y arquitecturas | INFINIX ZERO 30 5G Android 14 y Galaxy S24 Ultra Android 16. | [E01 del 28-11](../pruebas/resultados/2026-11-28-EVA02-E01-infinix-galaxy.md), APK inicial 18ed965. Galaxy informado por el equipo, con SHA-256 instalado sin verificar. | Física, solo Android | Registrar API y ABI y repetir con la APK de entrega y E02–E09 · Maximiliano con Walther y Winderson |

## Paquete de entrega

- Enlace para Moodle con README de integrantes, problema, herramientas, red, formato de mensajes, seguridad y tabla de pruebas.
- Proyecto Android y firmware ESP-IDF identificados por revisión, instrucciones de compilación y APK de la demo si está disponible.
- Evidencia con fecha, entorno, revisión, resultado observado y responsable. Mantener separados los registros físicos, los del simulador y los casos pendientes.
- Guion y reparto de la explicación. Confirmar repositorio de entrega y formato final de evidencia con Walther.

Referencias locales. [Plan integrado](../superpowers/plans/2026-11-17-desarrollo-integrado.md), [contrato inicial](../../contracts/PROTOCOLO_INICIAL.md), [matriz de pruebas](../pruebas/MATRIZ.md), [guion general](GUION.md) y [R02](../../openspec/changes/06-delivery/tasks.md).

## Pendientes consolidados

### Banco y recorrido integrado · Maximiliano

- Recuperar el INMP441: en H01 no llegó reloj a SCK del módulo. Comprobar el MAX98357A con parlante y completar T04/D14 en placa, incluidos gestos, sonido, ciclo y persistencia NVS. [INMP441](../pruebas/resultados/2026-11-28-H01-inmp441.md) · [T04 en placa](../pruebas/T04_PLACA.md).
- Aprovisionar por USB y validar emparejamiento, identidad TLS, revocación y rechazos. Ejecutar conformidad v1 contra la ESP32-S3, órdenes y expresión visible en OLED. [Emparejamiento](../pruebas/resultados/2026-11-30-fw-emparejamiento.md) · [Conformidad](../pruebas/T03-conformidad.md) · [Órdenes](../pruebas/resultados/2026-11-30-fw-ordenes.md).
- Ejecutar el corte de cinco minutos con placa alimentada, registrar eventos/brechas y comprobar reconexión, pausa/reanudación y dirección alternativa. Repetir E02–E09 con ambos Android y la misma APK/imagen de firmware. [Fichas](../pruebas/eva02/FICHAS.md).
- Confirmar escala de 10 A y montaje seguro en serie con el DT-830B; registrar consumo por modo, fuente y escala, y observación de batería de ambos Android. [Inventario](../hardware/INVENTARIO.md) · [Consumo](../pruebas/eva02/CONSUMO.md).

### Decisiones abiertas · Walther

- ¿Debe la placa devolver un request_id cuando el rechazo léxico ocurre antes de que el analizador valide el UUID? Tomar null mientras siga abierta la decisión, sin mostrar la orden como aplicada. [#70](https://github.com/wmrDev/agentic-iot-pet/pull/70).
- ¿Qué canal y mensajes dan de alta las identidades Android/Windows, cómo se prueban posesión, revocación y rotación, y qué descubrimiento, límites, esquemas por tipo y cadencia se usarán? D13 también deja abierta la transición de rutas de eventos y la continuidad de revisiones, autoridad y marcas de borrado. Mantener la réplica de producción deshabilitada y los lotes de prueba sintéticos hasta acordarlo. [D13](../equipo/DECISIONES.md) · [Preguntas del contrato](../../contracts/SINCRONIZACION.md#preguntas-abiertas).
- ¿Un reintento exacto aún en caché de otra época debe devolver STALE_EPOCH o admite STALE_SEQUENCE? Exigir rechazo sin efecto y reservar la expectativa de STALE_EPOCH para la orden nueva con época antigua que usa el caso de conformidad. [#67](https://github.com/wmrDev/agentic-iot-pet/pull/67).

### Seguimientos D10

- #70 · Maximiliano mide latencia sin el log temporal de pila y registra por separado heap, mínimo de pila OLED y respuesta visual. [Revisión](https://github.com/wmrDev/agentic-iot-pet/pull/70).
- #71 · Walther revisa la cobertura de la ruta HTTP de eventos, coordinación de syncAfter con reconexión, error al repetir STALE_BOOT con el mismo boot_id, saturación silenciosa de eventos, precedencia de 413/415/400 entre placa y simulador y pruebas de transporte inestables. La fase roja del PR fue un fallo de compilación. Maximiliano verifica la ruta en banco. [Revisión](https://github.com/wmrDev/agentic-iot-pet/pull/71).
- #72 · Walther revisa restaurar la última dirección válida si falla su reemplazo y hacer visible un toque de emparejamiento ignorado durante un sondeo. Maximiliano mide el impacto del sondeo cada 10 s en estado conectado. Los reintentos son ilimitados por diseño. [Revisión](https://github.com/wmrDev/agentic-iot-pet/pull/72).

### Cierre académico

- Walther completa R02, integra la matriz, evidencia y límites en el informe, registra la validación docente y coordina el enlace y envío a Moodle. [R02 #19](https://github.com/wmrDev/agentic-iot-pet/issues/19) · [EVA_02 #30](https://github.com/wmrDev/agentic-iot-pet/issues/30).
- Winderson entrega capturas móviles del mockup con desconexión, espera de confirmación y éxito, y registra la revisión docente de interfaz y acceso con Walther. [V01 #3](https://github.com/wmrDev/agentic-iot-pet/issues/3).
- Los tres ensayan la demo y registran el reparto de explicación, revisión cruzada y retroalimentación. [Guion](GUION.md).
