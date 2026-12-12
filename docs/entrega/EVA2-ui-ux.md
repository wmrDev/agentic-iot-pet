# EVA2 · UI/UX de la app: correcciones, auditoría y entrega

Parte de #10. Sigue al design system del #90 ([registro](../pruebas/eva02/ui-design-system/README.md), [tokens y componentes](../diseno/design-system.md)). Registros de prueba de este trabajo: [docs/pruebas/eva02/ui-ux/](../pruebas/eva02/ui-ux/README.md).

**Equipos usados.** Todo se ejecutó en equipos de Winderson (Kirito): el PC de escritorio `DESKTOP-PG6C87R` (Windows 11 Home 10.0.26300) y su Galaxy S24 Ultra (SM-S928B, Android 17). El registro del #90 también se ejecutó en ese PC, no en el de Walther; se agregó la aclaración allí. No hubo placa: lo que la necesita figura como **NO PROBADO**.

**Sin cambios en** presentadores, protocolo, firmware ni dependencias.

## Qué se corrigió

1. **Iconos de la barra de estado ilegibles en tema claro.** La app no declaraba cómo dibujar las barras del sistema y Android las dejaba con iconos blancos. Ahora `MainActivity` llama a `enableEdgeToEdge()`, que elige iconos oscuros o claros según el tema del sistema, la misma señal que usa `PetTheme`. Hora en tema claro: de 1,08:1 a 8,25:1.
2. **Barra de navegación gris en tema oscuro.** El tema de la ventana era siempre claro (`Theme.Material.Light`). Se agregó `Theme.PetIoT` con variante `values-night`, que pinta el fondo de la ventana con el papel del design system (`#F5F5F2` claro, `#0E0F11` oscuro). La barra de navegación pasó de `#CBCBCB` a `#08090A`.
3. **«Umbral» y «Duración» se perdían al cambiar de pestaña.** Cada pestaña tenía su propio `remember`, que se descarta al salir de ella. Ahora ambos campos viven en `PanelForm`, guardado con `rememberSaveable(presenter, saver = PanelForm.Saver)` por encima de las pestañas. La clave es el presentador, como antes: con otra mascota el formulario empieza vacío. Prueba: `PanelFormTest`.
4. **Textos de estado.** Se reescribieron los textos de `ConnectionStatus` y `PanelFeedback` para decir qué pasó y qué hacer ahora, y los de toque para coincidir con la placa (ver la tabla).
5. **Título partido con letra al 200 %.** Con letra grande, el chip de estado dejaba tan poco ancho que «Conexión» se cortaba en «Conexió/n» y «Pet IoT» ocupaba dos líneas. El título y el chip ahora van en un `FlowRow`: si no caben juntos, el chip baja a la línea siguiente.
6. **Sonido «Sin lectura» frente a «0 %».** El panel ya distinguía los dos casos; el medidor ahora se muestra siempre (sin dato dice «Sin lectura» y no dibuja barra) y anuncia el valor a los lectores de pantalla. Se agregó la muestra `18b-sonido-cero` a la galería.

## Decisiones de diseño y por qué

| Decisión | Por qué |
|---|---|
| Las barras del sistema siguen al tema del sistema, igual que `PetTheme` | Una sola fuente de verdad para claro/oscuro; no se agrega un selector de tema propio |
| Fondo de la ventana con el color «papel» del design system | Evita el destello blanco al abrir en tema oscuro y hace que la barra de navegación combine con la app |
| Estado del formulario en un objeto `PanelForm` con `Saver` y clave del presentador | Sobrevive al cambio de pestaña y a la recreación de la actividad; no toca el presentador, que era una regla de la tarea |
| `FlowRow` para título + chip | Con letra normal se ve igual que antes; con letra grande o pantalla angosta el chip baja en lugar de cortar palabras |
| Textos con dos partes: qué pasó y qué hacer | Pedido explícito; además evita que el usuario repita una orden que quizás ya se aplicó (UNCONFIRMED) |
| Los textos de toque dicen «toca el sensor una vez antes de 15 s» y describen el LED | Es lo que hace el firmware: 15 000 ms de espera, un toque; en el panel el LED parpadea, al emparejar queda encendido |
| «Sin lectura» y «0 %» son textos distintos y la barra solo se dibuja con dato | «0 %» es una medición; «Sin lectura» es ausencia de dato. Confundirlos daría una información falsa |

## Textos corregidos

Conexión (`ConnectionScreen.kt`):

| Estado | Texto nuevo |
|---|---|
| PAIRING | Emparejamiento en curso. Cuando el LED de la mascota se encienda, toca el sensor una vez antes de 15 s. |
| REVOKED | La mascota quitó el acceso de esta app. Para volver a usarla, empareja con una oferta nueva. |
| FORGOTTEN | Se borró el emparejamiento en esta app. Puedes emparejar de nuevo con una oferta nueva. |
| ALREADY_PAIRED | Esta app ya tiene una mascota emparejada. Olvídala antes de emparejar otra. |
| INVALID_OFFER | El QR no contiene una oferta válida para esta plataforma. Pide una oferta nueva a la mascota y vuelve a escanearla. |
| OFFER_EXPIRED | La oferta venció. Pide una oferta nueva a la mascota y vuelve a escanearla. |
| CONFIRMATION_EXPIRED | Pasaron los 15 s sin tocar el sensor. Pide una oferta nueva a la mascota. |
| PAIRING_REJECTED | La mascota rechazó la oferta. Pide una oferta nueva y vuelve a intentarlo. |
| IDENTITY_CHANGED | La identidad de la mascota no coincide con la emparejada. Por seguridad no se envían órdenes. Comprueba que sea tu mascota. |
| ACCESS_DENIED | La mascota rechazó el acceso. Pulsa «Reintentar ahora»; si vuelve a pasar, empareja de nuevo. |
| ACCESS_LOST | La mascota rechazó el acceso dos veces y se borró el emparejamiento en esta app. Empareja de nuevo con una oferta nueva. |
| OFFLINE | Sin conexión con la mascota. Comprueba que esté encendida y en la misma red, o revisa la dirección. |
| RECONNECTING | Se perdió la conexión. Reconectando… |
| INVALID_RESPONSE | La mascota respondió algo que la app no entiende. Reintenta en unos segundos. |
| UNCONFIRMED | No se supo si la mascota completó la operación. Pulsa «Reintentar ahora» para consultar su estado. |
| STORAGE_ERROR | No se pudo leer el emparejamiento guardado en este equipo. Reintenta la lectura. |
| REJECTED | La mascota rechazó la operación. Revisa su estado y vuelve a intentarlo. |
| Operación local en curso | La app está terminando otra operación. Reintenta en unos segundos. |
| Ayuda de «Emparejar» | …Después, cuando el LED de la mascota se encienda, toca el sensor una vez antes de 15 s. |

Panel (`PanelScreen.kt` y `PetComponents.kt`):

| Situación | Texto nuevo |
|---|---|
| Esperando el toque | El LED de la mascota parpadea: toca el sensor una vez antes de 15 s. La app no puede confirmarlo por ti. |
| Rechazo BUSY | Otro equipo está controlando la mascota. Espera a que termine y vuelve a intentarlo. |
| Rechazo WRONG_PHASE | … Revisa el estado del temporizador. |
| Rechazo CONFIRMATION_BUSY | La mascota ya espera otra confirmación. Espera 15 s y vuelve a intentarlo. (Sin «Tócala»: ese toque aprobaría la confirmación pendiente, que puede ser de otro equipo; revisión del #93.) |
| Rechazo INVALID_MESSAGE | … Revisa lo que escribiste. |
| Otro rechazo | La mascota rechazó la orden. Vuelve a intentarlo. |
| CANCELLED | La orden no se aplicó: no se tocó el sensor a tiempo o se canceló. Puedes enviarla de nuevo. |
| UNCONFIRMED | No se supo si la mascota aplicó la orden. Revisa su estado antes de repetirla. |
| Liberación sin confirmar | No se confirmó la liberación del permiso. El permiso vencerá por sí solo en la mascota; no hace falta hacer nada. |

## Antes y después

| Tema | Antes (#90) | Después (esta rama) |
|---|---|---|
| Barra de estado, tema claro | [01-acceso.png](../pruebas/eva02/ui-design-system/despues/galaxy-s24-ultra/01-acceso.png): hora blanca sobre fondo claro, 1,08:1 | [01-acceso-claro.png](../pruebas/eva02/ui-ux/telefono/01-acceso-claro.png): hora oscura, 8,25:1 |
| Barra de navegación, tema oscuro | [05-acceso-oscuro.png](../pruebas/eva02/ui-design-system/despues/galaxy-s24-ultra/05-acceso-oscuro.png): barra `#CBCBCB` | [02-acceso-oscuro.png](../pruebas/eva02/ui-ux/telefono/02-acceso-oscuro.png): barra `#08090A` |
| QR inválido | [03-conexion-qr-invalido.png](../pruebas/eva02/ui-design-system/despues/galaxy-s24-ultra/03-conexion-qr-invalido.png): solo decía qué pasó | [04-conexion-qr-invalido-claro.png](../pruebas/eva02/ui-ux/telefono/04-conexion-qr-invalido-claro.png): dice qué hacer |
| Letra al 200 % en Conexión | Título partido («Conexió/n»); observado en pantalla, sin captura guardada | [06-conexion-texto-200-claro.png](../pruebas/eva02/ui-ux/telefono/06-conexion-texto-200-claro.png) |
| Esperando el toque | [08 del #90](../pruebas/eva02/ui-design-system/despues/galeria/08-esperando-toque-claro.png) | [08 nuevo](../pruebas/eva02/ui-ux/galeria/08-esperando-toque-claro.png): LED, 15 s, una vez |
| Cancelada | [13 del #90](../pruebas/eva02/ui-design-system/despues/galeria/13-cancelada-claro.png) | [13 nuevo](../pruebas/eva02/ui-ux/galeria/13-cancelada-claro.png): explica que no se aplicó y qué hacer |
| Sonido | Solo «Sin lectura» ([18](../pruebas/eva02/ui-design-system/despues/galeria/18-sonido-sin-lectura-claro.png)) | «Sin lectura» ([18](../pruebas/eva02/ui-ux/galeria/18-sonido-sin-lectura-claro.png)) y «0 %» ([18b](../pruebas/eva02/ui-ux/galeria/18b-sonido-cero-claro.png)) |

## Problemas encontrados

| # | Problema | Severidad | Estado |
|---|---|---|---|
| 1 | Iconos de la barra de estado ilegibles en tema claro (1,08:1) | Alta | Corregido |
| 2 | Barra de navegación gris en tema oscuro | Media | Corregido |
| 3 | Lo escrito en «Umbral» y «Duración» se pierde al cambiar de pestaña | Alta | Corregido, con prueba automática |
| 4 | Con letra al 200 % el título se parte a mitad de palabra | Media | Corregido |
| 5 | Textos de estado que no dicen qué hacer, o que no coinciden con la placa (toque, 15 s) | Media | Corregido |
| 6 | La placa sin micrófono envía `sound_level` 0.0; la app muestra «0 %» aunque no haya micrófono | Media | Pendiente: requiere cambio de protocolo o firmware, fuera de alcance |
| 7 | En Conexión el chip de estado aparece dos veces (encabezado y sección) | Baja | Pendiente |
| 8 | Un QR mal pegado muestra el chip «Con problemas», que suena a fallo de la mascota | Baja | Pendiente |
| 9 | El campo del QR se vacía al enviar; si era un error de pegado hay que volver a pegar todo | Baja | Pendiente |
| 10 | El mensaje de error de Conexión se pierde si Android recrea la pantalla (p. ej. al cambiar el tema) | Baja | Pendiente (vive en el presentador, que no se podía cambiar) |
| 11 | «Ocupado, reintenta.» en el aprovisionamiento por USB de escritorio | Baja | Pendiente (código de Walther, fuera de esta tarea) |
| 12 | TalkBack sin probar con lector de pantalla (solo se revisó el árbol de accesibilidad de Conexión por `adb`: sin controles sin nombre) | Media | Pendiente: lista manual abajo |
| 14 | El campo «Contenido del QR» está enmascarado como contraseña: con lector de pantalla no se puede comprobar qué se pegó | Baja | Pendiente: decisión del equipo |
| 13 | Panel con datos reales y confirmación con el toque sin probar | Alta para la entrega | Pendiente: capturas en el INFINIX |
| 15 | El rechazo `CONFIRMATION_BUSY` decía «Tócala»: ese toque aprobaría la confirmación pendiente, que puede ser de otro equipo (revisión del #93) | Alta | Corregido, con prueba automática y [captura 12](../pruebas/eva02/ui-ux/galeria/12-rechazada-confirmation-busy-claro.png) regenerada |
| 16 | Con `enableEdgeToEdge()` la ventana no se encoge al abrir el teclado y el panel no restaba su alto: el teclado podía tapar «Umbral» o «Cambiar umbral» (revisión del #93, visto leyendo el código) | Media | Corregido en código (`consumeWindowInsets` + `imePadding` en el cuerpo del panel); **NO PROBADO**: instalada en el Galaxy S24 Ultra, pero sin placa no se llega a «Umbral» activo (R11). Captura pendiente en el INFINIX |
| 17 | La ventana usaba `adjustPan` (el manifiesto no declaraba `windowSoftInputMode`): al abrir el teclado Android desplazaba toda la app bajo la barra de estado y, como la app también resta el teclado, quedaba una franja vacía de ~64 dp sobre él ([antes](../pruebas/eva02/ui-ux/telefono/10-acceso-teclado-antes-adjustpan-claro.png)) | Media | Corregido con `android:windowSoftInputMode="adjustResize"`; comprobado en Acceso en vertical, horizontal y letra al 200 % (R12) |
| 18 | Registro y Conexión no se habían revisado en el teléfono tras los arreglos | Media | Revisados en R13 tras borrar los datos de la app con autorización: correctos. Siguen **NO PROBADOS** en el teléfono los estados que piden una oferta válida o la placa, y el escaneo con cámara |
| 19 | En tema claro la barra de navegación del sistema se ve blanca sobre el fondo «papel» `#F5F5F2` | Baja | Pendiente |
| 20 | En horizontal con letra al 200 % y el teclado abierto, el encabezado fijo de Conexión deja unos 81 dp: «Contenido del QR» se usa, pero su etiqueta queda cortada ([captura](../pruebas/eva02/ui-ux/telefono/24-conexion-horizontal-teclado-texto-200-oscuro.png)) | Baja | Pendiente: por ejemplo, que el encabezado se desplace con el contenido cuando falta alto |

## Puntos de mejora que quedan

- Un campo o valor en el protocolo para «sin micrófono», así la app puede decir «Sin lectura» con la placa de pruebas.
- Quitar el chip duplicado de Conexión y usar un tono neutro para errores de entrada del usuario.
- Conservar el texto del QR cuando la oferta es inválida.
- Guardar el último aviso de Conexión de forma que sobreviva a la recreación de la pantalla.
- Probar con TalkBack y con navegación por gestos.
- Revisar el panel con letra al 200 % en un teléfono real con la placa.
- Comprobar el teclado en el panel (problema 16): en Inicio, tocar «Umbral» con el teléfono en vertical y en horizontal; el campo y «Cambiar umbral» deben quedar por encima del teclado.
- Probar en el teléfono los estados de Conexión que piden una oferta válida o la placa, y el escaneo con cámara (R13).

## Accesibilidad: resultados

| Criterio | Resultado | Registro |
|---|---|---|
| Contraste medido en pantalla | Todo lo medido ≥ 6,13:1 en texto y ≥ 5,23:1 en la barra de sonido | R05 |
| Letra al 200 % | Correcto tras la corrección 5 | R06 |
| Objetivos táctiles de 48 dp | Todos los clicables de Acceso y Conexión ≥ 48×48 dp | R06 |
| Tema oscuro | Correcto, con barras del sistema | R01, R06 |
| Teléfono pequeño (360 dp) | Correcto | R06 |
| Horizontal | Correcto | R06 |
| Ventana de escritorio | Correcto a 1100×800 y 420×800 | R07 |
| Teclado y barras del sistema | Acceso, registro y Conexión correctos con `adjustResize` en vertical, horizontal y letra al 200 % (salvo el problema 20, leve); panel NO PROBADO | R11, R12, R13 |
| TalkBack | NO PROBADO con lector; árbol de accesibilidad de Conexión revisado por `adb`, sin controles sin nombre | R08 |

### TalkBack: lista para probar a mano

Activar TalkBack, recorrer cada pantalla deslizando a la derecha y marcar:

- [ ] Acceso: se anuncian «Usuario», «Contraseña» y el botón de entrar o crear.
- [ ] Conexión: se anuncia el estado (chip) y cada botón (Escanear, Emparejar, Reintentar ahora, Olvidar).
- [ ] Inicio: la cara de la mascota tiene descripción; el medidor anuncia «0 %» o «Sin lectura».
- [ ] Estudio: se anuncian el temporizador y los botones Iniciar, Pausar, Reanudar y Terminar.
- [ ] Historial: cada evento y la brecha se leen como texto.
- [ ] Barra inferior: cada pestaña dice su nombre y si está seleccionada.
- [ ] El aviso «Confirma en la mascota» se anuncia cuando aparece.

## Verificación

Ejecutado en `DESKTOP-PG6C87R` sobre esta rama, con todas las tareas forzadas (`--rerun-tasks`):

```
./gradlew :shared:desktopTest :simulator:test :desktopApp:compileKotlin :androidApp:assembleDebug
```

- BUILD SUCCESSFUL (62 tareas ejecutadas).
- `:shared:desktopTest`: 168 pruebas, 0 fallos, 0 errores, 1 omitida (`WindowsSecretStoreTest.rejectsUnsupportedOperatingSystem`, solo aplica fuera de Windows). Incluye `PanelFormTest` (2) y las nuevas de `PanelPresentationTest`.
- `:simulator:test`: 27 pruebas, 0 fallos.
- `:desktopApp:compileKotlin` y `:androidApp:assembleDebug`: correctos.
- Galería: 29 capturas generadas sin errores.

## Capturas reales en el INFINIX

Para Walther. Hacen falta la placa encendida y en la misma red.

### 1. Conseguir la APK

Opción A, la APK de Winderson (Kirito te la envía por fuera de Git; no se sube al repositorio):

- Archivo: `androidApp-debug.apk`, 16 421 991 bytes.
- SHA-256: `CC72C2DBA69650975F8030E2BB0C1F5B792CF5FA6F095705807CF9DA847765B5`.
- Comprobar en Windows: `certutil -hashfile androidApp-debug.apk SHA256`.

Opción B, compilarla tú desde esta rama:

```
git fetch origin ui-ux-eva2
git switch ui-ux-eva2
./gradlew :androidApp:assembleDebug
```

La APK queda en `apps/androidApp/build/outputs/apk/debug/androidApp-debug.apk`.

### 2. Instalar

Con la opción A la APK está firmada con la clave de depuración del PC de Winderson. Si en el INFINIX hay una versión firmada con tu clave, Android rechaza la actualización (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`). Antes hay que desinstalarla. Eso **borra el emparejamiento y el usuario local de la app en ese teléfono**; tendrás que crear el usuario y emparejar de nuevo:

```
adb devices -l
adb uninstall io.github.wmrdev.petiot
adb install androidApp-debug.apk
```

Con la opción B (tu propia clave) no hace falta desinstalar; se conservan el usuario y el emparejamiento:

```
adb install -r apps/androidApp/build/outputs/apk/debug/androidApp-debug.apk
```

### 3. Tomar las capturas

Para cambiar el tema sin entrar a Ajustes: `adb shell cmd uimode night no` (claro) y `adb shell cmd uimode night yes` (oscuro). Para cada captura:

```
adb exec-out screencap -p > nombre.png
```

Antes de subirlas, revisa que no se vean notificaciones, nombres de red, direcciones ni el contenido de un QR real. Sugerencia de carpeta: `docs/pruebas/eva02/ui-ux/infinix/`.

| Captura | Claro | Oscuro | Cómo llegar |
|---|---|---|---|
| Acceso | [ ] | [ ] | Abrir la app con sesión cerrada |
| Conexión sin emparejar | [ ] | [ ] | Usuario nuevo, antes de escanear |
| Inicio con datos reales | [ ] | [ ] | Emparejada y conectada; se ve la cara y el sonido («0 %» con la placa sin micrófono) |
| Estudio en curso | [ ] | [ ] | Iniciar una sesión y tocar el sensor cuando el LED parpadee |
| Estudio en pausa | [ ] | [ ] | Pausar y confirmar con el toque |
| Esperando el toque | [ ] | [ ] | Enviar una orden y capturar antes de tocar el sensor |
| Historial con brecha | [ ] | [ ] | Con la app cerrada, generar más eventos de los que guarda la placa (64) y volver a abrir |
| Sin conexión | [ ] | [ ] | Apagar la placa o quitarle la red con la app abierta |
| Teclado sobre «Umbral» (vertical y horizontal) | [ ] | — | Conectada, en Inicio tocar «Umbral»; el campo y «Cambiar umbral» deben verse por encima del teclado (problema 16, R11). Requiere la APK de `fix/ui-ux-eva2-revision` o de `main` cuando se una |
| Identidad cambiada | [ ] | [ ] | Solo si puedes reaprovisionar la placa con otra identidad sin volver a emparejar; si no, déjalo sin marcar y anótalo |

Anota en cada registro el modelo exacto del INFINIX, la versión de Android y el commit de la placa.

## Texto para el informe

> Para el segundo avance se revisó la experiencia completa de la app con el design system del #90, en un teléfono Android real (Galaxy S24 Ultra) y en la app de escritorio de Windows. Se corrigieron tres defectos observados en las pruebas del avance anterior: los iconos de la barra de estado eran ilegibles en tema claro (contraste 1,08:1, ahora 8,25:1), la barra de navegación no seguía el tema oscuro, y los valores escritos en «Umbral» y «Duración» se perdían al cambiar de pestaña. Este último quedó cubierto con una prueba automática que también comprueba que el formulario se reinicia al cambiar de mascota.
>
> Se reescribieron los mensajes de estado de conexión y de órdenes para que cada uno diga qué pasó y qué hacer a continuación, en español claro. Los mensajes de confirmación coinciden con el comportamiento de la placa: el LED avisa y hay 15 segundos para tocar el sensor una vez. La pantalla distingue un nivel de sonido «0 %» de «Sin lectura».
>
> En accesibilidad se midió el contraste sobre capturas de pantalla reales: todo el texto medido supera 6:1, por encima del mínimo de 4,5:1 de WCAG 2.1 AA. Se verificaron objetivos táctiles de al menos 48 dp, letra del sistema al 200 % (se corrigió un título que se partía a mitad de palabra), tema oscuro, pantalla de 360 dp, orientación horizontal y ventana de escritorio angosta. Quedan pendientes la prueba con TalkBack y las capturas del panel con datos reales de la placa, que se tomarán en el teléfono del equipo con la mascota conectada.
