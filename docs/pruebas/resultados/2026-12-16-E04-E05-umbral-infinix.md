# Registro de prueba

- ID de prueba / tarea: E04 · Ajuste de umbral y E05 · Confirmación física ([fichas](../eva02/FICHAS.md)) · #6, #8, R02 #19.
- Fecha, hora y responsable: 16-12-2026, 19:49–19:53 (UTC−3), Walther (Claude capturó el log serie y redactó).
- Revisor: pendiente (integrante distinto de Walther).
- Commit o revisión exacta: firmware de [E12 del 16-12](2026-12-16-E12-banco-placa.md) (`2f08adc-dirty`, SHA-256 `8d22b62c…6c4e27`). APK anterior al rediseño (#90, `30812c5`): sus pantallas todavía muestran «Umbral y avisos» y «Estado de la mascota», textos que #90 retiró. No es la APK de `main`; su hash no se calculó.
- Entorno: físico, integrado Android↔placa.
- Hardware, sistema operativo y versiones: INFINIX X6731 (Android 14), ESP32-S3 SuperMini en 192.168.1.103, mismo router. Sin INMP441 ni MAX98357A.
- Condiciones iniciales, red, alimentación y permisos: placa alimentada por USB desde el PC y arrancada a las 19:43 (corte de [E08](2026-12-16-E08-conformidad-placa.md)), así que el historial de la app muestra minutos desde ese arranque. INFINIX emparejado el 11-12 con sesión iniciada. Log serie capturado por USB durante toda la prueba.
- Comando o procedimiento reproducible: pestaña Inicio del Panel. 1) Leer el umbral. 2) Pedir 0,5. 3) Toque breve dentro de 15 s. 4) Pedir 0,7 sin tocar. 5) Pedir 0,7 y tocar después de los 15 s. 6) Pedir 0,6 con el dedo apoyado desde antes y soltar después. 7) Escribir 0 y 1,5.
- Resultado esperado: cambio aplicado una sola vez y solo tras un toque nuevo dentro del plazo; cancelación sin efecto en los demás casos; un toque nuevo después del vencimiento recupera su función local ([T04_PLACA §3](../T04_PLACA.md)); la app no envía valores fuera de (0, 1].
- Resultado observado:
  1. Campo vacío; panel conectado ([captura](2026-12-16-E04-E05/01-antes.jpg)).
  2. Con 0,5: «Confirma en la mascota el cambio de umbral a 0,5», controles bloqueados durante la espera ([captura](2026-12-16-E04-E05/02-pendiente-0-5.jpg)).
  3. Tras el toque: «La mascota aplicó la orden» ([captura](2026-12-16-E04-E05/03-aplicado-0-5.jpg)). El historial registra en el minuto 6:10 «Toque», «Configuración cambiada» y «Confirmación física»; el estado muestra «Umbral activo · 50 %» ([captura](2026-12-16-E04-E05/05-toque-tardio-estudio.jpg)).
  4. Con 0,7 sin toque: no se aplicó (el umbral siguió en 50 %), pero la app mostró «No se pudo confirmar el resultado de la orden» en lugar de «La confirmación se canceló» ([captura](2026-12-16-E04-E05/04-sin-toque-0-7.jpg)).
  5. Con 0,7 y toque después del plazo: no se aplicó (umbral en 50 %) y el toque inició una sesión de estudio (log: `study session=1 phase=1` a 442 s de uptime; historial «7:21 · Estudio · En curso») ([captura](2026-12-16-E04-E05/05-toque-tardio-estudio.jpg)). Es lo esperado para un toque nuevo después del vencimiento: recupera su función local. La sesión se terminó después a mano (`phase=3`, «7:53 · Terminada»).
  6. Con 0,6 y contacto previo: «La confirmación se canceló» ([captura](2026-12-16-E04-E05/06-contacto-previo-0-6.jpg)). El historial lo anota como «8:23 · Confirmación física», igual que una confirmación aplicada.
  7. Con 0 y 1,5: campo en rojo y «Ingresa un umbral mayor que 0 y menor o igual a 1»; la app no envió la orden ([0](2026-12-16-E04-E05/07-invalido-0.jpg), [1,5](2026-12-16-E04-E05/08-invalido-1-5.jpg)). Texto no numérico: no probado.
- Estado: PASÓ EN HARDWARE el cambio con toque, la cancelación sin toque, la cancelación con contacto previo y el rechazo de valores inválidos en la app, con dos defectos de presentación (abajo). NO EJECUTADA la reacción con estímulos por debajo y por encima del umbral (sin micrófono), el rechazo `INVALID_MESSAGE` de un umbral inválido desde la placa (la app no lo envía; cubierto en QEMU, [#77](2026-12-01-fw-estudio.md)) y la variante de perder el permiso durante la espera.
- Evidencia: capturas en [`2026-12-16-E04-E05/`](2026-12-16-E04-E05/) (sin datos privados) y este registro. El log serie solo trae las líneas de estudio y de voz; la confirmación se ve en el historial de la app.
- Defecto asociado o ajuste acordado (ya propuestos el 09-12, sin decisión): (a) al vencer sin toque la app dice «No se pudo confirmar el resultado» en vez de «se canceló»; (b) el historial pone «Confirmación física» tanto si se aplicó como si se canceló.
- Qué no demuestra esta prueba: E04/E05 en el Galaxy, sonido, umbral con estímulos reales, ni que el valor sobreviva a un reinicio.
