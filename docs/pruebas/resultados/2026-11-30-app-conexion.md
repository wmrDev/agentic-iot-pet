# Registro de prueba

- ID de prueba / tarea: C2-C, conexión y emparejamiento de apps ([T03 #6](https://github.com/wmrDev/agentic-iot-pet/issues/6) y [V02 #10](https://github.com/wmrDev/agentic-iot-pet/issues/10)).
- Fecha, hora y responsable: 2026-12-01 09:20 CLST (UTC−3), Codex CLI.
- Revisor: revisión estática por un agente independiente (D10). Los hallazgos se cubren con pruebas JVM..
- Commit o revisión exacta: `4da294f3db03a4167fa6f5012a22d45cd89fabcb`. Base de la fase roja: `0744519` con `ConnectionPresenterTest.kt` antes de implementar el presentador.
- Entorno: compilación local y servidor HTTPS simulado en loopback, sin placa ni proveedor.
- Hardware, sistema operativo y versiones: Windows, Microsoft OpenJDK 17.0.20.1, Gradle Wrapper 8.13, Kotlin 2.2.21, Android SDK 36.
- Condiciones iniciales, red, alimentación y permisos: certificados temporales generados en ejecución, tokens aleatorios de prueba y `SecretStore` en memoria para el flujo HTTPS. El SDK se seleccionó con `ANDROID_HOME` y la caché con `GRADLE_USER_HOME`.
- Comando o procedimiento reproducible:
  - Fase roja: `.\gradlew.bat :shared:desktopTest --tests pet.ui.ConnectionPresenterTest --console=plain --max-workers=2`.
  - Compilación y suites: `.\gradlew.bat :androidApp:assembleDebug :desktopApp:compileKotlin :simulator:test :shared:desktopTest --console=plain`.
  - Control del diff: `git diff --check`.
- Resultado esperado: alta únicamente tras respuesta 200 válida, con reintento exacto tras 202. La plataforma incorrecta o la huella distinta no alcanzan las rutas HTTP. El estado se muestra tras una consulta autenticada. La revocación elimina los dos alias tras confirmación y un 401 aislado conserva el emparejamiento.
- Resultado observado:
  - Fase roja: `:shared:compileTestKotlinDesktop` falló por referencias a `createConnectionPresenter` y `ConnectionStatus` todavía ausentes.
  - Regresiones reproducidas antes de la corrección: la orden de expresión del simulador se rechazó por una serialización incompleta. En JVM, el 401 de un POST con envío directo llegó sin cuerpo accesible y el olvido de una huella ilegible volvió a fallar al leer el almacén.
  - Verificación final: `BUILD SUCCESSFUL`. Se generó `apps/androidApp/build/outputs/apk/debug/androidApp-debug.apk` y compiló Windows. El simulador aprobó sus 6 pruebas. En la suite JVM, 99 pasaron, 0 fallaron y `rejectsUnsupportedOperatingSystem` se omitió por ejecutarse en Windows.
  - Los cinco casos de `ConnectionPresenterTest` comprobaron plataforma y huella incorrectas con cero peticiones, reintento exacto tras 202, restauración del emparejamiento, autorrevocación incluso con respuesta perdida, segundo 401 en una petición distinta y olvido explícito de una huella ilegible.
  - El manifiesto combinado declaró `INTERNET` y `CAMERA`, con las capacidades de cámara opcionales. `git diff --check` y `git diff --cached --check` terminaron sin hallazgos.
- Estado: PASÓ EN SIMULADOR para los flujos HTTPS. Compilación Android y Windows aprobada. Ejecución en los equipos objetivo y en la placa NO EJECUTADA.
- Evidencia: `apps/shared/src/desktopTest/kotlin/pet/ui/ConnectionPresenterTest.kt`. Informes generados localmente en `apps/shared/build/reports/tests/desktopTest/` y `simulator/build/reports/tests/test/`.
- Defecto asociado o ajuste acordado: un dispositivo seleccionado por instalación, dirección de la oferta y autorrevocación del cliente actual. El índice de selección guarda solo el identificador del dispositivo en `SecretStore`. Uso de [ZXing Android Embedded 4.3.0](https://github.com/journeyapps/zxing-android-embedded) y su decodificador [ZXing 3.4.1](https://github.com/zxing/zxing), ambos Apache-2.0. El flujo Android incluye pegado si se deniega la cámara. En OpenJDK, si el cuerpo del 401 de la autorrevocación no está accesible, se confirma con un GET fijado. Ante un error de lectura cifrada, el borrado es explícito.
- Qué no demuestra esta prueba: ejecución visual en las apps, acceso a cámara o comportamiento del sensor en una placa, conectividad entre equipos de la LAN y ESP32-S3, aprovisionamiento USB o una expresión aplicada de extremo a extremo.

## Pruebas manuales pendientes

| Procedimiento | Esperado | Estado |
| --- | --- | --- |
| En Android, iniciar sesión y abrir la pantalla. Pulsar «Escanear», denegar el permiso y usar el pegado. Repetir concediendo el permiso y escaneando una oferta QR de prueba. | La cámara se solicita al pulsar. Denegar conserva el pegado. Escanear entrega el QR al mismo flujo de alta. | NO EJECUTADA |
| En Windows y Android, usar ofertas autorizadas para su plataforma y completar el toque en la placa. Reiniciar la app y actualizar el estado. | Dirección, cliente y estado comprobado reaparecen a partir del emparejamiento seguro. | NO EJECUTADA |
| Cambiar el certificado por uno con otra clave, cortar la red y revocar el cliente desde la app en escenarios separados. | El cambio de huella bloquea el enlace. El corte se muestra como error. Una revocación confirmada quita el acceso. | NO EJECUTADA |
| Integrar el recorrido de expresión de [T03](../../../openspec/changes/02-secure-device/specs/02-secure-device/spec.md) y revisar estados visuales de [V02](../../../openspec/changes/03-study-sync/specs/03-study-sync/spec.md) en los equipos objetivo. | Estado confirmado con la placa y escenarios visuales revisados. | NO EJECUTADA |
