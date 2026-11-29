# Pet agéntico IoT

Asistente físico de escritorio con una cara en pantalla OLED, contacto táctil, medición de intensidad de ruido, sonidos breves y acompañamiento de estudio. Una ESP32-S3 es el cuerpo y funciona sola; una app Android (o Windows) la consulta y la controla por Wi-Fi local.

Este README es la entrega de la **Evaluación 13 (EVA2) de Aplicaciones Móviles para IoT** (Aplicación Android + Hardware Microcontrolador). Según lo relatado por Walther el 26-11, el profesor aprobó adaptar la pauta con equivalencias funcionales (aún sin respaldo escrito); la correspondencia indicador por indicador está en [docs/entrega/EVA2.md](docs/entrega/EVA2.md). Entrega objetivo del proyecto: 16 de diciembre de 2026. Repositorio: https://github.com/wmrDev/agentic-iot-pet

> **Lectura honesta del estado (28-11-2026).** Lo que existe y se ha ejecutado: el contrato JSON con su lógica de autoridad (simulación en Kotlin), la APK de bienvenida instalada en dos teléfonos y cuatro estaciones de banco con la placa. **Todavía no existe el enlace Android–ESP32-S3**: no hay servidor HTTPS en el firmware, ni login, ni cliente de red en la app. Por eso ninguna prueba integrada se ha ejecutado. Las secciones 4 y 5 distinguen lo implementado, lo especificado y lo pendiente; ningún resultado simulado se presenta como prueba en hardware.

## 1. Integrantes y problema

| Integrante | GitHub | Responsabilidad principal |
|---|---|---|
| Walther | [`wmrDev`](https://github.com/wmrDev) | Líder; app Android/KMP, contrato de mensajes e informe |
| Winderson | [`WindersonCastrillo`](https://github.com/WindersonCastrillo) | Interfaz (mockup, pantallas) y montaje del hardware |
| Maximiliano | [`MaxisotooH`](https://github.com/MaxisotooH) | Banco y pruebas físicas |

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
| Android SDK | minSdk 24, compileSdk 36, targetSdk 36 | Cubre los dos teléfonos de prueba (INFINIX con Android 14 y Galaxy S24 Ultra con Android 16) |
| kotlinx.serialization (JSON) | 1.7.3 | Análisis del JSON del contrato; la validación estricta se añade encima, en `ProtocolCodec` |
| kotlinx.coroutines | 1.8.1 | Exclusión mutua y pruebas con reloj simulado |
| androidx.activity-compose | 1.10.1 | Actividad Android que aloja la interfaz Compose |
| ESP-IDF | 5.5.6 (Xtensa GCC 14.2.0, CMake 3.30.2, Ninja 1.12.1) | Da acceso a Wi-Fi, TLS e I2S/GPIO del ESP32-S3; el diseño lo prefiere a un sketch simple por el servidor HTTPS y los periféricos |
| Unity (tests del firmware) | incluido en ESP-IDF | Pruebas de lógica del firmware; hoy solo se compilan, no se han ejecutado en la placa |
| GitHub Actions | `windows-2025` e imagen `espressif/idf:v5.5.6` | Compila Gradle y los tres proyectos de firmware en cada PR |
| OpenSpec | n/a | Cambios y escenarios sincronizados con los issues ([guía](docs/equipo/OPENSPEC_GITHUB.md)) |

**Pendiente de fijar:** Room/SQLite/KSP para el historial (T05, aún sin código) y la biblioteca HTTP/TLS del cliente. Comandos para compilar y probar: [ENTORNOS.md](docs/equipo/ENTORNOS.md#comandos-de-t00).

## 3. Conexión inalámbrica elegida

**Elección: Wi-Fi de la red local con HTTPS y mensajes JSON** ([contrato](contracts/PROTOCOLO_INICIAL.md)). La placa actúa como servidor; el teléfono o el PC son clientes en la misma red.

| Criterio | Wi-Fi local + HTTPS (elegido) | BLE | MQTT |
|---|---|---|---|
| **Distancia** | Cubre el escritorio y la habitación mientras haya cobertura del router, sin línea de vista | Pocos metros: suficiente para un escritorio, pero sensible a obstáculos y al teléfono guardado | Igual que Wi-Fi, más un broker |
| **Consumo** | Mayor que BLE, porque la radio Wi-Fi gasta más. Aceptable porque la placa va alimentada por USB en el escritorio | El menor de los tres | Igual que Wi-Fi, más el del broker |
| **Estabilidad** | Peticiones y respuestas con reintento idempotente; una caída del enlace no detiene la placa | Emparejamiento y reconexión en Android varían según fabricante y ahorro de batería | Añade un punto de falla (el broker); no se usará un broker público |
| **Encaje** | TLS 1.2+ con huella fijada; el mismo protocolo para Android y Windows; sin permisos de Bluetooth | GATT y permisos distintos por plataforma | Exige un broker y credenciales extra que no hay motivo para operar |

**Por qué se descartan.** BLE reduciría el consumo, pero obligaría a un segundo protocolo para Windows y a manejar permisos y reconexión de Bluetooth, sin ventaja clara para un objeto de escritorio alimentado por USB. MQTT añade un broker que operar y proteger cuando el sistema solo tiene dos extremos; el diseño dice no incorporarlo sin demostrar que es necesario.

**Aclaración de honestidad.** La comparación de distancia, consumo y estabilidad es un **razonamiento de diseño**, no una medición. **El consumo todavía no está medido**: el [plan de consumo](docs/pruebas/eva02/CONSUMO.md) y las fichas E10 y E11 están NO EJECUTADAS, y aún no se eligió el instrumento. Tampoco se probó la estabilidad, porque el enlace no existe todavía (sección 6). Esas mediciones podrán confirmar o corregir esta elección.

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

> **Estado:** estos ejemplos se decodifican y recorren el flujo simulado de T01 ([registro](docs/pruebas/resultados/2026-11-26-T01-contrato.md)). **Aún no hay servidor HTTPS en la placa ni cliente en la app** que los intercambien.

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

Leyenda: **IMPLEMENTADO** = hay código en el repositorio, con la prueba que se indica; **ESPECIFICADO** = descrito en un contrato aprobado, sin código; **PENDIENTE** = ni código ni contrato cerrado.

| Medida | Dónde | Estado |
|---|---|---|
| Autenticar antes de revelar nada | `DeviceAuthority.handle` ([DeviceAuthority.kt](apps/shared/src/commonMain/kotlin/pet/control/DeviceAuthority.kt)): sin `principal` devuelve `UNAUTHENTICATED` antes de validar el mensaje | IMPLEMENTADO (simulación, caso `authenticationPrecedesMessageValidity`) |
| Un cliente no puede suplantar a otro | `DeviceAuthority.handle`: `principal.clientId != header.clientId` → `CLIENT_MISMATCH` | IMPLEMENTADO (simulación) |
| Autoridad exclusiva con permiso temporal (6.000 ms) y época | `DeviceAuthority.apply`, `LEASE_DURATION_MS`; códigos `BUSY`, `NOT_OWNER`, `STALE_EPOCH`, `LEASE_EXPIRED` | IMPLEMENTADO (simulación) |
| Rechazar arranque y secuencia antiguos (anti-repetición) | `DeviceAuthority.handle`: `STALE_BOOT` y `highestSequence` → `STALE_SEQUENCE` | IMPLEMENTADO (simulación) |
| Idempotencia: la repetición exacta no vuelve a aplicar; el mismo ID con otro contenido se rechaza | `DeviceAuthority.retry` (`ID_CONFLICT`); caché de 64 respuestas por cliente (`MAX_REPLIES`) | IMPLEMENTADO (simulación) |
| Atomicidad ante peticiones concurrentes | `DeviceAuthority` serializa con un `Mutex` | IMPLEMENTADO en Kotlin (simulación); la placa aún no lo tiene |
| Validación estricta del JSON: claves repetidas, propiedades desconocidas, tamaño máximo, enteros sin signo ni exponente | `ProtocolCodec.readObject`, `rejectDuplicateKeys`, `MAX_REQUEST_BYTES` ([ProtocolCodec.kt](apps/shared/src/commonMain/kotlin/pet/protocol/ProtocolCodec.kt)) | IMPLEMENTADO en Kotlin (simulación); no hay validación equivalente en la placa |
| Rangos de configuración en la placa (umbral, volumen, duración de estudio) | `settings_valid` ([settings.c](firmware/main/settings.c)) | IMPLEMENTADO; tests Unity compilados, **no ejecutados en la placa** |
| Confirmación física con toque para cambios protegidos; se cancela si cambia la época | `pet_request_confirmation`, `pet_on_epoch_change`, `CONFIRMATION_TIMEOUT_MS` = 15 s ([pet_state.c](firmware/main/pet_state.c), constante en [pet_state.h](firmware/main/pet_state.h)) | IMPLEMENTADO como lógica local; tests solo compilados; ninguna red la activa |
| Sin audio persistido ni transmitido: solo un nivel relativo | Cálculo del nivel RMS en [sensors.c](firmware/main/sensors.c) | IMPLEMENTADO en el firmware; el micrófono no está aprobado en banco (sección 6) |
| Sin respaldo de datos de la app | `android:allowBackup="false"` en [AndroidManifest.xml](apps/androidApp/src/main/AndroidManifest.xml) | IMPLEMENTADO (la app aún no guarda datos) |
| TLS 1.2+ con identidad por **huella SHA-256**, sin aceptar cualquier certificado ni usar los del sistema | [EMPAREJAMIENTO.md](contracts/EMPAREJAMIENTO.md), «Identidad del dispositivo y TLS» (aprobado en D12) | ESPECIFICADO; no hay servidor ni cliente TLS |
| Credencial portadora por cliente, vinculada a su `client_id` y revocable; máximo 4 clientes | [EMPAREJAMIENTO.md](contracts/EMPAREJAMIENTO.md), «Alta» y «Revocación» | ESPECIFICADO |
| Alta con secreto de un solo uso (32 bytes aleatorios, 60 s), guardado como SHA-256 y comparado en tiempo constante, más toque físico | [EMPAREJAMIENTO.md](contracts/EMPAREJAMIENTO.md), «Oferta» y «Alta» | ESPECIFICADO |
| No registrar el encabezado `Authorization` ni secretos; claves de proveedores fuera de la placa | [PROTOCOLO_INICIAL.md](contracts/PROTOCOLO_INICIAL.md) y [AGENTS.md](AGENTS.md) | ESPECIFICADO (regla de trabajo; aún no hay código de red que lo ponga a prueba) |
| Login local con contraseña verificada por **PBKDF2 con sal**, sin guardar la contraseña recuperable; clave protegida por Keystore | [Diseño, acceso local](docs/superpowers/specs/2026-11-17-diseno-software.md) y [plan, T05](docs/superpowers/plans/2026-11-17-desarrollo-integrado.md) (`LocalLogin.verify`) | **PENDIENTE**: no existe `LocalLogin` ni pantalla de login |
| Rechazo de `Content-Type` y UTF-8 inválidos (415) | Capa de transporte de T02/T03 | **PENDIENTE** |

Para cerrar la seguridad faltan el servidor y el cliente TLS con huella (T02/T03), el login con PBKDF2 (T05) y la revisión de seguridad ([#16](https://github.com/wmrDev/agentic-iot-pet/issues/16)). Hasta entonces las pruebas de rechazo existen solo en simulación.

## 6. Tabla de pruebas

Estados: **PASÓ EN HARDWARE**, **PASÓ EN SIMULADOR**, **COMPILA** (solo compilación), **FALLÓ** y **NO EJECUTADA**. Una prueba integrada (Android real con la placa real) solo puede quedar «PASÓ EN HARDWARE» si usó la ESP32-S3 real; ninguna se ha ejecutado. Las fichas de la jornada EVA_02 ([FICHAS.md](docs/pruebas/eva02/FICHAS.md)) E02 a E12 están sin ejecutar y aún no tienen registro propio (solo E01 tiene el suyo); al ejecutarse, cada una generará el suyo en `docs/pruebas/resultados/`.

| Prueba | Qué se verifica | Estado | Registro o ficha |
|---|---|---|---|
| **Login** | Acceso correcto, rechazo de contraseña incorrecta, sin sesión no se ve el estado | **NO EJECUTADA** (no hay login implementado) | Ficha [E02](docs/pruebas/eva02/FICHAS.md) |
| **Lecturas** | Lectura actual y guardada en Room | **NO EJECUTADA** (sin enlace ni Room) | Ficha [E03](docs/pruebas/eva02/FICHAS.md) |
| Lecturas: formato del estado | `state.json` se decodifica y se codifica | **PASÓ EN SIMULADOR** | [Registro T01](docs/pruebas/resultados/2026-11-26-T01-contrato.md) |
| **Comandos con ACK** | Orden `expression.set` aplicada y respuesta `applied` correlacionada | Simulado: **PASÓ EN SIMULADOR** (21 casos de autoridad y JSON, 0 fallos). Con la placa: **NO EJECUTADA** | [Registro T01](docs/pruebas/resultados/2026-11-26-T01-contrato.md) · ficha [E07](docs/pruebas/eva02/FICHAS.md) |
| **Rechazo 401** | Sin credencial: código `UNAUTHENTICATED` (HTTP 401 según el contrato) y sin datos | Simulado: **PASÓ EN SIMULADOR**. Con la placa: **NO EJECUTADA** | [Registro T01](docs/pruebas/resultados/2026-11-26-T01-contrato.md) · ficha [E08](docs/pruebas/eva02/FICHAS.md) |
| **Rechazo 409** | Códigos del contrato con HTTP 409: `BUSY`, `STALE_*`, `LEASE_EXPIRED`, `ID_CONFLICT` sin segundo efecto | Simulado: **PASÓ EN SIMULADOR** (un propietario y un `BUSY` en adquisiciones concurrentes; permiso vencido a 6.000 ms). Con la placa: **NO EJECUTADA** | [Registro T01](docs/pruebas/resultados/2026-11-26-T01-contrato.md) · ficha [E08](docs/pruebas/eva02/FICHAS.md) |
| **Reconexión** | Corte de Wi-Fi, placa autónoma, recuperación de lecturas sin duplicados | **NO EJECUTADA** (sin enlace ni reconexión en la app) | Ficha [E09](docs/pruebas/eva02/FICHAS.md) |
| **Dos dispositivos** · instalación | Misma APK en INFINIX (Android 14) y Galaxy S24 Ultra (Android 16) | **PASÓ EN HARDWARE** (solo Android; Galaxy informado por el equipo, sin captura de esa jornada) | [E01 del 28-11](docs/pruebas/resultados/2026-11-28-EVA02-E01-infinix-galaxy.md) · [INFINIX](docs/pruebas/resultados/2026-11-26-T00-base-aplicaciones.md) · [Galaxy](docs/pruebas/resultados/2026-11-26-E01-galaxy.md) |
| **Dos dispositivos** · funciones con la placa | Login, lecturas, comandos y rechazos en ambos teléfonos | **NO EJECUTADA** | Fichas E02 a E09 |
| **Banco** · placa sola | Arranque y puerto USB estable (tras cargar el firmware la app no arrancó hasta reconectar el USB, según el registro) | **PASÓ EN HARDWARE** | [T00 USB, 28-11](docs/pruebas/resultados/2026-11-28-T00-prueba-usb.md) |
| **Banco** · TTP223 y LED | Toque simple, doble y sostenido | **PASÓ EN HARDWARE** | [H01 TTP223 y LED](docs/pruebas/resultados/2026-11-28-H01-ttp223-led.md) |
| **Banco** · OLED SH1106 | Pantalla a 100 y 400 kHz | **PASÓ EN HARDWARE** | [H01 OLED](docs/pruebas/resultados/2026-11-28-H01-oled.md) |
| **Banco** · cara parpadeando | Demo de la expresión en la OLED | **PASÓ EN HARDWARE** (demo de banco) | [H01 parpadeo](docs/pruebas/resultados/2026-11-28-H01-oled-parpadeo.md) |
| **Banco** · micrófono INMP441 | Nivel relativo con silencio y palmadas | **FALLÓ** (estación 2.3 sin aprobar; diagnóstico en curso) | [H01 INMP441](docs/pruebas/resultados/2026-11-28-H01-inmp441.md) |
| Firmware principal | Lógica autónoma y tests Unity | **COMPILA**; **NO EJECUTADA** en la placa | [Compilación, 27-11](docs/pruebas/resultados/2026-11-27-compilacion-firmware-maximiliano.md) · [T04 en placa](docs/pruebas/T04_PLACA.md) |
| Mockup de la interfaz | Login, lecturas, umbral, aviso y estados de error | **PASÓ EN SIMULADOR** (20/20 en navegador); OLED físico: **NO EJECUTADA** | [V01](docs/pruebas/resultados/2026-11-27-V01-mockup.md) |
| Consumo de placa y teléfono | Corriente por modo | **NO EJECUTADA** (sin instrumento elegido) | [CONSUMO.md](docs/pruebas/eva02/CONSUMO.md) · fichas E10 y E11 |

**Lo que estas pruebas no demuestran:** que Android y la placa se comuniquen, que la seguridad TLS funcione ni que el consumo sea aceptable.

---

## Estado y navegación del proyecto

### Estado real

El diseño inicial fue aprobado el **17 de noviembre de 2026**. T00 incorpora una pantalla compartida de bienvenida para Android y Windows, un arranque de consola para el simulador, el Gradle Wrapper y un firmware mínimo de diagnóstico USB (`firmware/`, PRUEBA_USB) que compila para ESP32-S3 y **se cargó en la placa el 28-11-2026 con USB estable** ([registro](docs/pruebas/resultados/2026-11-28-T00-prueba-usb.md)). [Entornos y comandos](docs/equipo/ENTORNOS.md) · [Traspaso](docs/equipo/TRASPASO.md).

T01 verifica en Kotlin el contrato JSON y el permiso temporal de control con un reloj simulado. [Resultados de T01](docs/pruebas/resultados/2026-11-26-T01-contrato.md).

Repositorio compartido: https://github.com/wmrDev/agentic-iot-pet. La preparación de OpenSpec y GitHub no implementa funciones de producto ni implica llamadas de IA pagadas.

### Empieza aquí

1. Lee la [guía del equipo](docs/equipo/INICIO_EQUIPO.md) y asignen los roles A/B/C.
2. Consulta el [diseño aprobado](docs/superpowers/specs/2026-11-17-diseno-software.md).
3. Revisa el [plan por entregas](docs/superpowers/plans/2026-11-17-desarrollo-integrado.md). La primera tarea es T00; T00-V comprueba pronto los riesgos de voz.
4. Registra el entorno siguiendo [ENTORNOS.md](docs/equipo/ENTORNOS.md).
5. Abre Claude o Codex en esta carpeta y asigna **una tarea identificada**, con sus límites y verificación.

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
