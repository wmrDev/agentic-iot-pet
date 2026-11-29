# Inventario y validación física

Estado basado en lo confirmado por Walther; **pedido, carrito y recepción física son estados distintos**. No incluye precios. La tabla siguiente indica el estado del pedido, no la recepción: ver «Confirmación de recepción · junta del 28-11».

| Elemento | Estado conocido | Uso |
|---|---|---|
| ESP32-S3 SuperMini | Adquirida | Firmware, WiFi, sensores y salidas |
| INMP441 | Adquirido | Intensidad relativa del sonido por I2S |
| Parlante 3 W / 4 Ω | Adquirido | Sonidos mediante amplificador |
| SX1308 | Adquirido; sin uso previsto | Reservado; alimentación actual por USB |
| MAX98357A | Compra separada pendiente de confirmar | Amplificador I2S para el parlante |
| OLED blanca 1,3 pulgadas, 128×64 | Seleccionada en carrito Afel | Expresiones. La recibida el 28-11 es azul, con SH1106 comprobado (ver abajo) |
| Protoboard 400 puntos, LED rojo, tira de pines | Carrito Afel preparado | Montaje y señalización |
| Jumpers macho–macho 20 cm | Carrito Afel preparado | Conexiones del prototipo |
| Alicate cortante, fuente USB-C 5 V / 3 A | Carrito Afel preparado | Montaje y alimentación |
| TTP223, jumpers macho–hembra y resistencias | Pedido MechatronicStore confirmado | Contacto, señales y LED/micrófono |
| Capacitores, cable paralelo y cable USB de datos | Pedido MechatronicStore confirmado | Alimentación, audio y programación |
| Caja, multímetro, pila 9 V y kit de soldadura | Pedido MechatronicStore confirmado | Protección, medición y montaje |

La caja recomendada fue 158×90×60 mm; confirmar la variante efectivamente recibida. No hay motor de vibración, batería interna ni zumbador en el diseño vigente.

## Registro de recepción

Por completar al montar: fotografía, marca/serigrafía, variante, fecha de recepción, responsable y prueba individual. Si la lista de pedido real difiere, actualizarla con evidencia y revisar el software afectado.

Avance al 25-11 (parcial): ESP32-S3 SuperMini identificada (revisión v0.2, flash 4 MB, PSRAM 2 MB) y soldada; TTP223 soldado y medido; LED con 330 Ω probado con alimentación directa. Ver [mediciones](../pruebas/resultados/2026-11-25-H01-preliminar.md) y [placa](../pruebas/resultados/2026-11-25-T00-prueba-usb.md). Faltan fotografías, serigrafía y el resto de componentes. Pinout previsto, sin confirmar: TOUCH en GPIO4, LED en GPIO5. (El 28-11 se comprobaron en banco; ver abajo.)

## Confirmación de recepción · junta del 28-11

Estado al 27-11: según la guía del sábado, Winderson tiene la placa; Maximiliano no ha visto el material. Solo se marca «confirmado» lo que tiene evidencia; el resto se completa en la junta, mirando cada pieza. Lo que no aparezca queda «no recibido», no «adquirido».

| Elemento | Evidencia antes de la junta | ¿Presente el 28-11? | Variante o serigrafía | Consecuencia si falta |
|---|---|---|---|---|
| ESP32-S3 SuperMini | Confirmada: identificada con esptool y soldada (25-11, Winderson) | Sí | Chip `ESP32-S3 FH4R2`: 4 MB de flash, 2 MB de PSRAM cuádruple, rev. v0.2. Llegó con la flash en blanco | Sin banco ni pruebas en placa |
| Cable USB de datos | Confirmado: la placa se detectó en `COM12` el 25-11 (conector y origen por anotar en la junta) | Sí | Cable de datos; carga y monitor por `COM12` | Sin carga ni monitor |
| TTP223 | Confirmado por relato de Winderson (25-11), sin fotografía: soldado y medido | Sí | Activo alto y momentáneo ([H01 2.1](../pruebas/resultados/2026-11-28-H01-ttp223-led.md)) | Sin gestos (H01 2.1, T04) |
| LED + resistencia de 330 Ω | Confirmado por relato de Winderson (25-11), sin fotografía: probado con alimentación directa | Sí | Resistencia medida en 316 Ω | Sin indicador de escucha |
| OLED 1,3" 128×64 | Por confirmar (figuraba en carrito) | Sí | Módulo `1.30" IIC V2.2`, **azul** (no blanca), controlador **SH1106** en 0x3C ([H01 2.2](../pruebas/resultados/2026-11-28-H01-oled.md)) | Sin H01 2.2; la cara queda en simulación |
| INMP441 | Por confirmar (figuraba como adquirido) | Sí | Módulo de 6 pines; prueba funcional **fallida** por falta de reloj en SCK, en diagnóstico ([H01 2.3](../pruebas/resultados/2026-11-28-H01-inmp441.md)) | Sin H01 2.3 ni reacción acústica |
| MAX98357A | Por confirmar (compra separada sin confirmar) | No revisado en la junta | | Sin H01 2.4, sonidos ni A01 |
| Parlante 3 W / 4 Ω | Por confirmar (figuraba como adquirido) | No revisado en la junta | | Igual que el MAX98357A |
| Protoboard y jumpers | Por confirmar (carrito y pedido) | Sí | Protoboard de 400 puntos y jumpers | Montaje solo soldado |
| Fuente USB-C 5 V / 3 A | Por confirmar (carrito) | No revisado en la junta | | Alimentar desde el PC; anotarlo en E10 |
| Caja | Por confirmar (pedido; recomendada 158×90×60 mm) | No revisado en la junta | Medidas reales | Sin efecto en el banco |

### Instrumentos

| Instrumento | Evidencia antes de la junta | ¿Presente el 28-11? | Marca y modelo | Consecuencia si falta |
|---|---|---|---|---|
| Multímetro | Hay al menos uno: Winderson midió tensiones el 25-11 (marca y modelo sin registrar) | Sí | DT-830B (sin zumbador de continuidad) | Sin continuidad ni tensiones: no se energiza ningún módulo |
| Escala de corriente del multímetro (10 A) | Por confirmar | Sí | El DT-830B tiene escalas de 200 mA y 10 A; E10 no se ejecutó | E10 de corriente queda `NO EJECUTADA` |
| Medidor USB en línea | No figura en ningún pedido | No revisado en la junta | | E10 solo con el multímetro en serie, o `NO EJECUTADA` |
| Adaptador USB-UART de 3,3 V | No figura en ningún pedido | No usado | No hizo falta: el USB no se cayó con firmware cargado | Paso 1.5 de la hoja de banco `NO EJECUTADA` |

Completado el 28-11 con lo revisado en la junta. Queda pendiente: revisar el MAX98357A, el parlante, la fuente y la caja; pasar las fotos de serigrafía a los registros de H01. La tabla inicial conserva el estado del pedido. **D08 y `AGENTS.md` todavía dicen «SH1106 por verificar»; actualizarlos queda para una decisión del equipo.**

## Antes de fijar el pinout

- Identificar memoria y pines de la placa real; conservar USB y condiciones de arranque.
- Verificar dirección I2C y controlador de la pantalla con una prueba gráfica.
- TTP223 en modo momentáneo para medir duración del contacto.
- INMP441 alimentado a 3,3 V y configuración I2S validada.
- MAX98357A con alimentación adecuada, masas comunes y parlante entre sus salidas; no unir una salida de parlante a GND.
- Comprobar polaridad de capacitores, resistencia de LED y continuidad antes de energizar.
- Registrar consumo y estabilidad con WiFi, pantalla y audio simultáneos.

No se publica un mapa de pines supuesto. T03 lo documentará después de verificar el lote. El simulador permite avanzar en software, pero no valida ninguna conexión física.
