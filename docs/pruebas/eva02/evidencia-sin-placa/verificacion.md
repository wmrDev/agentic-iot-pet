# EVA2 · Verificación sin placa

## R01 y V03 · Galaxy

- Fecha y responsable de la sesión: 2 de diciembre de 2026, Winderson con asistencia de Codex. Revisión independiente pendiente.
- Revisión: `48662cb`, variante local de prueba con identificador de aplicación y nombre de lanzador distintos.
- Entorno físico: Galaxy S24 Ultra (SM-S928B), Android 16, arm64-v8a. Galaxy conectado por USB y ADB. Sin placa.
- Compilación: `./gradlew :androidApp:assembleDebug --console=plain` en Linux con JDK 17 y Android SDK 36. La compilación base y la variante terminaron con código 0. La compilación base registró una excepción de un hilo auxiliar de KSP y avisos al procesar símbolos nativos. Se generó la APK.
- Instalación: `adb install --user 0` devolvió `Success`. El arranque de `pet.MainActivity` devolvió `Status: ok`.
- SHA-256 de la variante instalada: `93ca8d59fbc5ae9c8d7892722c6e4391a4fa64d51bcd1b7d2478fc5c1868ab12`.
- Acceso local: Winderson creó el usuario y se observó la pantalla de conexión. Título, instrucciones y acciones legibles con los ajustes actuales del Galaxy.
- Cámara: al elegir **No permitir**, Android mantuvo el permiso denegado. La app mostró «Sin permiso de cámara. Puedes pegar el contenido del QR.» y mantuvo accesible el campo de entrada.
- Formato: se introdujo texto sintético inválido por el campo. La app mostró «El QR no contiene una oferta válida para esta plataforma.» El campo quedó vacío y la pantalla siguió disponible.
- Estado: **PASÓ EN HARDWARE** para este recorrido local del Galaxy. Evidencia en [android](android/). Pendientes el permiso concedido con lectura de un QR real, la conexión y el panel, la accesibilidad ampliada y el segundo Android.

## V01 · Mockup móvil

- Revisión del mockup: `84357b6` de `feat/V01-cara`.
- Entorno: Chromium 158 en Arch Linux, viewport emulado de 390 × 844 CSS px para las capturas.
- Procedimiento: abrir `docs/diseno/mockup.html`, conectar la placa simulada, entrar con un usuario ficticio, enviar una lectura, solicitar un umbral, confirmar y cortar el enlace.
- Resultado: se observaron los cinco estados. El umbral vigente pasó de 0,60 a 0,90 después de confirmar y el corte dejó el enlace en «Sin conexión».
- Suite original: `node docs/diseno/probar-mockup.mjs`, 20 pruebas aprobadas y 0 fallidas.
- Estado: **PASÓ EN SIMULADOR**. Evidencia en [mockup](mockup/). Las capturas corresponden al prototipo web. El panel de la APK y la confirmación física quedan pendientes.

## R01 · Windows

- Revisión: `48662cb`. El trabajo Gradle de [GitHub Actions](https://github.com/wmrDev/agentic-iot-pet/actions/runs/46891433007) terminó correctamente en `windows-2025`, con compilación de la app de escritorio.
- La apertura interactiva en Windows está **NO EJECUTADA** en esta sesión. El procedimiento está en la [guía R01](R01-instalacion.md).
