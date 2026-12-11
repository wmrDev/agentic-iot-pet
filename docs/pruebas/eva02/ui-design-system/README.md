# Design system y rediseño de la app · registro de prueba

Parte de #10. Relacionado con #3 y #17. Detalle de tokens y componentes en [design-system.md](../../../diseno/design-system.md).

Todos los datos de las capturas son de muestra (simulación): no hay placa, credenciales, QR reales ni datos privados.

## Capturas

| Momento | Fuente | Ruta | Estado |
|---|---|---|---|
| Antes · Galaxy | Capturas de la versión anterior, ya registradas | [evidencia-sin-placa/android](../evidencia-sin-placa/android/) (`pet-iot-galaxy-registro.png`, `pet-iot-galaxy-conexion.png`) | Existentes |
| Después · galería de escritorio | `./gradlew :desktopApp:runGallery --args="--capturas docs/pruebas/eva02/ui-design-system/despues/galeria"` | `despues/galeria/` | Pendiente de generar en un equipo con la compilación completa |
| Después · Galaxy S24 Ultra | Winderson, con la APK de esta rama | `despues/galaxy-s24-ultra/` | Pendiente |

Capturas que faltan del Galaxy S24 Ultra (sin placa, usuario ficticio):

1. `01-acceso.png`: pantalla de acceso.
2. `02-conexion-sin-emparejar.png`: Conexión con el campo del QR vacío.
3. `03-conexion-qr-invalido.png`: después de pegar texto inválido.
4. `04-acceso-texto-200.png`: acceso con el tamaño de letra del sistema al máximo.
5. `05-acceso-oscuro.png`: acceso con el tema oscuro del sistema.

El panel con datos solo aparece con una mascota emparejada; sus estados se documentan con la galería.

## Registro

- ID de prueba / tarea: V02 design system y rediseño de la interfaz (#10).
- Fecha, hora y responsable: 11 de diciembre de 2026, Winderson con asistencia de Claude. Revisión de Walther pendiente.
- Revisor: Walther (pendiente).
- Commit o revisión exacta: rama `design-system`, se completa al cerrar la revisión.
- Entorno: simulado (simulador del proyecto y galería con datos de muestra).
- Hardware, sistema operativo y versiones: GitHub Actions `windows-2025` para la compilación y las pruebas. Galaxy S24 Ultra para las capturas del después, pendiente.
- Condiciones iniciales, red, alimentación y permisos: sin placa. Sin red hacia la mascota.
- Comando o procedimiento reproducible: `./gradlew :shared:desktopTest :desktopApp:compileKotlin :androidApp:assembleDebug :simulator:test`, y la galería con `./gradlew :desktopApp:runGallery`.
- Resultado esperado: compila, pasan las 145 pruebas de escritorio previas, las nuevas de `PanelPresentationTest` y las 19 del simulador. La galería muestra todos los estados mínimos pedidos.
- Resultado observado: pendiente. En el entorno donde se escribió el cambio no se pudo compilar (sin acceso a `dl.google.com` ni Android SDK); la verificación se hace en la CI del PR.
- Estado: NO EJECUTADA.
- Evidencia: pendiente (ejecución de la CI del PR y capturas).
- Defecto asociado o ajuste acordado: ninguno por ahora.
- Qué no demuestra esta prueba: no prueba el panel con una placa real ni la confirmación física en el sensor; no mide contraste en pantalla (las razones son calculadas) ni reemplaza una prueba con lector de pantalla.
