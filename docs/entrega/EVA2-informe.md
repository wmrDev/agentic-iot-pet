# Informe de la Evaluación 2 · Pet agéntico IoT

**Borrador del 04-12-2026 para [R02 #19](https://github.com/wmrDev/agentic-iot-pet/issues/19).** Código de referencia: `main` en `45ecf5e`. Falta incorporar las pruebas con la placa, la validación docente, la revisión cruzada y el ensayo. La correspondencia con los 29 indicadores está en la [matriz](EVA2.md#matriz-de-evidencia).

- **Evaluación:** 13, sumativa, Aplicación Android + Hardware Microcontrolador.
- **Integrantes:** Walther (líder; app, contrato, informe y banco), Winderson (interfaz, capturas, guías y usabilidad) y Maximiliano (revisión de seguridad, metodología de consumo, tabla de pruebas y guion).
- **Repositorio:** https://github.com/wmrDev/agentic-iot-pet

## 1. Problema y solución

Al estudiar en un escritorio cuesta notar cuánto ruido hay alrededor y mantener un ritmo de trabajo. El Pet es un objeto de escritorio que acompaña el estudio: lleva el temporizador de la sesión, mide la intensidad relativa del sonido cercano, cambia la expresión de su cara y avisa cuando se supera un umbral. El teléfono sirve para consultar y ajustar; la placa funciona sin él.

```mermaid
flowchart LR
    subgraph Pet["Pet · ESP32-S3 SuperMini"]
        MIC[INMP441<br/>nivel de ruido] --> MCU[Lógica autónoma<br/>sesión, umbral, aviso]
        TOUCH[TTP223<br/>gestos y confirmación] --> MCU
        MCU --> OLED[OLED 128×64]
        MCU --> LED[LED]
        MCU --> AMP[MAX98357A<br/>y parlante]
    end
    AND[App Android<br/>acceso local, panel, Room] <-->|Wi-Fi local · HTTPS y JSON<br/>huella de clave fijada| MCU
    WIN[App Windows] <-->|mismo protocolo| MCU
    WIN -.->|USB: alta inicial<br/>Wi-Fi y primera oferta| MCU
```

El INMP441 falló en la primera prueba de banco y el MAX98357A todavía no se prueba (sección 6).

## 2. Funciones que atienden el problema

| Necesidad | Función | Dónde ocurre | Evidencia al 04-12 |
|---|---|---|---|
| Saber que solo el dueño controla el Pet | Login local, alta con toque físico y credencial por equipo | App y placa | Test automático y simulación |
| Mantener un ritmo de estudio | Sesión con temporizador: iniciar, pausar, reanudar y terminar | Placa (autónoma) y panel | Simulación (QEMU) |
| Notar el ruido | Nivel relativo, umbral ajustable y reacción de la mascota | Placa; lectura en el panel | Simulación; micrófono físico fallido |
| Revisar lo ocurrido | Historial en Room con brechas visibles | Android y Windows | Test automático (JVM) |
| Actuar sobre el aviso | Aviso manual o vuelta al modo automático, con confirmación | Panel y placa | Simulación |
| Seguir ante un corte | Modo automático en la placa y reconexión de la app | Placa y app | Test automático y simulación |

Quedan fuera de esta entrega la voz, el chat con IA, la cámara como sensor de la mascota y los avisos de agentes. La app sí usa la cámara del teléfono, solo para leer el QR del alta. La réplica Android → Windows tiene almacenamiento y protocolo, pero no envío por red ([D19](../equipo/DECISIONES.md)); el indicador 22 se presenta con la prueba sintética del protocolo ([#71](../pruebas/resultados/2026-11-30-sync-impl.md)).

## 3. Herramientas de desarrollo

Kotlin Multiplatform y Compose permiten escribir una vez el protocolo, la autoridad y la interfaz para Android y Windows, y probar el contrato en la JVM sin teléfono. Gradle con Wrapper hace reproducible la compilación desde un clon limpio. ESP-IDF da acceso al servidor HTTPS, TLS, Wi-Fi e I2S de la ESP32-S3, y sus pruebas Unity se ejecutan también en QEMU. GitHub Actions compila Gradle y los tres proyectos de firmware en cada PR. Versiones y motivo de cada una: [README, sección 2](../../README.md#2-herramientas-y-bibliotecas-y-por-qué).

## 4. Enlace elegido

Wi-Fi de la red local con HTTPS y JSON. BLE gastaría menos, pero pediría un segundo protocolo para Windows y manejar permisos y reconexión Bluetooth; MQTT agregaría un broker que operar y proteger para solo dos extremos. La comparación de distancia, consumo y estabilidad es de diseño; la medición en banco está pendiente. [Comparación completa](../../README.md#3-conexión-inalámbrica-elegida) · [formato de mensajes](../../README.md#4-formato-de-mensajes).

## 5. Seguridad y privacidad

La pauta pide seguridad según ISO 27400 con tres exigencias: credenciales sin texto plano, control de acceso y conexión o comandos protegidos. Se agregan los permisos de Android y la privacidad, que también evalúa la rúbrica (indicadores 9 y 27).

| Exigencia de la pauta | Medida |
|---|---|
| Credenciales sin texto plano | Contraseña como verificador PBKDF2-HMAC-SHA256 con sal; secretos de la app en Keystore (Android) o DPAPI (Windows); la placa guarda solo el SHA-256 de cada credencial |
| Control de acceso | Oferta de un uso, toque físico, credencial revocable por cliente (máximo 4) y un solo controlador a la vez con permiso que vence |
| Conexión protegida | TLS 1.2 o superior con huella SHA-256 de la clave fijada; con otra huella no se envía nada |
| Comandos protegidos | Época, secuencia e idempotencia; validación estricta antes de cualquier efecto; toque para cambiar umbral o aviso |
| Permisos de Android | Solo `INTERNET` para el HTTPS local y `CAMERA` pedida al tocar «Escanear», con pegado manual del código si se deniega |
| Privacidad | Solo intensidad relativa: no se guarda ni se transmite audio; respaldo de Android desactivado |

**Por qué login local y no SQLite remoto, Firebase o una API:** la pauta permite cualquiera, justificándolo. El Pet tiene que funcionar sin Internet y el proyecto no agrega servicios propios en la nube, así que el usuario y su verificador PBKDF2 viven en el propio equipo ([diseño, sección 8](../superpowers/specs/2026-11-17-diseno-software.md)).

Ubicación de cada medida en el código: [README, sección 5](../../README.md#5-medidas-de-seguridad). La [revisión Q02](../pruebas/Q02-revision-seguridad.md) contrastó esas medidas por inspección, sin placa ni teléfono.

### Límites de seguridad

El diseño supone que quien tiene la placa en la mano es de confianza.

| Hallazgo | Consecuencia | Tratamiento |
|---|---|---|
| H1: partición `pet_secure` sin cifrar | Quien lea la flash por USB obtiene la clave TLS y la contraseña Wi-Fi, y podría hacerse pasar por la placa | No se activa el cifrado en la placa de desarrollo por ser prácticamente irreversible; los respaldos de flash se tratan como secretos |
| H2: aprovisionamiento por gesto al arrancar | Con la placa en la mano se puede cambiar su red; no se pueden agregar clientes | Previsto en el contrato |
| H3: bloqueo del login en memoria | Cerrar la app permite otros 5 intentos | Aceptado en esta entrega; cada intento sigue costando 600 000 iteraciones |
| H4: sin restablecimiento físico en el firmware | Si se pierden todos los clientes hay que borrar la partición desde un PC | Procedimiento anotado en el [contrato](../../contracts/EMPAREJAMIENTO.md#aprovisionamiento-con-clientes-ya-emparejados-y-restablecimiento) |

## 6. Pruebas y resultados

La [tabla de pruebas](EVA2-tabla-pruebas.md) separa cada fila por nivel de evidencia. En resumen, al 04-12:

- **Probado en simulación o test automático:** contrato, login, emparejamiento, rechazos, órdenes con confirmación, historial, reconexión y autonomía.
- **Probado en banco:** placa sola, TTP223 con LED y OLED. El INMP441 **falló** porque no llegó reloj a SCK.
- **Probado en teléfonos sin la placa:** instalación de la APK inicial en el INFINIX ZERO 30 (Android 14) y el Galaxy S24 Ultra (Android 16, informado por el equipo sin verificar el SHA-256 instalado). En el Galaxy (SM-S928B, Android 16, arm64-v8a, comprobado por ADB con el SHA-256 de lo instalado) se probó además, con una variante de `48662cb`, el acceso local, la cámara denegada y el rechazo de una entrada inválida ([verificación](../pruebas/eva02/evidencia-sin-placa/verificacion.md)).
- **Integrado Android ↔ placa, parcial (09-12, en revisión en el PR #88):** con un Galaxy S24 Ultra y la placa se probó el emparejamiento con identidad verificada, el aviso manual y el retorno a automático con toque físico, una solicitud sin toque que no cambió el modo, y una sesión de estudio con pausa y reanudación. No son las fichas E01–E12 formales y no se probó el cambio de umbral ni el segundo teléfono.
- **Banco, 11-12 ([T04 en la placa](../pruebas/resultados/2026-12-11-T04-placa.md)):** los tests Unity pasaron en la placa real (105 tests, 0 fallos) y los gestos del TTP223 (toque, doble toque, mantener) cambiaron la sesión como se esperaba, sin ningún cliente de red. Una sesión terminó sola a los 25 min exactos (`phase=3`). El reinicio con sesión activa no se pudo observar (el USB pierde el log de arranque); queda NO EJECUTADA.
- **Enlace de red bloqueado el 11-12 ([registro](../pruebas/resultados/2026-12-11-red-placa-bloqueada.md)):** con el hotspot del INFINIX y con el router la placa asoció y obtuvo IP, pero no respondió a ping ni al puerto 443. Causa sin determinar; E02–E09 en el INFINIX quedan NO EJECUTADAS.
- **No ejecutado:** E02–E09 en el INFINIX, el MAX98357A y la medición de consumo (la [metodología](../pruebas/eva02/CONSUMO.md) con el DT-830B está lista). El INMP441 siguió sin entregar datos el 09-12 (causa sin determinar).
- **Observaciones de interfaz y OLED:** la OLED mostró ojos cortados con un error `I2C bus is still busy` en el log; el estado de la sesión no se refleja en la cara.

**Pendiente de completar con la sesión de hardware** ([hoja](2026-12-04-hoja-hardware.md)): resultados E02–E12, revisión e imagen probadas, consumo por modo y capturas del recorrido real.

## 7. Cómo se trabajó

Cada cambio entra por un PR ligado a su issue, con CI y una revisión registrada ([D10 y D11](../equipo/DECISIONES.md)). Parte del código y de las revisiones se hizo con agentes de IA (Claude y Codex); cada responsable debe poder explicar su solución. En la demo, cada integrante explica además un tema fuera de su foco ([guion](EVA2-guion-demo.md)).

## 8. Pendiente antes de entregar

- [ ] Resultados de la placa y de los dos Android.
- [ ] Respaldo escrito del profesor sobre las equivalencias (indicador 4).
- [ ] Revisión docente de interfaz y acceso (indicador 7).
- [ ] Revisión cruzada de este informe por Maximiliano o Winderson.
- [ ] Ensayo con cronómetro y preguntas del docente (indicadores 12, 13 y 15).
- [ ] Enlace en Moodle.
