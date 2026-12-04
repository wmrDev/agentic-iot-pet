# Repetición de las pruebas de transporte (seguimiento D10 de #71)

- ID de prueba / tarea: Q02 (#16), pruebas inestables de transporte en `DeviceClient`.
- Fecha, hora y responsable: 2026-12-04, Claude para Walther.
- Revisor: pendiente.
- Commit o revisión exacta: `56b25fd` (`main` `45ecf5e` más la herramienta de banco).
- Entorno: simulado.
- Hardware, sistema operativo y versiones: PC con Windows 11 y Gradle Wrapper del repositorio. Sin placa ni teléfonos.
- Condiciones iniciales, red, alimentación y permisos: HTTPS en loopback.
- Comando o procedimiento reproducible: diez veces `.\gradlew.bat :shared:desktopTest --rerun --console=plain` y una vez `.\gradlew.bat :simulator:test --rerun --console=plain`.
- Resultado esperado: sin fallos intermitentes.
- Resultado observado: 10 de 10 repeticiones con 153 pruebas de escritorio, 0 fallos y 1 omitida. Simulador: 27 pruebas, 0 fallos.
- Estado: PASÓ EN SIMULADOR.
- Evidencia: este registro.
- Defecto asociado o ajuste acordado: la inestabilidad anotada en la revisión de [#71](https://github.com/wmrDev/agentic-iot-pet/pull/71) no se reprodujo.
- Qué no demuestra esta prueba: que la inestabilidad no pueda aparecer en CI, en otro PC o con más carga, ni nada sobre la red real.
