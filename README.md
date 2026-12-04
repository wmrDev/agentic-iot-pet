# Pet agéntico IoT

Asistente físico de escritorio con una cara en pantalla OLED, contacto táctil, medición de intensidad de ruido, sonidos breves y acompañamiento de estudio. Una ESP32-S3 es el cuerpo y funciona sola; una app Android (o Windows) la consulta y la controla por Wi-Fi local.

Este README es la entrega de la **Evaluación 13 (EVA2) de Aplicaciones Móviles para IoT** (Aplicación Android + Hardware Microcontrolador). Según lo relatado por Walther el 26-11, el profesor aprobó adaptar la pauta con equivalencias funcionales (aún sin respaldo escrito); la correspondencia indicador por indicador está en [docs/entrega/EVA2.md](docs/entrega/EVA2.md). Entrega objetivo del proyecto: 16 de diciembre de 2026. Repositorio: https://github.com/wmrDev/agentic-iot-pet

> **Corte de producto: 240b91f (PR #57–#77); documentación al 04-12 (`45ecf5e`).** Android y Windows tienen acceso local, pantalla de conexión, emparejamiento con huella fijada, reconexión y un panel con lectura, historial, umbral, aviso manual o automático y temporizador de estudio. La app de Windows hace el alta por USB y muestra el QR. El firmware sirve HTTPS, expresión, órdenes de estudio, umbral y aviso con confirmación en el TTP223, y eventos. Room y la sincronización incremental disponen de pruebas propias. La instalación física previa corresponde a la APK inicial y los registros de placa corresponden a banco. La prueba integrada Android↔placa sigue **NO EJECUTADA**. [Matriz EVA2](docs/entrega/EVA2.md).

## 1. Integrantes y problema

| Integrante | GitHub | Responsabilidad principal |
|---|---|---|
| Walther | [`wmrDev`](https://github.com/wmrDev) | Líder; app Android/KMP, contrato de mensajes e informe. En esta entrega también el banco y las pruebas físicas, porque tiene el hardware (D21) |
| Winderson | [`WindersonCastrillo`](https://github.com/WindersonCastrillo) | Interfaz (mockup, pantallas), capturas, guías de instalación y usabilidad |
| Maximiliano | [`MaxisotooH`](https://github.com/MaxisotooH) | Revisión de seguridad (Q02), metodología de consumo, tabla de pruebas y guion de la demo (D21) |

**Problema.** Al estudiar en un escritorio cuesta notar cuánto ruido hay alrededor y mantener un ritmo de trabajo. El Pet acompaña el estudio y reacciona al ruido cercano: mide la intensidad relativa del sonido con un micrófono, muestra una expresión en su pantalla y emite un aviso cuando se supera un umbral. Desde el teléfono se consulta la lectura y el historial, se ajusta el umbral y se activa o apaga el aviso. Los cambios protegidos requieren confirmar con un toque físico.

**Requisitos que guían el diseño** ([diseño aprobado el 17-11-2026](docs/superpowers/specs/2026-11-17-diseno-software.md)):

- La placa es autónoma: el modo automático (detección de ruido, expresión, sonidos) sigue funcionando si se corta el enlace.
- Un solo centro de control a la vez, con permiso temporal que vence (Android por defecto; Windows puede relevarlo).
- Privacidad: el INMP441 solo calcula un nivel relativo local; **no se guarda ni se transmite audio**.
- Sin nube propia, broker público ni servicios pagados en la base. La IA por API es opcional y no forma parte de esta entrega.

**Hardware:** ESP32-S3 SuperMini, OLED 128×64 (familia SH1106), sensor táctil TTP223, micrófono I2S INMP441, LED y amplificador MAX98357A con parlante.

## 2. Herramientas y bibliotecas, y por qué

Versiones tomadas de [ENTORNOS.md](docs/equipo/ENTORNOS.md) y [gradle/libs.versions.toml](gradle/libs.versions.toml).

| Herramienta / biblioteca | Versión | Por qué |
|---|---|---|
| Kotlin Multiplatform | Kotlin 2.2.21 | Un solo módulo `apps/shared` con el protocolo y la lógica de autoridad, usado por Android, Windows y el simulador; el contrato se prueba una vez |
| Compose Multiplatform + Material 3 | 1.9.3 / 1.9.0 | Interfaz compartida entre Android y Windows |
| Android Gradle Plugin / Gradle | 8.11.1 / 8.13 (Wrapper) | Compilación reproducible desde un clon limpio, sin instalar Gradle global |
| Android SDK | minSdk 26, compileSdk 36, targetSdk 36 | Cubre los dos teléfonos de prueba (INFINIX con Android 14 y Galaxy S24 Ultra con Android 16) |
| kotlinx.serialization (JSON) | 1.7.3 | Análisis del JSON del contrato; la validación estricta se añade encima, en `ProtocolCodec` |
| kotlinx.coroutines | 1.8.1 | Exclusión mutua y pruebas con reloj simulado |
| androidx.activity-compose | 1.10.1 | Actividad Android que aloja la interfaz Compose |
| ESP-IDF | 5.5.6 (Xtensa GCC 14.2.0, CMake 3.30.2, Ninja 1.12.1) | Da acceso a Wi-Fi, TLS e I2S/GPIO del ESP32-S3; el diseño lo prefiere a un sketch simple por el servidor HTTPS y los periféricos |
| Unity (tests del firmware) | incluido en ESP-IDF | Pruebas de lógica del firmware; ejecutadas en QEMU para varios frentes; pendientes en la placa |
| GitHub Actions | `windows-2025` e imagen `espressif/idf:v5.5.6` | Compila Gradle y los tres proyectos de firmware en cada PR |
| OpenSpec | n/a | Cambios y escenarios sincronizados con los issues ([guía](docs/equipo/OPENSPEC_GITHUB.md)) |

Room 2.8.4, SQLite bundled 2.6.2 y KSP 2.3.5 sostienen el historial. El cliente HTTPS usa la comprobación SPKI del transporte JVM compartido. [Versiones fijadas](gradle/libs.versions.toml) · [Comandos](docs/equipo/ENTORNOS.md#comandos-de-t00).

## 3. Conexión inalámbrica elegida

**Elección: Wi-Fi de la red local con HTTPS y mensajes JSON** ([contrato](contracts/PROTOCOLO_INICIAL.md)). La placa actúa como servidor; el teléfono o el PC son clientes en la misma red.

| Criterio | Wi-Fi local + HTTPS (elegido) | BLE | MQTT |
|---|---|---|---|
| **Distancia** | Cubre el escritorio y la habitación mientras haya cobertura del router, sin línea de vista | Pocos metros: suficiente para un escritorio, pero sensible a obstáculos y al teléfono guardado | Igual que Wi-Fi, más un broker |
| **Consumo** | Mayor que BLE, porque la radio Wi-Fi gasta más. Aceptable porque la placa va alimentada por USB en el escritorio | El menor de los tres | Igual que Wi-Fi, más el del broker |
| **Estabilidad** | Peticiones y respuestas con reintento idempotente; una caída del enlace no detiene la placa | Emparejamiento y reconexión en Android varían según fabricante y ahorro de batería | Añade un punto de falla (el broker); no se usará un broker público |
| **Encaje** | TLS 1.2+ con huella fijada; el mismo protocolo para Android y Windows; sin permisos de Bluetooth | GATT y permisos distintos por plataforma | Exige un broker y credenciales extra que no hay motivo para operar |

**Por qué se descartan.** BLE reduciría el consumo, pero obligaría a un segundo protocolo para Windows y a manejar permisos y reconexión de Bluetooth, sin ventaja clara para un objeto de escritorio alimentado por USB. MQTT añade un broker que operar y proteger cuando el sistema solo tiene dos extremos; el diseño dice no incorporarlo sin demostrar que es necesario.

Distancia, consumo y estabilidad se compararon como decisiones de diseño. Quedan por medir en banco el consumo con DT-830B y la estabilidad del enlace con ambos Android. [Plan de consumo](docs/pruebas/eva02/CONSUMO.md) · [Fichas E09–E11](docs/pruebas/eva02/FICHAS.md).

## 4. Formato de mensajes

Los mensajes son JSON UTF-8 versionados (`"version": 1`) sobre HTTPS, con `Authorization: Bearer <credencial>` y UUID canónicos en minúsculas. Una orden mide como máximo 1.024 bytes. Especificación completa: [contracts/PROTOCOLO_INICIAL.md](contracts/PROTOCOLO_INICIAL.md). Los datos de los ejemplos son ficticios.

### Lectura de estado: `GET /v1/state`

Respuesta 200 ([contracts/examples/state.json](contracts/examples/state.json)):

```json
{
  "version": 1,
  "boot_id": "33333333-3333-4333-8333-333333333333",
  "expression": "idle",
  "owner_client_id": "22222222-2222-4222-8222-222222222222",
  "lease_epoch": 1,
  "lease_remaining_ms": 6000,
  "uptime_ms": 1000
}
```

`lease_epoch` identifica el permiso de control vigente y `lease_remaining_ms` lo que le queda. `uptime_ms` es un reloj monotónico, no una fecha.

### Comando: `POST /v1/commands`

Petición ([contracts/examples/command-expression.json](contracts/examples/command-expression.json)):

```json
{
  "version": 1,
  "request_id": "11111111-1111-4111-8111-111111111111",
  "client_id": "22222222-2222-4222-8222-222222222222",
  "boot_id": "33333333-3333-4333-8333-333333333333",
  "lease_epoch": 1,
  "sequence": 2,
  "action": "expression.set",
  "params": {"expression": "happy", "duration_ms": 1000}
}
```

Respuesta con el **ACK de estado aplicado** ([reply-expression.json](contracts/examples/reply-expression.json)): la placa responde con el estado resultante, no solo con la recepción de los bytes.

```json
{
  "version": 1,
  "request_id": "11111111-1111-4111-8111-111111111111",
  "status": "applied",
  "code": null,
  "state": {
    "version": 1,
    "boot_id": "33333333-3333-4333-8333-333333333333",
    "expression": "happy",
    "owner_client_id": "22222222-2222-4222-8222-222222222222",
    "lease_epoch": 1,
    "lease_remaining_ms": 5900,
    "uptime_ms": 1100
  }
}
```

Un rechazo trae `status: "rejected"`, `state: null` y un `code` estable (`INVALID_MESSAGE`, `UNAUTHENTICATED`, `NOT_OWNER`, `STALE_EPOCH`, `BUSY`, `LEASE_EXPIRED`…). El permiso se adquiere, renueva y libera con `POST /v1/control/acquire`, `/renew` y `/release`.

> **Estado:** los ejemplos pasan en la simulación de T01. El cliente y el firmware implementan las rutas v1 y las órdenes de estudio, umbral y aviso de [ESTUDIO_Y_EVENTOS](contracts/ESTUDIO_Y_EVENTOS.md); los cambios protegidos responden 202 `pending_confirmation` hasta el toque. La aplicación física de las órdenes y el ACK desde Android siguen pendientes. [T01](docs/pruebas/resultados/2026-11-26-T01-contrato.md) · [Banco de órdenes](docs/pruebas/resultados/2026-11-30-fw-ordenes.md).

### Equivalencia con la «comunicación serial» de la pauta

La guía original supone una conexión serial entre el teléfono y el microcontrolador. Aquí el mismo papel lo cumple el enlace Wi-Fi/HTTPS, con la equivalencia que el profesor aprobó:

| Pauta (serial) | Equivalente en este proyecto |
|---|---|
| Android envía un comando al microcontrolador | `POST /v1/commands` con `request_id`, `sequence` y `lease_epoch` |
| El microcontrolador devuelve lectura y confirmación | `GET /v1/state` y la respuesta `applied` o `rejected` del comando |
| Trama de bytes con validación del formato | JSON versionado con validación estricta (`ProtocolCodec`) |
| Se pierde la conexión serial | Se corta el Wi-Fi: la placa sigue en modo automático y la app reintenta con el mismo `request_id` |

El único canal serie real es el USB de diagnóstico y de aprovisionamiento inicial ([EMPAREJAMIENTO.md](contracts/EMPAREJAMIENTO.md)).

## 5. Medidas de seguridad

| Medida | Dónde | Estado |
|---|---|---|
| Login local con PBKDF2-HMAC-SHA256 y sal | [LocalLogin](apps/shared/src/commonMain/kotlin/pet/auth/LocalLogin.kt) | Tests JVM en [#58](docs/pruebas/resultados/2026-11-29-T05-login-local.md); interfaz de acceso integrada en la app, sin probar en teléfono (E02). Límite: el bloqueo tras 5 fallos se reinicia al cerrar la app (Q02 H3) |
| Credenciales y huella protegidas y respaldo Android desactivado | [AndroidSecretStore](apps/shared/src/androidMain/kotlin/pet/security/AndroidSecretStore.kt), [WindowsSecretStore](apps/shared/src/desktopMain/kotlin/pet/security/WindowsSecretStore.kt) y [manifest](apps/androidApp/src/main/AndroidManifest.xml) | DPAPI probada en Windows; Keystore compilado, pendiente en Android. [#63](docs/pruebas/resultados/2026-11-30-t02-stores.md) |
| HTTPS con TLS 1.2+ e identidad SPKI SHA-256 fijada | [Contrato](contracts/EMPAREJAMIENTO.md), [identidad firmware](firmware/main/identity.c) y [DeviceClient](apps/shared/src/commonMain/kotlin/pet/device/DeviceClient.kt) | Cliente probado con HTTPS loopback y rechazo antes de HTTP con pin incorrecto. [#64](docs/pruebas/resultados/2026-11-30-t03-client-sim.md) |
| Alta con oferta de un uso, confirmación física y credencial revocable por cliente | [Contrato](contracts/EMPAREJAMIENTO.md), [pairing.c](firmware/main/pairing.c) y [PairingClient](apps/shared/src/commonMain/kotlin/pet/pairing/PairingClient.kt) | Simulación en Kotlin/QEMU; banco USB, alta, toque y revocación pendientes. [#66](docs/pruebas/resultados/2026-11-30-fw-emparejamiento.md) |
| Autenticación y control exclusivo, con época, secuencia e idempotencia | [DeviceAuthority](apps/shared/src/commonMain/kotlin/pet/control/DeviceAuthority.kt) y [authority.c](firmware/main/authority.c) | Tests Kotlin y QEMU. Una orden v1 aplicada devuelve el estado lógico. [#70](docs/pruebas/resultados/2026-11-30-fw-ordenes.md) |
| Formato estricto, límites y rechazos de transporte | [ProtocolCodec](apps/shared/src/commonMain/kotlin/pet/protocol/ProtocolCodec.kt), [api.c](firmware/main/api.c) y [contrato v1](contracts/PROTOCOLO_INICIAL.md) | Simulación HTTPS/QEMU y compilación; conformidad física pendiente. [#67](docs/pruebas/resultados/2026-11-30-sim-conformance.md) · [#70](docs/pruebas/resultados/2026-11-30-fw-ordenes.md) |
| Rangos de configuración y toque para cambios protegidos | [settings.c](firmware/main/settings.c), [pet_state.c](firmware/main/pet_state.c) y [pet_app.c](firmware/main/pet_app.c) | Órdenes por HTTPS con validación completa antes de efectos y confirmación en el TTP223, probadas en QEMU; banco y recorrido desde la app pendientes. [T04/D14](docs/pruebas/resultados/2026-11-30-t04-d14.md) · [#77](docs/pruebas/resultados/2026-12-01-fw-estudio.md) |
| Solo intensidad relativa y exclusión de secretos de los registros | [sensors.c](firmware/main/sensors.c), [contratos](contracts/EMPAREJAMIENTO.md), [UsbProvisioner](apps/shared/src/desktopMain/kotlin/pet/provisioning/UsbProvisioner.kt) y [AGENTS.md](AGENTS.md) | Inspección de código y contrato. La contraseña Wi-Fi del alta por USB no pasa por `String` ni por registros, y se borra al enviarla ([#75](docs/pruebas/resultados/2026-12-01-usb-alta.md)). INMP441 pendiente tras el fallo de SCK en [H01](docs/pruebas/resultados/2026-11-28-H01-inmp441.md) |

La [revisión de seguridad Q02](docs/pruebas/Q02-revision-seguridad.md) ([#16](https://github.com/wmrDev/agentic-iot-pet/issues/16)) se hizo por inspección de código; las comprobaciones físicas E02 y E08 siguen pendientes.

**Límites conocidos con acceso físico a la placa:** la partición `pet_secure` no está cifrada, así que quien lea la flash por USB obtiene la clave TLS y la contraseña Wi-Fi (H1); sostener el sensor al arrancar permite cambiar la red por USB (H2); y el restablecimiento físico del contrato aún no existe en el firmware (H4).

## 6. Tabla de pruebas

Estados: **PASÓ EN HARDWARE**, **PASÓ EN SIMULADOR**, **TEST AUTOMÁTICO** (tests JVM o Unity sin hardware), **COMPILA** (solo compilación), **FALLÓ** y **NO EJECUTADA**. Una prueba integrada (Android real con la placa real) solo puede quedar «PASÓ EN HARDWARE» si usó la ESP32-S3 real; ninguna se ha ejecutado. Las fichas de la jornada EVA_02 ([FICHAS.md](docs/pruebas/eva02/FICHAS.md)) E02 a E12 están sin ejecutar y aún no tienen registro propio (solo E01 tiene el suyo); al ejecutarse, cada una generará el suyo en `docs/pruebas/resultados/`.

| Prueba | Qué se verifica | Estado | Registro o ficha |
|---|---|---|---|
| **Login** | Acceso correcto, rechazo de contraseña incorrecta, sin sesión no se ve el estado | **TEST AUTOMÁTICO** en JVM; E02 **NO EJECUTADA** | [Login](docs/pruebas/resultados/2026-11-29-T05-login-local.md) · ficha [E02](docs/pruebas/eva02/FICHAS.md) |
| **Lecturas** | Lectura actual y guardada en Room | **TEST AUTOMÁTICO** de Room y eventos; E03 **NO EJECUTADA** | [Room](docs/pruebas/resultados/2026-11-30-t05-room.md) · [eventos](docs/pruebas/resultados/2026-11-30-sync-impl.md) · ficha [E03](docs/pruebas/eva02/FICHAS.md) |
| Lecturas: formato del estado | `state.json` se decodifica y se codifica | **PASÓ EN SIMULADOR** | [Registro T01](docs/pruebas/resultados/2026-11-26-T01-contrato.md) |
| **Comandos con ACK** | Orden `expression.set` aplicada y respuesta `applied` correlacionada | **PASÓ EN SIMULADOR** (HTTPS/QEMU). Con la placa: **NO EJECUTADA** | [Órdenes #70](docs/pruebas/resultados/2026-11-30-fw-ordenes.md) · ficha [E07](docs/pruebas/eva02/FICHAS.md) |
| **Umbral y aviso** | `config.set` y `alert.set` esperan el toque (202), se aplican con él y se cancelan sin él; el panel muestra «Confirma en la mascota» | **PASÓ EN SIMULADOR** (105 pruebas Unity en QEMU; 145 de escritorio y 19 del simulador). Con la placa: **NO EJECUTADA** | [Firmware #77](docs/pruebas/resultados/2026-12-01-fw-estudio.md) · [panel #76](docs/pruebas/resultados/2026-12-01-app-panel.md) · fichas [E04–E06](docs/pruebas/eva02/FICHAS.md) |
| **Alta por USB** | Wi-Fi y oferta por USB desde Windows y QR escaneado por Android | **TEST AUTOMÁTICO** con puerto serie falso. Con la placa: **NO EJECUTADA** | [Alta por USB #75](docs/pruebas/resultados/2026-12-01-usb-alta.md) |
| **Rechazo 401** | Sin credencial: código `UNAUTHENTICATED` (HTTP 401 según el contrato) y sin datos | Simulado: **PASÓ EN SIMULADOR**. Con la placa: **NO EJECUTADA** | [Registro T01](docs/pruebas/resultados/2026-11-26-T01-contrato.md) · ficha [E08](docs/pruebas/eva02/FICHAS.md) |
| **Rechazo 409** | Códigos del contrato con HTTP 409: `BUSY`, `STALE_*`, `LEASE_EXPIRED`, `ID_CONFLICT` sin segundo efecto | Simulado: **PASÓ EN SIMULADOR** (un propietario y un `BUSY` en adquisiciones concurrentes; permiso vencido a 6.000 ms). Con la placa: **NO EJECUTADA** | [Registro T01](docs/pruebas/resultados/2026-11-26-T01-contrato.md) · ficha [E08](docs/pruebas/eva02/FICHAS.md) |
| **Reconexión** | Corte de Wi-Fi, placa autónoma, recuperación de lecturas sin duplicados | **TEST AUTOMÁTICO** del presentador; E09 **NO EJECUTADA** | [Reconexión #72](docs/pruebas/resultados/2026-11-30-reconexion.md) · ficha [E09](docs/pruebas/eva02/FICHAS.md) |
| **Dos dispositivos** · instalación | Misma APK en INFINIX (Android 14) y Galaxy S24 Ultra (Android 16) | **PASÓ EN HARDWARE** (solo Android; Galaxy informado por el equipo, sin captura de esa jornada) | [E01 del 28-11](docs/pruebas/resultados/2026-11-28-EVA02-E01-infinix-galaxy.md) · [INFINIX](docs/pruebas/resultados/2026-11-26-T00-base-aplicaciones.md) · [Galaxy](docs/pruebas/resultados/2026-11-26-E01-galaxy.md) |
| **Dos dispositivos** · funciones con la placa | Login, lecturas, comandos y rechazos en ambos teléfonos | **NO EJECUTADA** | Fichas E02 a E09 |
| **Banco** · placa sola | Arranque y puerto USB estable (tras cargar el firmware la app no arrancó hasta reconectar el USB, según el registro) | **PASÓ EN HARDWARE** | [T00 USB, 28-11](docs/pruebas/resultados/2026-11-28-T00-prueba-usb.md) |
| **Banco** · TTP223 y LED | Toque simple, doble y sostenido | **PASÓ EN HARDWARE** | [H01 TTP223 y LED](docs/pruebas/resultados/2026-11-28-H01-ttp223-led.md) |
| **Banco** · OLED SH1106 | Pantalla a 100 y 400 kHz | **PASÓ EN HARDWARE** | [H01 OLED](docs/pruebas/resultados/2026-11-28-H01-oled.md) |
| **Banco** · cara parpadeando | Demo de la expresión en la OLED | **PASÓ EN HARDWARE** (demo de banco) | [H01 parpadeo](docs/pruebas/resultados/2026-11-28-H01-oled-parpadeo.md) |
| **Banco** · micrófono INMP441 | Nivel relativo con silencio y palmadas | **FALLÓ** (estación 2.3 sin aprobar; diagnóstico en curso) | [H01 INMP441](docs/pruebas/resultados/2026-11-28-H01-inmp441.md) |
| Firmware principal | Lógica autónoma y tests Unity | **COMPILA** y **PASÓ EN SIMULADOR** en QEMU (105 pruebas Unity en #77); banco **NO EJECUTADO** | [T04/D14](docs/pruebas/resultados/2026-11-30-t04-d14.md) · [#77](docs/pruebas/resultados/2026-12-01-fw-estudio.md) · [T04 en placa](docs/pruebas/T04_PLACA.md) |
| Mockup de la interfaz | Login, lecturas, umbral, aviso y estados de error | **PASÓ EN SIMULADOR** (20/20 en navegador); OLED físico: **NO EJECUTADA** | [V01](docs/pruebas/resultados/2026-11-27-V01-mockup.md) |
| Consumo de placa y teléfono | Corriente por modo | **NO EJECUTADA** (montaje seguro con DT-830B por confirmar) | [CONSUMO.md](docs/pruebas/eva02/CONSUMO.md) · fichas E10 y E11 |

Quedan pendientes la integración Android↔placa, la verificación TLS en la placa y las mediciones de consumo.

---

## Estado y navegación del proyecto

### Estado real

T00 dejó el Gradle Wrapper y el diagnóstico de USB comprobado en banco. T01 fijó el contrato y la autoridad simulada. T02 incorporó identidad, almacenes seguros y alta, y en 240b91f también el alta por USB desde Windows (#75). T03 añadió el cliente, el servidor, las órdenes v1 y la batería de conformidad. T04/D14 cuenta con lógica local y órdenes de estudio, umbral y aviso con confirmación física verificadas en QEMU (#77). T05 incorporó acceso local, Room y sincronización de eventos; V02 suma el panel de la app (#76); T06 aporta la reconexión. La réplica Android → Windows queda sin envío por red en esta entrega, como recorte declarado en D19. [Evidencia por nivel](docs/entrega/EVA2.md) · [Decisiones](docs/equipo/DECISIONES.md).

Según D21, Walther ejecuta el banco y la verificación en dos Android con la misma revisión, e integra el informe. Maximiliano prepara la revisión de seguridad, la metodología de consumo, la tabla de pruebas y el guion. Winderson prepara las capturas, las guías de instalación y presta el Galaxy. [Plan de banco](docs/pruebas/eva02/README.md) · [Guion](docs/entrega/GUION.md).

### Empieza aquí

1. Lee la [guía del equipo](docs/equipo/INICIO_EQUIPO.md) y asignen los roles A/B/C.
2. Consulta el [diseño aprobado](docs/superpowers/specs/2026-11-17-diseno-software.md).
3. Revisa el [plan por entregas](docs/superpowers/plans/2026-11-17-desarrollo-integrado.md) y el [corte EVA2](docs/entrega/EVA2.md).
4. Registra el entorno siguiendo [ENTORNOS.md](docs/equipo/ENTORNOS.md).
5. Para el banco, sigue las [fichas E02–E09](docs/pruebas/eva02/FICHAS.md). Para el informe y la demo, sigue el [issue #30](https://github.com/wmrDev/agentic-iot-pet/issues/30).

### Documentación canónica

| Documento | Contenido |
|---|---|
| [Plan ejecutable](docs/superpowers/plans/2026-11-17-desarrollo-integrado.md) | Dependencias, tareas, interfaces, archivos y pruebas |
| [Contrato inicial](contracts/PROTOCOLO_INICIAL.md) | HTTPS, identidad, control y primera orden de expresión |
| [Guía del equipo](docs/equipo/INICIO_EQUIPO.md) | Roles, ramas, revisión y uso de agentes |
| [Entornos](docs/equipo/ENTORNOS.md) | Inventario, instalaciones y verificaciones |
| [Decisiones](docs/equipo/DECISIONES.md) | Acuerdos y asuntos aún por resolver |
| [Inventario de hardware](docs/hardware/INVENTARIO.md) | Componentes y validación física |
| [Matriz de pruebas](docs/pruebas/MATRIZ.md) | P01–P19, pruebas adicionales y trazabilidad |
| [Guion de entrega](docs/entrega/GUION.md) | Demostración y preparación de evidencias |

### Organización

Un repositorio, una rama principal integrable y una rama por tarea. Cada integrante trabaja en su clon; cada PR lleva una revisión de código registrada, que puede hacer un agente, y nombra su issue con `Closes #N` o `Parte de #N`. Placa, aplicación y prueba forman parte de la misma entrega.

`AGENTS.md` contiene las reglas comunes; `CLAUDE.md` las importa. No necesitan instalar las habilidades particulares del autor del plan: las tareas incluyen sus pasos y verificaciones.

El diagnóstico ESP32-S3 (PRUEBA_USB) está en `firmware/`. El estado de verificación de T00 distingue cada plataforma y el banco físico. No se añaden carpetas vacías para aparentar implementación.

### Condiciones de funcionamiento

- Android y Windows son los destinos iniciales. Linux permite desarrollar componentes compatibles; la app Linux completa no está comprometida.
- La placa funciona localmente sin internet. El chat de lenguaje libre necesita un proveedor habilitado.
- La voz usa el micrófono del teléfono o computador; el INMP441 solo mide intensidad local.
- El parlante reproducirá sonidos breves mediante MAX98357A. La voz sintetizada es alcance ampliado.
- Un relevo abrupto mantiene el control local, pero pausa nuevas llamadas pagadas hasta conciliar el gasto.
- Pantalla, memoria, pines y coexistencia de micrófonos requieren pruebas reales.

Las limitaciones se registran; un resultado simulado nunca se presenta como prueba en hardware.

### Planificación compartida

[OpenSpec, responsabilidades, etiquetas y uso de GitHub](docs/equipo/OPENSPEC_GITHUB.md). Los issues y milestones se derivan de los cambios OpenSpec; el alcance opcional queda separado.

[Backlog publicado con responsables](docs/equipo/BACKLOG.md) · [Issues](https://github.com/wmrDev/agentic-iot-pet/issues) · [Milestones](https://github.com/wmrDev/agentic-iot-pet/milestones).
