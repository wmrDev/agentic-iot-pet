# Design system y rediseño de la app · registro de prueba

Parte de #10. Relacionado con #3 y #17. Detalle de tokens y componentes en [design-system.md](../../../diseno/design-system.md).

Todos los datos de las capturas son de muestra (simulación): no hay placa, credenciales, QR reales ni datos privados. En el teléfono se usó un usuario local ficticio creado solo para estas capturas.

## Capturas

| Momento | Fuente | Ruta | Estado |
|---|---|---|---|
| Antes · Galaxy | Capturas de la versión anterior, ya registradas | [evidencia-sin-placa/android](../evidencia-sin-placa/android/) (`pet-iot-galaxy-registro.png`, `pet-iot-galaxy-conexion.png`) | Existentes |
| Después · galería de escritorio | `./gradlew :desktopApp:runGallery --args="--capturas docs/pruebas/eva02/ui-design-system/despues/galeria"` | [despues/galeria/](despues/galeria/) | Generadas: 28 PNG |
| Después · Galaxy S24 Ultra | APK debug de esta rama instalada por `adb`, capturas con `adb exec-out screencap -p` | [despues/galaxy-s24-ultra/](despues/galaxy-s24-ultra/) | Generadas: 5 PNG |

Galería: componentes en tema claro y oscuro, los estados 01 a 20 en tema claro, y tres estados (03 inicio, 02 sesión en curso, 16 historial con brecha) también en tema oscuro y con texto al 200 %.

Galaxy S24 Ultra (sin placa, usuario ficticio):

1. `01-acceso.png`: pantalla de acceso, tema claro, letra del sistema 1.0.
2. `02-conexion-sin-emparejar.png`: Conexión con el campo del QR vacío, chip «Sin emparejar».
3. `03-conexion-qr-invalido.png`: después de pegar texto inválido; muestra «El QR no contiene una oferta válida para esta plataforma.» y el chip «Con problemas».
4. `04-acceso-texto-200.png`: acceso con el tamaño de letra del sistema al máximo (`font_scale` 2.0); el formulario se desplaza sin solapar textos.
5. `05-acceso-oscuro.png`: acceso con el tema oscuro del sistema.

El panel con datos solo aparece con una mascota emparejada; sus estados se documentan con la galería.

## Registro

- ID de prueba / tarea: V02 design system y rediseño de la interfaz (#10).
- Fecha, hora y responsable: 11 de diciembre de 2026, entre las 17:15 y las 17:35 (hora local), Winderson con asistencia de Claude. Revisión de Walther pendiente.
- Revisor: Walther (pendiente).
- Commit o revisión exacta: `30812c5` en la rama `design-system` (código probado; este registro y las capturas se agregan en el commit siguiente, sin cambios de código).
- Entorno: simulado (pruebas JVM, simulador del proyecto, galería con datos de muestra y app Android real sin placa).
- Hardware, sistema operativo y versiones:
  - CI: GitHub Actions `windows-2025`, job `gradle` en verde sobre `30812c5`.
  - Equipo local: Windows 11 Home 10.0.26300, Microsoft OpenJDK 17.0.21, Android SDK plataforma 36 y Build Tools 35.0.0, ADB 37.0.4.
    - Aclaración agregada después (rama `ui-ux-eva2`): ese equipo es el PC de escritorio de Winderson (Kirito), `DESKTOP-PG6C87R`, no el de Walther. El teléfono también es de Winderson.
  - Teléfono: Galaxy S24 Ultra (SM-S928B), Android 17 (SDK 37), pantalla 1080×2340 a 450 dpi.
- Condiciones iniciales, red, alimentación y permisos: sin placa. Sin red hacia la mascota. Teléfono por USB con depuración USB autorizada. Se desinstaló la versión anterior de la app (firmada con otra clave de depuración) y se instaló la APK de esta rama sin datos previos. El tema y el tamaño de letra del sistema se cambiaron por `adb` solo para las capturas y se restauraron después (letra 1.0, tema oscuro).
- Comando o procedimiento reproducible:
  - `./gradlew :shared:desktopTest :simulator:test :desktopApp:compileKotlin :androidApp:assembleDebug`
  - `./gradlew :desktopApp:runGallery --args="--capturas docs/pruebas/eva02/ui-design-system/despues/galeria"`
  - `adb install` de `apps/androidApp/build/outputs/apk/debug/androidApp-debug.apk`; creación de un usuario local ficticio; pegado de texto inválido en «Contenido del QR»; `adb shell settings put system font_scale 2.0` y `adb shell cmd uimode night yes|no` para las variantes; `adb exec-out screencap -p` para cada captura.
- Resultado esperado: compila, pasan las pruebas de escritorio previas, las nuevas de `PanelPresentationTest` y las del simulador. La galería muestra todos los estados mínimos pedidos. La app instalada muestra Acceso y Conexión con el nuevo diseño, también con letra grande y tema oscuro.
- Resultado observado:
  - Compilación local: BUILD SUCCESSFUL para la APK debug, `:desktopApp:compileKotlin` y la galería.
  - `:shared:desktopTest`: 164 pruebas, 0 fallos, 0 errores, 1 omitida (`WindowsSecretStoreTest.rejectsUnsupportedOperatingSystem`, solo aplica fuera de Windows). Incluye las 11 nuevas de `PanelPresentationTest`, todas aprobadas.
  - `:simulator:test`: 27 pruebas, 0 fallos.
  - Las cifras previstas antes de compilar (145 y 19) estaban mal calculadas; el cambio solo agrega `PanelPresentationTest`.
  - Galería: 28 capturas generadas sin errores.
  - Galaxy S24 Ultra: las 5 capturas coinciden con lo esperado; el texto al máximo no se solapa y el tema oscuro se aplica.
- Estado: PASÓ EN SIMULADOR (compilación, pruebas automáticas, galería y app en el teléfono sin placa). No es una prueba en hardware de la mascota.
- Evidencia: CI del PR #90 sobre `30812c5`; [despues/galeria/](despues/galeria/) y [despues/galaxy-s24-ultra/](despues/galaxy-s24-ultra/).
- Defecto asociado o ajuste acordado: dos detalles visuales observados en el teléfono, sin corregir en este cambio:
  - Con tema claro, los iconos de la barra de estado del sistema (hora, batería) se ven blancos sobre el fondo claro y casi no se leen.
  - Con tema oscuro, la barra de navegación del sistema queda gris claro y no sigue el fondo de la app.
- Qué no demuestra esta prueba:
  - NO PROBADO: el panel con datos reales de una mascota emparejada (solo con datos de muestra en la galería).
  - NO PROBADO: la confirmación física con el toque en el sensor de la placa.
  - No mide contraste en pantalla (las razones son calculadas) ni reemplaza una prueba con lector de pantalla.
