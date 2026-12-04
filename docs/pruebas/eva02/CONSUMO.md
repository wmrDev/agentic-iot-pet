# Plan de medición de consumo EVA_02

Estado: **NO EJECUTADA**. Este plan fija método, condiciones y registro. Un valor estimado por software nunca se presenta como lectura de un instrumento.

## Placa

Metodología para el **DT-830B**, el único instrumento confirmado en el [inventario](../../hardware/INVENTARIO.md#instrumentos) (28-11). La ejecuta Walther, que tiene el hardware (D21). Si el equipo consigue un medidor USB en línea que deje pasar datos, puede usarse en lugar del DT-830B con las mismas condiciones; se anota marca y modelo.

### Lo que el DT-830B puede y no puede dar

- **Escalas de corriente continua:** el selector tiene 200 mA y 10 A. La de 200 mA va por el borne «mA» y tiene fusible; la de 10 A va por su propio borne. Antes de medir, leer en la carátula y en la etiqueta del equipo qué fusible y qué límite de tiempo indican para 10 A, y anotarlos.
- **Resolución:** en 10 A la pantalla muestra centésimas de amperio, es decir, saltos de **10 mA**. Se anota como la muestra la pantalla (por ejemplo, `0.12 A` = 120 mA), sin agregar decimales que el instrumento no da.
- **Sin retención de mínimo ni de máximo ni promedio:** la pantalla se refresca unas pocas veces por segundo. Las lecturas son valores mostrados, **no picos**: los picos de la transmisión Wi-Fi duran milisegundos y el DT-830B no los ve. Así se declara en el informe.
- **Un solo instrumento:** no se pueden medir corriente y tensión a la vez. La tensión bajo carga se mide en una pasada aparte (ver más abajo).

**Regla de escala:** cualquier condición con Wi-Fi o sonido se mide **solo en 10 A**. Según la hoja de datos de Espressif, la transmisión Wi-Fi del ESP32-S3 tiene picos de varios cientos de mA, que pueden fundir el fusible de la escala de 200 mA aunque la pantalla muestre menos. La escala de 200 mA se usa solo en C1, y solo si en 10 A la lectura se mantuvo en `0.10` o menos durante los 60 s. Cambiar de borne corta la alimentación: la placa se reinicia y la medición empieza de nuevo.

### Montaje

La SuperMini se alimenta y da la consola por el mismo USB-C. El DT-830B va **en serie con el VBUS (5 V)** del cable, sin tocar las líneas de datos, para conservar el log serie.

1. Hace falta un **adaptador USB con el VBUS accesible** (placa de prueba USB con puente o borneras en VBUS), que deje pasar D+ y D−. No figura en el inventario. **No cortar cables** del equipo para esto.
2. Con todo desconectado (sin USB ni placa): cable negro a COM, **cable rojo al borne VΩmA**, selector en Ω. Comprobar que no hay continuidad entre VBUS y GND del adaptador. Con el rojo en el borne de 10 A esta comprobación no sirve.
3. Retirar el puente de VBUS del adaptador, poner el selector en 10 A, **pasar el cable rojo al borne de 10 A** y conectar el DT-830B entre los dos extremos de VBUS.
4. Conectar al PC (siempre el mismo puerto, anotado) y luego la placa. Si la pantalla muestra un signo menos, las puntas están invertidas: es seguro, pero se anota el valor sin signo.
5. Nunca medir corriente en el pin de 3,3 V de la placa ni poner el DT-830B en paralelo (entre VBUS y GND) estando en una escala de corriente: es un cortocircuito.

Si no hay adaptador con VBUS accesible, **E10 queda `NO EJECUTADA`** con ese motivo. No se reemplaza por una estimación.

### Cómo leer: vídeo y muestreo

Como el DT-830B no promedia ni retiene:

1. Grabar con el iPhone 14 la pantalla del DT-830B y el monitor serie (o un reloj) en el mismo cuadro, **60 s por condición**, desde que la condición está estable.
2. Del vídeo, tomar la lectura cada 5 s: 13 valores (de 0 a 60 s).
3. Anotar **mínimo, máximo y mediana** de esos 13 valores, más cualquier valor fuera de lo común con su segundo.
4. Conservar el vídeo fuera del repositorio. En el registro se cita su nombre y duración, sin rostros ni pantallas ajenas.

### Condiciones

El firmware de producto inicia el Wi-Fi y la OLED siempre, así que no tiene un modo «sin radio» ni «sin pantalla». Las condiciones aisladas usan el **firmware de banco H01**, que no inicia la radio. Cada fila anota la imagen usada y su SHA-256.

| ID | Estado | Imagen | Cómo provocarlo |
|---|---|---|---|
| C1 | Base: placa sin radio, solo TTP223 y LED | Banco H01, prueba *TTP223 touch and LED* | Arrancar y no tocar |
| C2 | Wi-Fi asociado, sin cliente | Producto | Placa en la red, app cerrada. Confirmar en el log de ESP-IDF que recibió dirección IP (`sta ip:`) antes de grabar; tapar la IP en el vídeo si se ve |
| C3 | App conectada | Producto | App abierta en el panel, con el teléfono desbloqueado |
| C4 | OLED con imagen fija, sin radio | Banco H01, prueba *OLED border and two eyes* | Arrancar y esperar el dibujo. La diferencia con C1 estima lo que suma la OLED |
| C5 | Sonido, sin radio | Banco H01, prueba *MAX98357A test tone*, volumen 10 % | La prueba alterna 1 s con tono y 1 s sin tono: en cada marca de 5 s, tomar la lectura del segundo con tono más cercano (el log dice `tone on`). **Solo si el MAX98357A y el parlante están confirmados** en el inventario |
| C6 | Uso real con todo activo | Producto | App conectada, aviso manual activado (suena) y ruido ambiente normal |

Si una condición no se puede provocar con el hardware o el firmware disponibles, queda `NO EJECUTADA` con el motivo. Ninguna fila se deduce restando o sumando otras.

**Condiciones comparables entre filas:** mismo PC y puerto USB, mismo cable y adaptador, mismo montaje en la protoboard, temperatura ambiente anotada, y entre 2 y 5 minutos desde el arranque antes de empezar a grabar.

### Tensión bajo carga (pasada aparte)

Primero desconectar el USB, retirar el DT-830B de la serie y reponer el puente de VBUS. **Antes de tocar VBUS y GND, pasar el cable rojo del borne de 10 A al borne VΩmA**: si se queda en 10 A, las puntas ponen en cortocircuito el USB del PC, sea cual sea la posición del selector. Luego poner el DT-830B en **20 V de continua** y conectarlo entre VBUS y GND del adaptador:

- anotar la tensión en C1 y en C6 (o C5), leída del mismo modo con vídeo de 60 s;
- si en la pasada de sonido hubo reinicios, anotar `reset_reason` del log.

Si el DT-830B no permite ver una caída breve durante el sonido, se escribe «no medida»: no se deduce de la ausencia de reinicios.

### Registro

Un registro por sesión en `docs/pruebas/resultados/AAAA-MM-DD-EVA02-E10-placa.md`, con la [plantilla](../PLANTILLA_RESULTADO.md), más esta tabla:

| ID | Imagen y SHA-256 | Escala | Lecturas (13) | Mín. (mA) | Mediana (mA) | Máx. (mA) | Vídeo | Observaciones |
|---|---|---|---|---|---|---|---|---|
| C1 | | 10 A / 200 mA | | | | | | |
| C2 | | 10 A | | | | | | |
| C3 | | 10 A | | | | | | |
| C4 | | 10 A | | | | | | |
| C5 | | 10 A | | | | | | |
| C6 | | 10 A | | | | | | |

| Tensión VBUS | C1 | C6 o C5 |
|---|---|---|
| Mín. / mediana / máx. (V) | | |

Para el informe: los valores son corriente media aparente en la línea de 5 V, con la resolución del DT-830B y sin picos. No sirven para dimensionar una batería; para eso haría falta un instrumento con registro.

<a id="telefono"></a>

## Teléfono

Android no ofrece una lectura de instrumento del consumo de una app. Se registran dos datos y se etiquetan por separado:

1. **Observación directa:** porcentaje de batería al inicio y al final de E11, hora exacta y temperatura ambiente aproximada. Pantalla apagada, sin cargar, mismas apps abiertas en ambos teléfonos.
2. **Estimación por software:** si ADB funciona, al terminar E11:

```powershell
adb shell dumpsys batterystats --charged io.github.wmrdev.petiot
```

Antes de empezar, `adb shell dumpsys batterystats --reset` deja limpio el contador. El resultado se anota como **estimación del sistema operativo**, nunca como medición física.

### Registro

| Teléfono | Batería inicial (%) | Batería final (%) | Duración (min) | Ahorro de batería | Estimación batterystats | Observaciones |
|---|---|---|---|---|---|---|
| INFINIX ZERO 30 5G | | | | | | |
| Galaxy S24 Ultra | | | | | | |

Una diferencia de 1 % en 30 min está dentro de la resolución del indicador: no permite comparar teléfonos ni concluir que la app consume poco.
