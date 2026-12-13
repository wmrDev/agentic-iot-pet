# Guion de la demo EVA_02

Preparado por Maximiliano para [R02 #19](https://github.com/wmrDev/agentic-iot-pet/issues/19) según el reparto D21. Sigue el [recorrido propuesto de EVA2.md](EVA2.md#recorrido-propuesto) y lo concreta con quién habla, quién opera, qué evidencia respalda cada paso y qué hacer si algo falla. El [guion general](GUION.md) cubre funciones posteriores (Windows, voz y agentes) que no forman parte de esta demo.

**Supuestos a confirmar con Walther:** que la demo dura unos **12 minutos más preguntas** y que se hace con los dos Android y la placa real. Si el tiempo es otro, se recortan primero los bloques marcados como opcionales.

**Actualizado el 13-12 con lo que funcionó en la placa** ([tabla de pruebas](EVA2-tabla-pruebas.md)). La demo muestra en vivo solo lo que ya pasó en hardware y declara el resto. Tres condiciones del montaje:

- **Sin micrófono:** el INMP441 no entrega datos y, activo, cuelga el bus de la OLED y la placa deja de responder por red. Se usa la imagen con el micrófono desactivado.
- **Sin sonido:** el MAX98357A no se adquirió. La señal física es el LED y la cara.
- **Toque rápido:** la placa ignora un toque de más de 300 ms al confirmar. Tocar y soltar enseguida.

## Reparto

Cada integrante explica algo **fuera de su foco**, como pide la rúbrica (indicador 13). Los temas son los que cada uno anotó en [#30](https://github.com/wmrDev/agentic-iot-pet/issues/30).

| Integrante | Opera | Explica de su foco | Explica fuera de su foco |
|---|---|---|---|
| Walther | INFINIX y PC con el monitor serie | Contrato, emparejamiento y seguridad del enlace | Autonomía de la placa (T04), en el bloque 4 |
| Winderson | Galaxy S24 Ultra | Interfaz: panel, estados y confirmación | Reproducción de T00 desde un clon limpio, en el bloque 1 |
| Maximiliano | Placa: toque en el TTP223 y corte de red | Pruebas, niveles de evidencia, consumo y límites | Permiso de control de T01, en el bloque 3 |

## Antes de entrar a la sala

- [ ] **Revisiones identificadas:** commit y SHA-256 de la APK, commit y SHA-256 de la imagen de firmware. La misma APK en los dos teléfonos.
- [ ] **Imagen de firmware con el micrófono desactivado** (`CONFIG_PET_MIC_*_GPIO=-1`), como la del [registro del 11-12](../pruebas/resultados/2026-12-11-oled-parpadeo-i2s.md). Comprobar antes de entrar: cara parpadeando en la OLED y respuesta a ping desde el PC.
- [ ] **Placa:** aprovisionada en la red de la demo, con los dos Android emparejados y confirmados con el toque. Placa alimentada por el PC si se quiere el log a la vista.
- [ ] **Red:** router o hotspot probado ese día. Anotar si es el hotspot de un teléfono, porque cortar su Wi-Fi corta la red.
- [ ] **Datos de prueba:** usuario y contraseña inventados para la demo. Nada personal en las pantallas, ni notificaciones.
- [ ] **Respaldo abierto en el PC:** la [tabla de pruebas](EVA2-tabla-pruebas.md), los registros de banco y el vídeo del corte de 5 minutos, si existe.
- [ ] **Ensayo:** los tres hicieron el recorrido completo al menos una vez con cronómetro.

## Bloques

| # | Tiempo | Bloque | Habla | Opera |
|---|---|---|---|---|
| 0 | 1 min | Problema y equivalencias | Walther | — |
| 1 | 2 min | Instalación y acceso | Winderson | Winderson, Walther |
| 2 | 2 min | Conexión segura y lecturas | Walther | Walther |
| 3 | 2 min | Aviso con toque y orden sin toque | Maximiliano y Winderson | Winderson, Maximiliano |
| 4 | 2,5 min | Autonomía en la placa | Walther | Maximiliano |
| 5 | 1,5 min | Seguridad y rechazos | Maximiliano | — |
| 6 | 1 min | Evidencia y límites | Maximiliano, cierra Walther | — |

### 0. Problema y equivalencias · Walther

- **Mostrar:** la placa con su cara en la OLED y el diagrama del enlace.
- **Decir:** el Pet acompaña el estudio y reacciona al ruido. La pauta pide un segundo microcontrolador; aquí es la app Android, y la «comunicación serial» es Wi-Fi local con HTTPS y JSON (tabla de equivalencias de EVA2.md).

### 1. Instalación y acceso · Winderson

- **Mostrar:** la misma APK en el INFINIX (Android 14) y en el Galaxy (confirmar si es Android 16 o 17 antes de decirlo). Iniciar sesión en uno; mostrar que con una contraseña incorrecta no entra y no se ve el estado.
- **Decir:**
  - la contraseña se guarda como verificador PBKDF2 con sal, no en texto plano;
  - **fuera de su foco:** cómo reprodujo T00 desde un clon limpio (APK, simulador y app abierta). Es la prueba de que otro integrante puede compilar el proyecto (#32).
- **Respaldo:** [E01](../pruebas/resultados/2026-11-28-EVA02-E01-infinix-galaxy.md) y [login #58](../pruebas/resultados/2026-11-29-T05-login-local.md).
- **Si falla el login en vivo:** mostrar el registro de los tests y decirlo como test automático, no como prueba en el teléfono.

### 2. Conexión segura y lecturas · Walther

- **Mostrar:** el INFINIX con «Conectada · identidad verificada», el estado de la placa (expresión, umbral, modo de aviso y sesión) y el historial leído de la placa. Es lo que pasó en hardware el 11-12.
- **Decir:**
  - la app reconoce la placa por la huella de su clave (pin SPKI) antes de enviar un solo byte, y cada teléfono tiene su propia credencial, que se puede revocar;
  - **el nivel de sonido no es una medición:** el micrófono está desactivado porque falló. No hacer palmadas ni presentar el «0 %» como lectura.
- **Respaldo:** [emparejamiento con el INFINIX, 11-12](../pruebas/resultados/2026-12-11-emparejamiento-infinix.md), [cliente #64](../pruebas/resultados/2026-11-30-t03-client-sim.md) y [Room #68](../pruebas/resultados/2026-11-30-t05-room.md).
- **Si no conecta en vivo:** mostrar las capturas del registro del 11-12 y decir que son de esa sesión.

### 3. Aviso con toque y orden sin toque · Maximiliano y Winderson

Es lo que pasó con la placa el 09-12 en el Galaxy. El cambio de umbral no se probó con la placa: queda como opcional, solo si se ensaya antes.

- **Mostrar:**
  1. Winderson activa el aviso manual en el Galaxy; la app pide confirmar en la mascota.
  2. Maximiliano toca el TTP223 **rápido** dentro de los 15 s; el LED se enciende y la app muestra el aviso aplicado.
  3. Winderson vuelve al modo automático y Maximiliano confirma con otro toque; el LED se apaga.
  4. Winderson pide de nuevo el aviso manual y nadie toca: a los 15 s se cancela y el modo no cambia. Es un rechazo sin efecto en vivo.
- **Ojo:** el historial muestra «Confirmación física» también en el paso 4, aunque nadie tocó (defecto conocido). No señalar esa línea como éxito.
- **Decir (Maximiliano, fuera de su foco):** el permiso de control de T01.
  - Solo un cliente manda a la vez; el permiso dura 6 s y la app lo renueva cada 2 s.
  - Cada permiso nuevo sube la época, y una orden de una época anterior se rechaza.
  - Cada orden lleva `request_id` y secuencia: un reintento devuelve la respuesta original sin repetir el efecto.
- **Respaldo:** registro del 09-12 con el Galaxy ([#88](https://github.com/wmrDev/agentic-iot-pet/pull/88), en revisión), [firmware #77](../pruebas/resultados/2026-12-01-fw-estudio.md) y [órdenes #70](../pruebas/resultados/2026-11-30-fw-ordenes.md).
- **Si la orden no llega a la placa:** mostrar el mismo flujo en el simulador y decir que es simulación.

### 4. Autonomía en la placa · Walther

Lo que pasó en la placa el 11-12, sin red ni teléfono.

- **Mostrar:** Maximiliano opera el TTP223 y la sesión cambia en la placa y en el panel:
  - un toque breve inicia la sesión;
  - un doble toque la pausa y otro la reanuda;
  - un toque con la sesión en pausa la termina (D14);
  - mantener más de 0,8 s enciende el LED de escucha.
- **Corte de red (opcional):** solo si E09 se ensayó antes. Cortar el Wi-Fi con la placa encendida y mostrar que la sesión sigue en la placa. Si no se ensayó, no hacerlo en vivo: decir que la reconexión está probada en tests automáticos y que E09 quedó NO EJECUTADA.
- **Decir (Walther, fuera de su foco):** la autonomía de T04.
  - La sesión de estudio vive en la placa.
  - Si se reinicia con una sesión activa, queda «interrumpida» sin inventar la duración.
  - Un toque en pausa termina la sesión (D14).
  - En la placa corren 105 tests Unity de esta lógica, todos aprobados.
- **Respaldo:** [T04 en la placa, 11-12](../pruebas/resultados/2026-12-11-T04-placa.md) y [reconexión #72](../pruebas/resultados/2026-11-30-reconexion.md).

### 5. Seguridad y rechazos · Maximiliano

- **Mostrar:** el resultado de la batería de conformidad en el PC (11 casos en verde contra el simulador). Contra la placa solo se ejecuta en vivo si se ensayó antes.
- **Decir:**
  - el rechazo sin efecto ya se vio en vivo en el bloque 3 (orden sin toque);
  - la batería prueba 401, 403, 400, 413, 415 y 409 sin efecto, y el reintento exacto, **en simulación**; contra la placa queda NO EJECUTADA si no se corrió;
  - los datos del dispositivo están cifrados en el teléfono y sin respaldo en la nube, y la placa solo mide intensidad relativa: no guarda ni envía audio.
- **Respaldo:** [conformidad](../pruebas/T03-conformidad.md) y la [revisión de seguridad Q02](../pruebas/Q02-revision-seguridad.md).

### 6. Evidencia y límites · Maximiliano; cierra Walther

- **Mostrar:** la [tabla de pruebas](EVA2-tabla-pruebas.md#resumen-por-nivel) con el resumen por nivel.
- **Decir (Maximiliano):**
  - qué se probó en la placa real, qué en simulación y qué no se ejecutó, con esas palabras;
  - los límites declarados:
    - el micrófono falló y, activo, interfiere con la OLED;
    - no hubo amplificador, así que no hay sonido;
    - E02–E09 completas, E09 y el consumo quedaron sin ejecutar;
    - la réplica no envía por red (D19);
    - la partición de la placa está sin cifrar ante acceso físico.
- **Cierre (Walther):** resumen de una frase y paso a preguntas. Anotar las preguntas y los ajustes pedidos en [#30](https://github.com/wmrDev/agentic-iot-pet/issues/30) (indicador 15).

## Reglas para hablar de la evidencia

- Decir «en simulación» o «en QEMU» cuando lo sea. Nunca presentar una simulación como prueba en la placa.
- Si algo falla en vivo, decirlo, mostrar el respaldo y seguir. Un fallo honesto vale más que una demo adornada.
- No mostrar credenciales, la huella completa ni la contraseña Wi-Fi.
