# Auditoría UI/UX para el informe 2 · registros de prueba

Parte de #10. Resumen, decisiones y texto para el informe en [EVA2-ui-ux.md](../../../entrega/EVA2-ui-ux.md).

## Dónde se ejecutó

Todas las pruebas de esta carpeta se ejecutaron en equipos de Winderson (Kirito), no en los de Walther:

- **PC:** escritorio `DESKTOP-PG6C87R`, Windows 11 Home 10.0.26300, Microsoft OpenJDK 17.0.21, Android SDK plataforma 36, ADB 37.0.4.
- **Teléfono:** Galaxy S24 Ultra (SM-S928B), Android 17 (SDK 37), 1080×2340 a 450 dpi, navegación con tres botones. Conectado por USB con depuración autorizada.

No hubo placa. El simulador del proyecto (`apps/simulator`) es un esqueleto sin servidor, así que la app del teléfono no puede llegar al panel. Los estados del panel se revisaron con la galería de escritorio y datos de muestra. Todo lo que necesita la placa queda como **NO PROBADO**: Walther lo captura en su INFINIX (ver [EVA2-ui-ux.md](../../../entrega/EVA2-ui-ux.md#capturas-reales-en-el-infinix)).

En el teléfono se usó un usuario local ficticio creado solo para estas pruebas. Su contraseña no se documenta. En las capturas del teléfono se tapó la zona de notificaciones de la barra de estado; la hora, la batería y la señal quedan visibles porque se usan para medir el contraste.

## Evidencia

| Carpeta | Contenido |
|---|---|
| [telefono/](telefono/) | 9 capturas del S24 Ultra: acceso claro/oscuro, Conexión sin emparejar (claro y oscuro), QR inválido, letra al 200 %, letra normal, 360 dp y horizontal |
| [escritorio/](escritorio/) | 2 capturas de la ventana de Windows: 1100×800 y angosta 420×800 |
| [galeria/](galeria/) | 29 capturas de la galería con el código de esta rama; incluye la nueva `18b-sonido-cero-claro.png` |

## Registros

### R01 · Barras del sistema en tema claro y oscuro

- ID de prueba / tarea: V02 UI/UX, corrección 1 de la solicitud de Walther (#10). Defectos anotados en el registro del #90.
- Fecha, hora y responsable: 11 de diciembre de 2026, tarde (hora local), Winderson con asistencia de Claude.
- Revisor: Walther (pendiente).
- Commit o revisión exacta: rama `ui-ux-eva2`, commit que agrega este registro. Base: `423b5ed` (main).
- Entorno: app Android real sin placa.
- Hardware, sistema operativo y versiones: Galaxy S24 Ultra (SM-S928B), Android 17. APK debug compilada en `DESKTOP-PG6C87R`.
- Condiciones iniciales, red, alimentación y permisos: APK de esta rama instalada con `adb install -r` sobre la del #90 (misma clave de depuración del PC; se conservan los datos). Usuario ficticio.
- Comando o procedimiento reproducible: `adb shell cmd uimode night no` y `yes`; abrir la app; `adb exec-out screencap -p`; medir con `Img.java contrast` el color de la hora contra el fondo y el color de la barra de navegación.
- Resultado esperado: iconos de la barra de estado oscuros en tema claro; barra de navegación oscura en tema oscuro.
- Resultado observado:
  - Tema claro, hora de la barra de estado: antes (#90) `#FEFEFE` sobre `#F5F5F2`, 1,08:1. Ahora `#494948` sobre `#F5F5F2`, 8,25:1.
  - Tema oscuro, fondo de la barra de navegación: antes (#90) `#CBCBCB`. Ahora `#08090A`, iconos a 14,53:1.
  - Tema oscuro, hora: `#EEEEEE` sobre `#0E0F11`, 16,53:1.
- Estado: PASÓ EN SIMULADOR (app real en el teléfono, sin placa).
- Evidencia: [telefono/01-acceso-claro.png](telefono/01-acceso-claro.png), [telefono/02-acceso-oscuro.png](telefono/02-acceso-oscuro.png); antes: [../ui-design-system/despues/galaxy-s24-ultra/](../ui-design-system/despues/galaxy-s24-ultra/).
- Defecto asociado o ajuste acordado: corregido con `enableEdgeToEdge()` en `MainActivity` y el tema `Theme.PetIoT` con variante `values-night`.
- Qué no demuestra esta prueba: no se probó en el INFINIX ni en Android anteriores a 15; el comportamiento con navegación por gestos no se revisó.

### R02 · Umbral y Duración sobreviven al cambio de pestaña

- ID de prueba / tarea: V02 UI/UX, corrección 1 (#10).
- Fecha, hora y responsable: 11 de diciembre de 2026, Winderson con asistencia de Claude.
- Revisor: Walther (pendiente).
- Commit o revisión exacta: rama `ui-ux-eva2`, commit que agrega este registro.
- Entorno: prueba automática en JVM.
- Hardware, sistema operativo y versiones: `DESKTOP-PG6C87R`, Windows 11, OpenJDK 17.0.21.
- Condiciones iniciales, red, alimentación y permisos: sin red ni placa.
- Comando o procedimiento reproducible: `./gradlew :shared:desktopTest --tests pet.ui.PanelFormTest`.
- Resultado esperado: lo escrito en «Umbral» y «Duración» se mantiene al pasar por Estudio, Historial, Conexión y volver a Inicio; se reinicia solo si cambia el presentador (la clave).
- Resultado observado:
  - Antes de implementar `PanelForm`, la prueba no compilaba (paso rojo).
  - Con la implementación: 2 de 2 pruebas aprobadas.
  - La misma prueba incluye un control: un `remember` dentro de la pestaña sí pierde el valor.
  - Comprobación de mutación: al quitar la clave de `rememberSaveable`, la prueba falló como se esperaba; se restauró el código.
- Estado: PASÓ EN SIMULADOR (prueba automática).
- Evidencia: `apps/shared/src/desktopTest/kotlin/pet/ui/PanelFormTest.kt`.
- Defecto asociado o ajuste acordado: corregido. El formulario vive en `PanelForm`, guardado con `rememberSaveable(presenter, saver = PanelForm.Saver)` por encima del `when` de pestañas.
- Qué no demuestra esta prueba: no se tocó en una pantalla real con la placa; no cubre la muerte del proceso en Android (el `Saver` lo permite, pero no se probó).

### R03 · Textos de ConnectionStatus y PanelFeedback

- ID de prueba / tarea: V02 UI/UX, auditoría 2 (#10).
- Fecha, hora y responsable: 11 de diciembre de 2026, Winderson con asistencia de Claude.
- Revisor: Walther (pendiente).
- Commit o revisión exacta: rama `ui-ux-eva2`, commit que agrega este registro.
- Entorno: revisión de código y prueba automática en JVM; lectura del firmware sin modificarlo.
- Hardware, sistema operativo y versiones: `DESKTOP-PG6C87R`.
- Condiciones iniciales, red, alimentación y permisos: sin placa.
- Comando o procedimiento reproducible: revisar cada valor de `ConnectionStatus` y de `PanelFeedback`; contrastar con el firmware (espera de confirmación de 15 000 ms con LED parpadeando cada 250 ms; emparejamiento con 15 000 ms y LED encendido); `./gradlew :shared:desktopTest --tests pet.ui.PanelPresentationTest`.
- Resultado esperado: cada texto dice qué pasó y qué hacer ahora; los de toque dicen que hay 15 s para tocar el sensor una vez.
- Resultado observado: se reescribieron 17 textos de Conexión y 8 del panel (lista en el documento de entrega). Las pruebas nuevas `pairingTextsMatchTheBoard` y `cancelledOrderSaysItWasNotApplied` pasan.
- Estado: PASÓ EN SIMULADOR (prueba automática). Comparación con la placa: NO PROBADO.
- Evidencia: [galeria/08-esperando-toque-claro.png](galeria/08-esperando-toque-claro.png) a [galeria/14-sin-confirmar-claro.png](galeria/14-sin-confirmar-claro.png); [telefono/04-conexion-qr-invalido-claro.png](telefono/04-conexion-qr-invalido-claro.png).
- Defecto asociado o ajuste acordado: corregido en la app. Pendiente fuera de alcance: el texto «Ocupado, reintenta.» de `UsbProvisioningScreen` (aprovisionamiento por USB, código de Walther).
- Qué no demuestra esta prueba: no comprueba que cada estado ocurra en la placa real ni que el LED se vea como dice el texto.

### R04 · Sonido: «Sin lectura» frente a «0 %»

- ID de prueba / tarea: V02 UI/UX, auditoría 2 (#10).
- Fecha, hora y responsable: 11 de diciembre de 2026, Winderson con asistencia de Claude.
- Revisor: Walther (pendiente).
- Commit o revisión exacta: rama `ui-ux-eva2`, commit que agrega este registro.
- Entorno: prueba automática en JVM y galería con datos de muestra.
- Hardware, sistema operativo y versiones: `DESKTOP-PG6C87R`.
- Condiciones iniciales, red, alimentación y permisos: sin placa.
- Comando o procedimiento reproducible: `./gradlew :shared:desktopTest`; `./gradlew :desktopApp:runGallery --args="--capturas <ruta absoluta a docs/pruebas/eva02/ui-ux/galeria>"`.
- Resultado esperado: sin dato se ve «Sin lectura» y no hay barra; con 0.0 se ve «0 %» con la barra vacía y la marca del umbral.
- Resultado observado: `soundLevelText(null) == "Sin lectura"` y `soundLevelText(0.0) == "0 %"` pasan. Las capturas 18 y 18b muestran los dos casos distintos. El medidor anuncia el valor en `stateDescription` para lectores de pantalla.
- Estado: PASÓ EN SIMULADOR.
- Evidencia: [galeria/18-sonido-sin-lectura-claro.png](galeria/18-sonido-sin-lectura-claro.png), [galeria/18b-sonido-cero-claro.png](galeria/18b-sonido-cero-claro.png).
- Defecto asociado o ajuste acordado: la placa de pruebas sin micrófono envía `sound_level` 0.0, así que la app mostrará «0 %», no «Sin lectura». Distinguir «sin micrófono» exige un cambio de protocolo o firmware, fuera del alcance de esta tarea. Pendiente para el equipo.
- Qué no demuestra esta prueba: NO PROBADO con la placa.

### R05 · Contraste medido en pantalla

- ID de prueba / tarea: V02 UI/UX, accesibilidad (#10).
- Fecha, hora y responsable: 11 de diciembre de 2026, Winderson con asistencia de Claude.
- Revisor: Walther (pendiente).
- Commit o revisión exacta: rama `ui-ux-eva2`, commit que agrega este registro.
- Entorno: app real en el teléfono (sin placa), ventana de Windows y render de la galería.
- Hardware, sistema operativo y versiones: Galaxy S24 Ultra; `DESKTOP-PG6C87R`.
- Condiciones iniciales, red, alimentación y permisos: brillo y modo de color del teléfono sin cambios. La captura de pantalla toma los píxeles que dibuja la app, no lo que emite el panel físico.
- Comando o procedimiento reproducible: `adb exec-out screencap -p` (teléfono) o captura de la ventana (escritorio); en cada zona se toman el color de texto más oscuro/claro y el de fondo más frecuente, y se calcula la razón WCAG 2.1.
- Resultado esperado: texto normal ≥ 4,5:1; componentes no textuales ≥ 3:1.
- Resultado observado (razón de contraste):

  | Elemento | Claro | Oscuro |
  |---|---|---|
  | Subtítulo atenuado sobre fondo (teléfono) | 7,55 | 9,95 |
  | Texto de cuerpo en tarjeta (teléfono) | 17,77 | 15,04 |
  | Etiqueta de campo (teléfono) | 8,24 | 9,14 |
  | Chip «Sin emparejar» (teléfono) | 15,17 | 13,12 |
  | Chip «Con problemas» (teléfono) | 10,36 | no medido |
  | Ayuda atenuada y botón «Escanear» (teléfono) | 8,24 | 9,14 |
  | Hora en barra de estado (teléfono) | 8,25 | 16,53 |
  | Ventana de Windows: subtítulo / cuerpo / etiqueta | 7,55 / 17,77 / 8,24 | no medido |
  | Galería: aviso «Confirma en la mascota» | 9,68 | no medido |
  | Galería: aviso de advertencia (cancelada) | 10,52 | no medido |
  | Galería: chip «Conectada» | 10,19 | 10,06 |
  | Galería: pestaña seleccionada / no seleccionada | 6,13 / 8,24 | 9,68 / 9,14 |
  | Galería: botón «Cambiar umbral» | no medido | 16,88 |
  | Galería: relleno de la barra de sonido contra la pista (no texto) | 5,23 | 8,45 |

- Estado: PASÓ EN SIMULADOR. Todos los valores medidos superan 4,5:1 (texto) y 3:1 (no texto).
- Evidencia: capturas de [telefono/](telefono/), [escritorio/](escritorio/) y [galeria/](galeria/).
- Defecto asociado o ajuste acordado: ninguno nuevo. El defecto de la hora en tema claro (1,08:1) se corrigió en R01.
- Qué no demuestra esta prueba: no mide luminancia con un fotómetro ni el panel del INFINIX; los estados del panel se midieron en el render de escritorio, no en el teléfono.

### R06 · Letra al 200 %, objetivos de 48 dp, 360 dp, horizontal y tema oscuro (teléfono)

- ID de prueba / tarea: V02 UI/UX, accesibilidad (#10).
- Fecha, hora y responsable: 11 de diciembre de 2026, Winderson con asistencia de Claude.
- Revisor: Walther (pendiente).
- Commit o revisión exacta: rama `ui-ux-eva2`, commit que agrega este registro.
- Entorno: app real en el teléfono, sin placa.
- Hardware, sistema operativo y versiones: Galaxy S24 Ultra, Android 17.
- Condiciones iniciales, red, alimentación y permisos: valores originales del teléfono: `font_scale` 1.0, tema oscuro, rotación 0, autorrotación desactivada, densidad 450.
- Comando o procedimiento reproducible:
  - Letra: `adb shell settings put system font_scale 2.0`.
  - 360 dp: `adb shell wm density 480` (1080 px / 3 = 360 dp).
  - Horizontal: `adb shell settings put system user_rotation 1`.
  - Tema: `adb shell cmd uimode night yes|no`.
  - Objetivos táctiles: `adb shell uiautomator dump` y conversión de los límites de cada elemento clicable a dp.
  - Al terminar se restauró todo y se verificó: `font_scale` 1.0, modo noche 2, rotación 0, autorrotación 0, densidad 450 (`wm density reset`).
- Resultado esperado: sin texto cortado ni solapado; todos los elementos clicables de al menos 48×48 dp.
- Resultado observado:
  - Letra al 200 %, primer intento: el título «Conexión con la mascota» se partía a mitad de palabra («Conexió/n») y el encabezado «Pet IoT» se dividía en dos líneas, porque el chip ocupaba el ancho. Se observó en pantalla; esa captura no se guardó. Se corrigió con `FlowRow` (el chip baja a otra línea cuando no cabe) en `PetSection`, el encabezado del panel y el de la app. Después de corregir: título entero y chip debajo (06). Con letra normal, el chip sigue a la derecha (07).
  - Objetivos táctiles: todos los elementos clicables de Acceso y Conexión miden ≥ 48×48 dp a 450 dpi y también a 360 dp.
  - 360 dp: sin cortes; el chip de la sección pasa debajo del título (08).
  - Horizontal: el contenido se centra con ancho máximo, sin cortes (09).
  - Tema oscuro: Acceso y Conexión correctos (02, 05).
- Estado: PASÓ EN SIMULADOR (después de la corrección de 200 %).
- Evidencia: [telefono/](telefono/) 02, 05, 06, 07, 08 y 09.
- Defecto asociado o ajuste acordado: corregido (título partido con letra grande).
- Qué no demuestra esta prueba: el panel (Inicio, Estudio, Historial) no se pudo abrir en el teléfono sin placa; con letra al 200 % solo se revisó en la galería (`*-texto-200.png`).

### R07 · Ventana de escritorio

- ID de prueba / tarea: V02 UI/UX, auditoría 2 (#10).
- Fecha, hora y responsable: 11 de diciembre de 2026, Winderson con asistencia de Claude.
- Revisor: Walther (pendiente).
- Commit o revisión exacta: rama `ui-ux-eva2`, commit que agrega este registro.
- Entorno: app de escritorio real, sin placa.
- Hardware, sistema operativo y versiones: `DESKTOP-PG6C87R`, Windows 11.
- Condiciones iniciales, red, alimentación y permisos: en este PC no hay usuario local de la app; la app abre «Crea el usuario local».
- Comando o procedimiento reproducible: `./gradlew :desktopApp:run`; captura de la ventana a 1100×800 y redimensionada a 420×800.
- Resultado esperado: acceso legible y sin cortes en ventana normal y angosta.
- Resultado observado: correcto en ambos tamaños; contraste medido en R05.
- Estado: PASÓ EN SIMULADOR.
- Evidencia: [escritorio/01-acceso-ventana-1100x800.png](escritorio/01-acceso-ventana-1100x800.png), [escritorio/02-acceso-ventana-angosta-420x800.png](escritorio/02-acceso-ventana-angosta-420x800.png).
- Defecto asociado o ajuste acordado: ninguno.
- Qué no demuestra esta prueba: no se creó un usuario local en este PC para no escribir en el almacén de credenciales de Windows, así que la pantalla de Conexión de escritorio no se recorrió. Panel de escritorio: NO PROBADO (sin placa).

### R08 · TalkBack

- ID de prueba / tarea: V02 UI/UX, accesibilidad (#10).
- Fecha, hora y responsable: 11 de diciembre de 2026, Winderson con asistencia de Claude.
- Revisor: Walther (pendiente).
- Commit o revisión exacta: rama `ui-ux-eva2`.
- Entorno: app real en el teléfono, sin placa. Revisión del árbol de accesibilidad por `adb`, no una sesión con TalkBack.
- Hardware, sistema operativo y versiones: Galaxy S24 Ultra (SM-S928B), Android 17; `adb` desde `DESKTOP-PG6C87R`.
- Condiciones iniciales, red, alimentación y permisos:
  - Winderson activó TalkBack para probarlo a mano, pero no pudo recorrer la app con sus gestos.
  - Se desactivó por `adb`: sin servicios de accesibilidad activos, `accessibility_enabled` 0 y `touch_exploration_enabled` 0.
  - La app quedó abierta en Conexión con el usuario ficticio, sin emparejar.
  - No se cerró la sesión para ver Acceso: la contraseña del usuario ficticio no está a mano y no se documenta.
- Comando o procedimiento reproducible:
  - `adb shell uiautomator dump`.
  - Se listan los nodos de la app con su texto, `content-desc`, `clickable`, `focusable`, `enabled` y `password`.
  - Además, se revisa en el código la semántica de las pantallas que no se pueden abrir sin placa: `contentDescription`, `heading()`, `stateDescription` y `liveRegion`.
- Resultado esperado: todo control tiene un nombre; los iconos sin texto tienen descripción y los decorativos se omiten; no hay anuncios duplicados.
- Resultado observado:
  - **Conexión (árbol real en el teléfono):** los 4 controles tienen nombre, que Compose toma del texto o la descripción de sus hijos:
    - «Cerrar sesión»: botón con solo icono, con descripción;
    - «Escanear»;
    - campo «Contenido del QR»;
    - «Emparejar»: sale desactivado (`enabled=false`) mientras el campo está vacío; TalkBack lo anuncia como desactivado.
  - **Iconos:** ningún icono suelto queda sin nombre. Los iconos que acompañan un texto son decorativos (`contentDescription = null`) y no se anuncian dos veces.
  - **Duplicado:** el estado «Sin emparejar» aparece dos veces, en el chip del encabezado y en el de la sección, así que se anuncia dos veces. Es el mismo problema n.º 7 del documento.
  - **Campo del QR:** está enmascarado como contraseña (`password=true`, `PasswordVisualTransformation`). TalkBack no lee lo pegado, solo anuncia caracteres ocultos. Parece deliberado, porque la oferta es secreta, pero quien usa lector de pantalla no puede comprobar qué pegó.
  - **Solo en código, sin verificar en el teléfono:**
    - los títulos «Pet IoT» y los de cada sección usan `heading()`, que permite saltar por títulos;
    - la cara de la mascota tiene descripción («Cara de la mascota: …»);
    - el temporizador y el medidor de sonido exponen su valor con `stateDescription`;
    - los avisos de Conexión y del panel usan `liveRegion` educado, así que se anuncian al aparecer;
    - Acceso usa etiquetas «Usuario», «Contraseña» y «Repite la contraseña».
- Estado: NO EJECUTADA con TalkBack (NO PROBADO con lector de pantalla). La revisión del árbol en Conexión no encontró controles sin nombre.
- Evidencia: volcado de `uiautomator` revisado en la sesión; no se guarda porque no aporta más que esta lista.
- Defecto asociado o ajuste acordado:
  - chip duplicado: problema n.º 7, pendiente;
  - campo del QR enmascarado: nueva observación, baja, pendiente de decisión del equipo.
- Qué no demuestra esta prueba:
  - no demuestra el orden ni la redacción real de lo que dice TalkBack;
  - no cubre Acceso ni el panel en el teléfono;
  - una persona tiene que recorrer las pantallas con TalkBack usando la lista de [EVA2-ui-ux.md](../../../entrega/EVA2-ui-ux.md#talkback-lista-para-probar-a-mano).

### R09 · Panel con datos reales y confirmación con el toque

- ID de prueba / tarea: V02 UI/UX, auditoría 2 (#10).
- Fecha, hora y responsable: 11 de diciembre de 2026, Winderson.
- Revisor: Walther.
- Commit o revisión exacta: rama `ui-ux-eva2`.
- Entorno: no ejecutada (requiere placa).
- Hardware, sistema operativo y versiones: no aplica.
- Condiciones iniciales, red, alimentación y permisos: no hay placa en el equipo de Winderson.
- Comando o procedimiento reproducible: pasos y lista de capturas para el INFINIX en [EVA2-ui-ux.md](../../../entrega/EVA2-ui-ux.md#capturas-reales-en-el-infinix).
- Resultado esperado: el panel muestra datos reales, la placa confirma con un toque y los textos coinciden con lo que hace el LED.
- Resultado observado: ninguno.
- Estado: NO PROBADO.
- Evidencia: solo galería con datos de muestra.
- Defecto asociado o ajuste acordado: Walther toma las capturas reales.
- Qué no demuestra esta prueba: nada de lo anterior está demostrado con la placa.

### R10 · Compilación y pruebas automáticas

Las cifras de la verificación completa están en [EVA2-ui-ux.md](../../../entrega/EVA2-ui-ux.md#verificación).

### R11 · Teclado sobre «Umbral» con edge-to-edge

- ID de prueba / tarea: arreglo 2 de la revisión del #93, pedido en el issue #19.
- Fecha, hora y responsable: 11 de diciembre de 2026, 23:04 (hora local), Winderson con asistencia de Claude.
- Revisor: Walther (pendiente).
- Commit o revisión exacta: rama `fix/ui-ux-eva2-revision`, `f679238` (base `3426540`, main).
- Entorno: app Android real sin placa.
- Hardware, sistema operativo y versiones: Galaxy S24 Ultra (SM-S928B), Android 17. APK debug compilada en `DESKTOP-PG6C87R`.
- Condiciones iniciales, red, alimentación y permisos: APK de `f679238` instalada con `adb install -r` sobre la anterior (misma clave; no se desinstaló ni se borraron datos). La app abrió en Acceso: no hay emparejamiento guardado en el teléfono.
- Comando o procedimiento reproducible: en Inicio del panel, tocar «Umbral» en vertical y en horizontal y capturar con `adb exec-out screencap -p`.
- Resultado esperado: el campo «Umbral» y el botón «Cambiar umbral» quedan por encima del teclado.
- Resultado observado: no se pudo llegar al campo con el teclado abierto.
  - El panel solo aparece con una mascota emparejada. El repositorio no tiene un simulador ejecutable que se pueda emparejar desde el teléfono: `:simulator:run` solo imprime un aviso, `HttpsDeviceServer` no atiende `POST /v1/pair` y `PairingDevice` solo se usa dentro de las pruebas automáticas.
  - Aunque hubiera un emparejamiento guardado con la placa apagada, el panel abre sin conexión con «Umbral» desactivado (`controlsEnabled` exige enlace), así que el teclado no se abre.
- Estado: NO PROBADO.
- Evidencia: ninguna captura del caso. El cambio de código está en `PanelScreen.kt` (`consumeWindowInsets(padding).imePadding()` en el cuerpo del panel); `:androidApp:assembleDebug` y las pruebas automáticas pasan.
- Defecto asociado o ajuste acordado: problema 16 de [EVA2-ui-ux.md](../../../entrega/EVA2-ui-ux.md#problemas-encontrados). Se agregó la captura a la lista del INFINIX para hacerla con la placa.
- Qué no demuestra esta prueba: no demuestra que el teclado deje a la vista «Umbral» ni «Cambiar umbral» en ningún teléfono.

### R12 · Acceso en el teléfono: teclado, barras del sistema, letra al 200 % y error

- ID de prueba / tarea: revisión de las pantallas a las que se llega sin emparejar, tras los arreglos del #93 (issue #19).
- Fecha, hora y responsable: 11 de diciembre de 2026, 23:04 a 23:12 (hora local), Winderson con asistencia de Claude.
- Revisor: Walther (pendiente).
- Commit o revisión exacta: rama `fix/ui-ux-eva2-revision`. Primero `f679238`; después el commit que agrega este registro, que añade `android:windowSoftInputMode="adjustResize"` a `MainActivity`.
- Entorno: app Android real sin placa.
- Hardware, sistema operativo y versiones: Galaxy S24 Ultra (SM-S928B), Android 17, 1080×2340 a 450 dpi, navegación con tres botones, teclado Samsung. APK debug compilada en `DESKTOP-PG6C87R`.
- Condiciones iniciales, red, alimentación y permisos: APK instalada con `adb install -r` (sin desinstalar ni borrar datos). En el teléfono ya existe el usuario local ficticio de R01, cuya contraseña no está a mano. Configuración original del teléfono (tema oscuro, letra 1,0, giro automático) restaurada al terminar.
- Comando o procedimiento reproducible: `adb shell cmd uimode night no|yes`; `adb shell settings put system font_scale 2.0`; `settings put system accelerometer_rotation 0` y `user_rotation 1` para horizontal; tocar cada campo con `adb shell input tap`; `adb exec-out screencap -p`; `adb shell uiautomator dump` para medir límites (1 dp = 2,8125 px); `adb shell dumpsys window` para el modo de teclado de la ventana y el marco del IME.
- Resultado esperado: el campo enfocado queda entre la barra de estado y el teclado; nada se dibuja bajo la barra de estado; los clicables miden al menos 48×48 dp; los textos dicen qué pasó y qué hacer.
- Resultado observado:
  - **Defecto con `f679238`:** la ventana usaba `adjust=pan` (el manifiesto no declaraba `windowSoftInputMode`). Con el teclado abierto (marco del IME `[0,1332]-[1080,2340]`), Android desplazaba toda la ventana 179 px hacia arriba y además la app restaba el teclado con `safeDrawingPadding()`. Resultado: la cara de la mascota quedaba detrás de la hora de la barra de estado y había una franja vacía de unos 64 dp sobre el teclado. Captura [telefono/10-acceso-teclado-antes-adjustpan-claro.png](telefono/10-acceso-teclado-antes-adjustpan-claro.png).
  - **Con `adjustResize`:** `dumpsys` muestra `adjust=resize` y el área desplazable va de y=97 (bajo la barra de estado) a y=1332 (borde del teclado), en vertical claro y en vertical oscuro con letra al 200 %. En horizontal va de y=84 a y=494 con el IME en `[96,494]-[2205,1080]`. El campo enfocado queda entero a la vista en los tres casos; «Iniciar sesión» queda bajo el teclado y se alcanza desplazando, como es normal en un formulario. Capturas 11, 12 y 15.
  - **Objetivos táctiles:** «Usuario» y «Contraseña» 320×64 dp (320×88 dp con letra al 200 %); «Iniciar sesión» 320×48 dp (320×54 dp al 200 %). Los valores menores que marca `uiautomator` corresponden a controles recortados por el borde visible, no a su tamaño real.
  - **Letra al 200 %, tema oscuro:** no se corta ninguna palabra; la tarjeta termina antes de la barra de navegación al desplazar hasta abajo. Captura 14.
  - **Error de acceso:** un único intento con un usuario inexistente muestra «Usuario o contraseña incorrectos.» en un aviso con icono, vacía la contraseña y deja el usuario. Captura 13.
  - **Barra de navegación en tema claro:** se ve blanca y el fondo de la app es «papel» (`#F5F5F2`); la diferencia es leve.
  - **Teclado Samsung durante la prueba:** un toque de `adb` cayó en la barra del teclado y activó su traductor, que escribió texto en japonés en «Usuario». Se cerró el traductor y se borró el campo; no es un defecto de la app.
- Estado: PASÓ EN SIMULADOR (app real en el teléfono, sin placa) para Acceso, tras corregir el modo de teclado. NO PROBADO: pantalla de registro y Conexión (ver abajo).
- Evidencia: [telefono/10](telefono/10-acceso-teclado-antes-adjustpan-claro.png) (antes), [11](telefono/11-acceso-teclado-adjustresize-claro.png), [12](telefono/12-acceso-horizontal-teclado-claro.png), [13](telefono/13-acceso-error-claro.png), [14](telefono/14-acceso-texto-200-oscuro.png), [15](telefono/15-acceso-teclado-texto-200-oscuro.png).
- Defecto asociado o ajuste acordado: problemas 17 y 18 de [EVA2-ui-ux.md](../../../entrega/EVA2-ui-ux.md#problemas-encontrados). El arreglo de `adjustResize` también aplica al panel (R11), que sigue NO PROBADO.
- Qué no demuestra esta prueba:
  - **Registro («Crea el usuario local»):** NO PROBADO. Solo aparece sin usuario local, y para eso habría que borrar los datos de la app; no se hizo sin permiso.
  - **Conexión (escanear o pegar QR, estados y errores):** NO PROBADO en esta revisión. Requiere iniciar sesión con el usuario ficticio, cuya contraseña no está a mano. La revisión anterior de Conexión está en R01, R05 y R06 (capturas 03 a 09), hecha en la rama `ui-ux-eva2`, antes del cambio de `adjustResize`.
  - No se probó con navegación por gestos ni con otro teclado.

### R13 · Registro y Conexión en el teléfono, con un usuario local nuevo

- ID de prueba / tarea: revisión de las pantallas a las que se llega sin emparejar (issue #19), continuación de R12.
- Fecha, hora y responsable: 11 de diciembre de 2026, 23:15 a 23:22 (hora local), Winderson con asistencia de Claude.
- Revisor: Walther (pendiente).
- Commit o revisión exacta: rama `fix/ui-ux-eva2-revision`, APK de `1d6af41` (con `adjustResize`).
- Entorno: app Android real sin placa.
- Hardware, sistema operativo y versiones: Galaxy S24 Ultra (SM-S928B), Android 17, 1080×2340 a 450 dpi, teclado Samsung.
- Condiciones iniciales, red, alimentación y permisos: con autorización de Winderson se borraron solo los datos de la app con `adb shell pm clear io.github.wmrdev.petiot`; eso quitó el usuario ficticio anterior y el permiso de cámara. Se creó un usuario local nuevo solo para esta prueba; queda en el almacén del teléfono, no en ningún servidor, y su contraseña no se documenta. Ninguna cuenta en servicios externos. En las capturas desde las 23:17 se tapó un icono de notificación de otra app en la barra de estado.
- Comando o procedimiento reproducible: mismas herramientas que R12. Para escribir se usó `adb shell input text` campo por campo, cerrando el teclado antes de cada toque (un punto en el texto activaba la traducción del teclado Samsung, así que se usaron valores sin puntos).
- Resultado esperado: el registro valida usuario y contraseñas con mensajes claros; Conexión explica qué hacer, rechaza un QR inválido sin efectos, informa el permiso de cámara denegado y nada queda tapado por el teclado ni las barras.
- Resultado observado:
  - **Registro:** sin usuario local la app muestra «Crea el usuario local de esta app.» con «Usuario», «Contraseña» y «Repite la contraseña» (320×64 dp) y «Crear usuario» (320×48 dp). Contraseñas distintas: «Las contraseñas no coinciden.». Contraseña de 6 caracteres: «La contraseña debe tener entre 8 y 128 caracteres.», y se vacían las dos contraseñas. Con datos válidos entra directo a Conexión. Capturas 16, 17 y 18.
  - **Conexión sin emparejar:** chip «Sin emparejar», ayuda con el LED y los 15 s, «Escanear» 106×48 dp, «Contenido del QR» 320×64 dp, «Emparejar» desactivado hasta escribir, «Cerrar sesión» 48×48 dp. El chip sigue duplicado en el encabezado y en la tarjeta (problema 7). Captura 19.
  - **Teclado en «Contenido del QR», vertical claro:** el encabezado queda fijo (y=97 a 278) y el área desplazable va de y=278 a y=1332, el borde del teclado; el campo queda entero encima. Captura 20.
  - **QR inválido** (texto sin formato de oferta): «El QR no contiene una oferta válida para esta plataforma. Pide una oferta nueva a la mascota y vuelve a escanearla.» con chip «Con problemas»; el campo se vacía. Igual que los problemas 8 y 9. Captura 21.
  - **Escanear sin permiso:** aparece el diálogo de permiso del sistema (sus botones de 46 dp son de Android, no de la app). Con «No permitir», la app dice «Sin permiso de cámara. Puedes pegar el contenido del QR.». No se abrió la cámara para no capturar el entorno. Captura 22.
  - **Letra al 200 %, tema oscuro:** el título y el chip se reparten en dos líneas sin cortar palabras; «Escanear» 155×54 dp. Con el teclado abierto el encabezado fijo ocupa hasta y=407 (unos 110 dp) y el campo queda entero sobre el teclado. Captura 23.
  - **Horizontal, letra al 200 %, teclado abierto:** entre el encabezado fijo (hasta y=265) y el teclado (desde y=494) quedan unos 81 dp. El campo, de 88 dp, se ve y se puede usar, pero su etiqueta «Contenido del QR» queda cortada por arriba. Captura 24.
- Estado: PASÓ EN SIMULADOR (app real en el teléfono, sin placa) para registro y Conexión sin emparejar, con el problema leve de horizontal al 200 %.
- Evidencia: [telefono/16](telefono/16-registro-claro.png) a [telefono/24](telefono/24-conexion-horizontal-teclado-texto-200-oscuro.png).
- Defecto asociado o ajuste acordado: problema 20 de [EVA2-ui-ux.md](../../../entrega/EVA2-ui-ux.md#problemas-encontrados); se confirman los problemas 7, 8 y 9.
- Qué no demuestra esta prueba:
  - Estados que necesitan una oferta bien formada o la placa (emparejamiento en curso, oferta vencida, confirmación vencida, rechazo, sin conexión, identidad cambiada): NO PROBADOS en el teléfono. Escribir una oferta JSON con `adb input text` no es fiable con este teclado. Sus textos están cubiertos por `PanelPresentationTest` y por la galería.
  - El escaneo con la cámara: NO PROBADO.
  - Usuario inválido (caracteres no permitidos) y bloqueo por intentos: NO PROBADOS en el teléfono.
