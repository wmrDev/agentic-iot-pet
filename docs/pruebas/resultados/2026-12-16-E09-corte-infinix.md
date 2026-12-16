# Registro de prueba

- ID de prueba / tarea: E09 · Corte de red, recuperación y eventos ([ficha](../eva02/FICHAS.md)) · #8, #9, #11, #28, R02 #19.
- Fecha, hora y responsable: 16-12-2026, 20:00–20:07 (UTC−3), Walther (Claude capturó el log serie y redactó).
- Revisor: pendiente (integrante distinto de Walther).
- Commit o revisión exacta: firmware de [E12 del 16-12](2026-12-16-E12-banco-placa.md) (`2f08adc-dirty`). APK anterior al rediseño (#90, `30812c5`): sus pantallas todavía muestran «Umbral y avisos» y «Estado de la mascota», textos que #90 retiró. No es la APK de `main`; su hash no se calculó.
- Entorno: físico, integrado Android↔placa.
- Hardware, sistema operativo y versiones: INFINIX X6731 (Android 14), ESP32-S3 SuperMini en 192.168.1.103, mismo router. Sin INMP441 ni MAX98357A.
- Condiciones iniciales, red, alimentación y permisos: placa alimentada todo el tiempo por el USB del PC, mismo arranque que [E04/E05](2026-12-16-E04-E05-umbral-infinix.md). INFINIX emparejado, sesión iniciada, app en primer plano. El corte fue apagar el Wi-Fi del teléfono; la placa siguió en la red.
- Comando o procedimiento reproducible: iniciar estudio desde la app; apagar el Wi-Fi del INFINIX; tocar la placa dos veces durante el corte; encender el Wi-Fi; observar la reconexión, el temporizador y el historial; terminar el estudio.
- Resultado esperado: la placa sigue la sesión sin red; la app marca el corte, no presenta datos viejos como actuales, se recupera sola por GET sin reenviar órdenes y muestra cada evento una vez.
- Resultado observado:
  1. Estudio iniciado a las ~20:01 (`study session=2 phase=1` en el log; app «En curso 0:06 / 25:00») ([captura](2026-12-16-E09/01-antes-estudio.jpg), [historial](2026-12-16-E09/02-antes-historial.jpg)).
  2. Sin red, la app mostró «Sin conexión · últimos datos disponibles», el temporizador quieto en el último valor leído (0:20) y Pausar/Terminar deshabilitados ([captura](2026-12-16-E09/03-sin-red.jpg)). No presenta el dato viejo como actual.
  3. Al volver el Wi-Fi la app se reconectó sola («Conectada · identidad verificada») y mostró «En curso 4:40»: la placa siguió contando durante el corte ([captura](2026-12-16-E09/04-reconectado.jpg)). No se observó ninguna orden reenviada: el historial no trae cambios que nadie pidió.
  4. Historial tras reconectar: cada evento aparece una vez, sin duplicados; el fin del estudio quedó registrado una vez («22:56 · Estudio · Terminada»; log `phase=3 elapsed=321415 ms`) ([antes de terminar](2026-12-16-E09/05-historial-reconectado.jpg), [después](2026-12-16-E09/06-historial-terminada.jpg)).
  5. Los dos toques dados durante el corte **no aparecen** en el historial. El firmware registra un evento por cada gesto reconocido (`pet_app.c`, `events_record`), así que la placa no reconoció esos contactos como gesto. Causa probable, sin confirmar: contactos de entre 300 y 800 ms, que no son toque (≤ 300 ms) ni sostenido (≥ 800 ms) y se descartan sin aviso (defecto ya propuesto el 09-12).
  6. Log de la placa: un `esp_tls_create_server_session failed` a las ~20:01:35, compatible con una conexión cortada a mitad del handshake al apagar el Wi-Fi; la placa siguió aceptando conexiones después.
- **Duración del corte:** el temporizador pasó de 0:20 (último dato antes del corte) a 4:40 (ya reconectado), así que el corte duró **menos de 4 min 20 s**, no los 5 min de la ficha. Las horas exactas de apagado y encendido no se anotaron.
- Estado: PASÓ EN HARDWARE la autonomía de la placa, la señal de corte en la app y la reconexión automática sin duplicados, con un corte de menos de 5 min. NO EJECUTADO: corte de 5 min completo, eventos generados durante el corte (los toques no se registraron), dirección alternativa, reinicio de placa con nuevo `boot_id`, Galaxy.
- Evidencia: capturas en [`2026-12-16-E09/`](2026-12-16-E09/) y este registro.
- Defecto asociado o ajuste acordado: toque de entre 300 y 800 ms descartado sin aviso (propuesto el 09-12, sin decisión).
- Qué no demuestra esta prueba: el criterio de 5 min, que un evento generado sin red llegue después a la app, ni el comportamiento con la app en segundo plano o la pantalla bloqueada (E11).
