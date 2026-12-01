# C3-C · Reconexión de la placa

## Regresión antes de implementar · FALLÓ como se esperaba

- ID de prueba / tarea: C3-C, prueba en rojo del presentador de conexión.
- Fecha, hora y responsable: 01-12-2026, 16:23 CLST, Codex CLI.
- Revisor: por registrar.
- Commit o revisión exacta: base `56f45ab` con las pruebas nuevas y las interfaces mínimas sin la lógica de reconexión y reconciliación.
- Entorno: simulado, con reloj virtual y transporte falso. La comprobación adicional de identidad usa HTTPS en loopback.
- Hardware, sistema operativo y versiones: Windows build 26200, Microsoft OpenJDK 17.0.20.1, Gradle 8.13.
- Condiciones iniciales, red, alimentación y permisos: almacén en memoria, base de emparejamiento de prueba y credenciales efímeras generadas para el test.
- Comando: `.\gradlew.bat :shared:desktopTest --tests pet.ui.ConnectionPresenterTest --project-cache-dir .gradle/reconexion-cache --offline --console=plain`.
- Resultado esperado: los casos nuevos reproducen los defectos o la ausencia de comportamiento antes de implementar.
- Resultado observado: 16 pruebas, 10 fallos de aserción. La selección se borró tras el alta incierta y la consulta dio `UNPAIRED` pese a la credencial disponible. Faltaron el backoff, el jitter y las consultas periódicas. Los casos de huella, reanudación y dirección manual también fallaron como se esperaba.
- Estado: **FALLÓ** en la fase en rojo.
- Evidencia: `apps/shared/build/test-results/desktopTest/TEST-pet.ui.ConnectionPresenterTest.xml` de esa ejecución.
- Defecto asociado o ajuste acordado: hallazgo de #69 y requisitos de reconexión de #11 y #28.
- Qué no demuestra esta prueba: los intervalos virtuales no son tiempos medidos en un teléfono, en Windows ni en la placa.

Durante la revisión se reprodujo otro caso con una lectura suspendida. En la primera ejecución de la verificación de apps, `explicitForgetWaitsForAnInFlightProbe` falló porque la llamada retornó sin olvidar el dispositivo mientras el GET ocupaba el bloqueo. Gradle informó 121 casos, 1 fallo y 1 omitido. Android, la compilación de Windows y las 11 pruebas del simulador se completaron en esa ejecución.

La ejecución focalizada con `:shared:desktopTest --tests 'pet.ui.ConnectionPresenterTest.*InFlightProbe' --tests pet.ui.ConnectionPresenterTest.unreadableManualAddressDoesNotBlockThePairedEndpoint` pasó las dos pruebas de lectura en curso y falló en el único caso pendiente. Un alias de dirección ilegible producía `STORAGE_ERROR` aunque el emparejamiento era válido.

## Verificación final de las apps

- ID de prueba / tarea: C3-C, compilación de apps y verificación automática en JVM.
- Fecha, hora y responsable: 01-12-2026, Codex CLI.
- Revisor: revisión estática independiente por agente. Se revisaron también las correcciones posteriores.
- Commit o revisión exacta: `a38aa25`.
- Entorno: Windows build 26200, Microsoft OpenJDK 17.0.20.1, Kotlin 2.2.21, Gradle 8.13 y Android SDK 36. Pruebas con reloj y transporte falsos o HTTPS en loopback según el caso.
- Condiciones iniciales, red, alimentación y permisos: almacén de prueba en memoria para la reconexión, certificados efímeros del servidor local para TLS y caché de proyecto aislada. Compilador Kotlin en proceso en esta sesión.
- Comando: `.\gradlew.bat :androidApp:assembleDebug :desktopApp:compileKotlin :simulator:test :shared:desktopTest --console=plain --project-cache-dir .gradle/reconexion-cache --max-workers 1`.
- Resultado esperado: ambas apps compilan y las suites pasan. Una huella distinta detiene los reintentos y el servidor de prueba no recibe ninguna petición HTTP. El alta incierta conserva la referencia y la consulta autenticada la reconcilia al disponer de credencial.
- Resultado observado: `BUILD SUCCESSFUL`. Android generó la APK de depuración y Windows compiló. Simulador: 11 aprobadas. Kotlin compartido: 123 casos, 122 aprobados, 0 fallos y 1 omitido (`WindowsSecretStoreTest.rejectsUnsupportedOperatingSystem`, aplicable fuera de Windows). Las 19 pruebas del presentador pasaron.
- Estado: **COMPILA** para las apps y **PASÓ EN SIMULADOR** para las suites automáticas.
- Evidencia: `apps/shared/build/test-results/desktopTest/` y `simulator/build/test-results/test/`.
- Defecto asociado o ajuste acordado: en intentos anteriores con esta revisión se observaron un timeout HTTP en `unauthorizedHidesRouteAndMethodBeforeRouting` y un fallo de transporte en `lostReplyRetriesTheSameCommandWithoutExtendingExpression`. Ambos pasaron al repetir la verificación con el mismo código y un trabajador.
- Qué no demuestra esta prueba: cancelación de DNS o E/S nativa en un teléfono, tiempos de recuperación y autonomía en la placa.

La dirección manual admite IPv4 decimal o nombres `.local` en minúsculas, con puerto de 1 a 65 535 en forma canónica. Se guarda como pista separada tras la lectura autenticada. Windows retoma el enlace por sondeo, con una espera de hasta 30 s entre reintentos más el tiempo de la consulta. En Android, una consulta previa puede demorar el primer sondeo al reanudar si el sistema mantiene DNS o E/S nativa en curso. El descubrimiento mDNS queda pendiente.

## Compilación ESP-IDF · COMPILA

- ID de prueba / tarea: C3-C, verificación del firmware base y del binario Unity.
- Fecha, hora y responsable: 01-12-2026, Codex CLI.
- Revisor: por registrar.
- Commit o revisión exacta: firmware de `56f45ab`.
- Entorno: compilación cruzada, objetivo `esp32s3`.
- Hardware, sistema operativo y versiones: Windows build 26200, ESP-IDF 5.5.6, Python 3.11.2, GCC 14.2.0.
- Condiciones iniciales, red, alimentación y permisos: entorno ESP-IDF de PowerShell según `docs/equipo/ENTORNOS.md`. Se retiró `MSYSTEM` de la sesión para activar ESP-IDF y se usó `IDF_CCACHE_ENABLE=0` después de que la compilación con ccache quedara detenida.
- Comandos: `idf.py -C firmware build` e `idf.py -C firmware/test build`.
- Resultado esperado: ambos proyectos generan un binario para ESP32-S3.
- Resultado observado: ambos comandos terminaron con código 0. Se generaron `prueba_usb.bin` y `pet_state_test.bin`.
- Estado: **COMPILA**. Ejecución física y pruebas Unity en placa pendientes.
- Evidencia: `firmware/build/prueba_usb.bin` y `firmware/test/build/pet_state_test.bin` en el entorno de compilación.
- Defecto asociado o ajuste acordado: ajustes de entorno limitados a la sesión de PowerShell.
- Qué no demuestra esta prueba: ejecución de Unity, autonomía o recuperación de Wi-Fi en la placa.

## Banco con ESP32-S3 · NO EJECUTADO

- ID de prueba / tarea: C3-C, tramo de reconexión de #11 y #28.
- Fecha, hora y responsable: por registrar en el banco.
- Revisor: por registrar.
- Commit o revisión exacta: registrar los SHA de la app instalada y del firmware al ejecutar.
- Entorno: físico.
- Hardware, sistema operativo y versiones: ESP32-S3 SuperMini, teléfono Android, PC Windows y punto de acceso. Registrar modelos y versiones reales.
- Condiciones iniciales, red, alimentación y permisos: placa alimentada, modo automático habilitado, clientes emparejados, sesión local abierta en ambas apps y equipos en la misma red. Registrar cómo se corta la red y qué funciones físicas estaban habilitadas.
- Procedimiento reproducible:
  1. Abrir las dos vistas de conexión. Comprobar que ambas muestran «Conectado» y un estado de la placa. Si está habilitado, iniciar un temporizador desde la placa para observar su continuidad.
  2. Cortar el Wi-Fi manteniendo la placa alimentada. Observar en la placa la continuidad del temporizador o de las reacciones automáticas habilitadas. Registrar en Android y Windows el estado sin conexión, el número de intento y el siguiente reintento.
  3. Restaurar el Wi-Fi con ambas apps abiertas. Verificar que la aplicación de Windows y la de Android recuperan el estado sin volver a emparejar. Durante otro corte, usar «Reintentar ahora» tras restaurar la red y observar una consulta inmediata.
  4. Repetir el corte con Android en segundo plano. Restaurar la red y volver a primer plano. Observar una consulta al reanudar y la vuelta a «Conectado». Registrar el tiempo observado en el banco.
  5. Si cambia la IP por DHCP, introducir la nueva `IPv4:puerto` desde la vista de conexión. Verificar el estado autenticado, cerrar y reabrir la app y comprobar que recupera esa dirección. Introducir también una dirección de formato inválido y observar el rechazo en el campo.
- Resultado esperado: la placa sigue funcionando de forma autónoma. Las apps muestran la caída y recuperan el estado autenticado con la huella fijada. Una dirección nueva queda guardada tras la verificación.
- Resultado observado: pendiente. No hay mediciones físicas en esta ejecución.
- Estado: **NO EJECUTADO**.
- Evidencia: pendiente de registrar en banco, sin credenciales ni datos privados.
- Defecto asociado o ajuste acordado: pendiente de banco para #11 y #28.
- Qué no demuestra esta prueba: recuperación de historial y brechas, réplica de lotes o relevo de centro. Requieren sus propias pruebas de integración.
