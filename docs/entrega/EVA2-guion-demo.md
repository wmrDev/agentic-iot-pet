# Guion de la demo EVA_02

Preparado por Maximiliano para [R02 #19](https://github.com/wmrDev/agentic-iot-pet/issues/19) según el reparto D21. Sigue el [recorrido propuesto de EVA2.md](EVA2.md#recorrido-propuesto) y lo concreta con quién habla, quién opera, qué evidencia respalda cada paso y qué hacer si algo falla. El [guion general](GUION.md) cubre funciones posteriores (Windows, voz y agentes) que no forman parte de esta demo.

**Supuestos a confirmar con Walther:** que la demo dura unos **12 minutos más preguntas** y que se hace con los dos Android y la placa real. Si el tiempo es otro, se recortan primero los bloques marcados como opcionales.

## Reparto

Cada integrante explica algo **fuera de su foco**, como pide la rúbrica (indicador 13). Los temas son los que cada uno anotó en [#30](https://github.com/wmrDev/agentic-iot-pet/issues/30).

| Integrante | Opera | Explica de su foco | Explica fuera de su foco |
|---|---|---|---|
| Walther | INFINIX y PC con el monitor serie | Contrato, emparejamiento y seguridad del enlace | Autonomía de la placa (T04), en el bloque 4 |
| Winderson | Galaxy S24 Ultra | Interfaz: panel, estados y confirmación | Reproducción de T00 desde un clon limpio, en el bloque 1 |
| Maximiliano | Placa: toque en el TTP223 y corte de red | Pruebas, niveles de evidencia, consumo y límites | Permiso de control de T01, en el bloque 3 |

## Antes de entrar a la sala

- [ ] **Revisiones identificadas:** commit y SHA-256 de la APK, commit y SHA-256 de la imagen de firmware. La misma APK en los dos teléfonos.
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
| 2 | 2 min | Conexión segura y lecturas | Walther | Walther, Maximiliano |
| 3 | 2 min | Umbral y aviso con toque | Maximiliano y Winderson | Winderson, Maximiliano |
| 4 | 2,5 min | Corte de red y autonomía | Walther | Maximiliano |
| 5 | 1,5 min | Rechazo sin efecto y seguridad | Maximiliano | Walther |
| 6 | 1 min | Evidencia y límites | Maximiliano, cierra Walther | — |

### 0. Problema y equivalencias · Walther

- **Mostrar:** la placa con su cara en la OLED y el diagrama del enlace.
- **Decir:** el Pet acompaña el estudio y reacciona al ruido. La pauta pide un segundo microcontrolador; aquí es la app Android, y la «comunicación serial» es Wi-Fi local con HTTPS y JSON (tabla de equivalencias de EVA2.md).

### 1. Instalación y acceso · Winderson

- **Mostrar:** la misma APK en el INFINIX (Android 14) y en el Galaxy (Android 16). Iniciar sesión en uno; mostrar que con una contraseña incorrecta no entra y no se ve el estado.
- **Decir:**
  - la contraseña se guarda como verificador PBKDF2 con sal, no en texto plano;
  - **fuera de su foco:** cómo reprodujo T00 desde un clon limpio (APK, simulador y app abierta). Es la prueba de que otro integrante puede compilar el proyecto (#32).
- **Respaldo:** [E01](../pruebas/resultados/2026-11-28-EVA02-E01-infinix-galaxy.md) y [login #58](../pruebas/resultados/2026-11-29-T05-login-local.md).
- **Si falla el login en vivo:** mostrar el registro de los tests y decirlo como test automático, no como prueba en el teléfono.

### 2. Conexión segura y lecturas · Walther

- **Mostrar:** el panel conectado con el nivel de sonido actual y el historial guardado en Room. Maximiliano hace una palmada para que cambie la lectura.
- **Decir:** la app reconoce la placa por la huella de su clave (pin SPKI) antes de enviar un solo byte. Cada teléfono tiene su propia credencial, que se puede revocar.
- **Respaldo:** [cliente #64](../pruebas/resultados/2026-11-30-t03-client-sim.md), [Room #68](../pruebas/resultados/2026-11-30-t05-room.md) y [eventos #71](../pruebas/resultados/2026-11-30-sync-impl.md).
- **Si el INMP441 sigue sin funcionar:** la lectura se queda fija. Decirlo y mostrar el [registro del banco](../pruebas/resultados/2026-11-28-H01-inmp441.md); no simular el cambio.

### 3. Umbral y aviso con toque · Maximiliano y Winderson

- **Mostrar:**
  1. Winderson cambia el umbral en el Galaxy; la app muestra «Confirma en la mascota».
  2. Maximiliano toca el TTP223 dentro de los 15 s; el cambio aparece aplicado.
  3. Winderson activa el aviso manual sin que nadie toque; a los 15 s se cancela y no cambia nada.
  4. Winderson vuelve al modo automático.
- **Decir (Maximiliano, fuera de su foco):** el permiso de control de T01.
  - Solo un cliente manda a la vez; el permiso dura 6 s y la app lo renueva cada 2 s.
  - Cada permiso nuevo sube la época, y una orden de una época anterior se rechaza.
  - Cada orden lleva `request_id` y secuencia: un reintento devuelve la respuesta original sin repetir el efecto.
- **Respaldo:** [firmware #77](../pruebas/resultados/2026-12-01-fw-estudio.md), [panel #76](../pruebas/resultados/2026-12-01-app-panel.md) y [órdenes #70](../pruebas/resultados/2026-11-30-fw-ordenes.md).
- **Si la orden no llega a la placa:** mostrar el mismo flujo en el simulador y decir que es simulación.

### 4. Corte de red y autonomía · Walther

- **Mostrar:** Maximiliano corta el Wi-Fi con la placa encendida. La app indica la desconexión; la placa sigue (un toque inicia la sesión y un doble toque la pausa o reanuda). Al volver la red, la app se reconecta y el historial muestra los eventos del corte sin duplicados.
- **Decir (Walther, fuera de su foco):** la autonomía de T04.
  - La sesión de estudio vive en la placa.
  - Si se reinicia con una sesión activa, queda «interrumpida» sin inventar la duración.
  - Un toque en pausa termina la sesión (D14).
- **Respaldo:** [T04/D14](../pruebas/resultados/2026-11-30-t04-d14.md), [reconexión #72](../pruebas/resultados/2026-11-30-reconexion.md) y el registro de E09 si existe.
- **Opcional si falta tiempo:** mostrar solo el vídeo del corte de 5 minutos.

### 5. Rechazo sin efecto y seguridad · Maximiliano

- **Mostrar:** Walther ejecuta desde el PC una petición con una credencial desconocida o una orden repetida con otro cuerpo. La placa responde 401 o 409 y la cara de la mascota no cambia.
- **Decir:**
  - el rechazo no revela estado y no tiene efecto;
  - la batería de conformidad (E08) prueba los mismos casos contra el simulador y la placa con un solo comando;
  - los datos del dispositivo están cifrados en el teléfono y sin respaldo en la nube, y la placa solo mide intensidad relativa: no guarda ni envía audio.
- **Respaldo:** [conformidad](../pruebas/T03-conformidad.md) y la revisión de seguridad Q02.

### 6. Evidencia y límites · Maximiliano; cierra Walther

- **Mostrar:** la [tabla de pruebas](EVA2-tabla-pruebas.md#resumen-por-nivel) con el resumen por nivel.
- **Decir (Maximiliano):**
  - qué se probó en la placa real, qué en simulación y qué no se ejecutó, con esas palabras;
  - los límites declarados: la réplica sin envío por red (D19), la partición de la placa sin cifrar ante acceso físico y, si sigue así, el consumo sin medir.
- **Cierre (Walther):** resumen de una frase y paso a preguntas. Anotar las preguntas y los ajustes pedidos en [#30](https://github.com/wmrDev/agentic-iot-pet/issues/30) (indicador 15).

## Reglas para hablar de la evidencia

- Decir «en simulación» o «en QEMU» cuando lo sea. Nunca presentar una simulación como prueba en la placa.
- Si algo falla en vivo, decirlo, mostrar el respaldo y seguir. Un fallo honesto vale más que una demo adornada.
- No mostrar credenciales, la huella completa ni la contraseña Wi-Fi.
