# Registro de uso de IA

Qué se pidió y qué se corrigió. No incluir claves, datos privados ni conversaciones completas.

## 27-11-2026 · V01, issue #3 (Claude Code)

**Pedido:** implementar la especificación aprobada de V01 como mockup HTML local navegable (conexión, estudio, chat, estado y flujo EVA02 con login, lecturas, historial, umbral y aviso, con datos simulados), reutilizando la cara monocroma de 128×64; primero reproducir en Chromium que faltaban los recorridos, luego implementar y verificar cuatro escenarios. Sin red, hardware ni instalaciones.

**Ajuste pedido:** suavizar el ceño de la cara «Concentrada».

**Cambios resultantes:**

- El ceño pasó de caer 9 px a 3 px, en párpados y cejas.
- El mockup muestra la cara embebiendo `cara-mascota.html` en un `iframe`; el boceto sigue funcionando como HTML independiente.

**Correcciones durante el trabajo (detectadas por el agente):**

- A 320 px las líneas de estado con icono se medían solapadas; se alinearon con flex.
- Al cambiar de pantalla los avisos podían quedar fuera de vista; ahora la vista se sitúa en la navegación.
- Un reintento de enlace fallido tras un corte dejaba de indicar que los datos eran antiguos.

**Evidencia:** `docs/pruebas/resultados/2026-11-27-V01-mockup.md`.

**Pendiente de personas:** revisión de Walther, prueba en el OLED real.

- 27-11-2026: Winderson aclaró que el trabajo debe ejecutarlo Codex directamente. Codex integró la corrección, ajustó la espera de navegación de la prueba y verificó 18/18 en Chromium.

- 27-11-2026: Codex aplicó directamente la revisión de Walther sobre gestos T04, confirmación, pausa, interrupción y captura. La suite de Chromium pasó 20/20.
- 28-11-2026: tras la revisión de código (agente), el equipo, a pedido de Walther, movió este registro a `docs/equipo/`, lo limpió, actualizó el registro de pruebas, regeneró `cara-mascota.png` con los estados vigentes y corrigió el enlace de la tarea 3.1. Pendiente: prueba en el OLED físico.
