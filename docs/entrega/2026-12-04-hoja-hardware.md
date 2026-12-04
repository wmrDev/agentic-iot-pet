# Hoja de sesión de hardware · 4 o 5 de diciembre

Ejecuta Walther, que tiene el hardware (D21). Reúne el orden de trabajo; el procedimiento de cada paso está en el documento enlazado. **Nada de esta hoja está ejecutado.**

## Antes de empezar

| Revisar | Si falta |
|---|---|
| ESP32-S3, cable de datos, protoboard, OLED, TTP223, LED, INMP441, DT-830B | — |
| MAX98357A y parlante (sin confirmar en el [inventario](../hardware/INVENTARIO.md)) | Bloques E y E06 quedan `NO EJECUTADA` |
| Adaptador USB con VBUS accesible (no figura en el inventario) | E10 queda `NO EJECUTADA` ([CONSUMO](../pruebas/eva02/CONSUMO.md#placa)) |
| INFINIX cargado; router o hotspot sin aislamiento entre clientes | Sin bloque C |
| Galaxy S24 Ultra (lo tiene Winderson, que está en otro lugar) | Los casos en Galaxy quedan `NO EJECUTADA` hasta que lo preste |
| iPhone 14 para grabar | — |

Antes de cada carga: comprobar que el puerto es `VID_303A` (un teléfono también aparece como `COM`). Si el chip queda en modo de descarga, reconectar el USB. Para tocar cables, desconectar el USB.

## Pines comprobados en banco

| Señal | GPIO | Evidencia |
|---|---|---|
| TTP223 | 4 | [H01 TTP223 y LED](../pruebas/resultados/2026-11-28-H01-ttp223-led.md) |
| LED (330 Ω) | 5 | Mismo registro |
| OLED SDA / SCL (SH1106, 0x3C) | 8 / 9 | [H01 OLED](../pruebas/resultados/2026-11-28-H01-oled.md) |
| INMP441 SCK / WS / SD | 10 / 11 / 12 | Continuidad medida; la prueba funcional [falló](../pruebas/resultados/2026-11-28-H01-inmp441.md) |
| MAX98357A BCLK / LRC / DIN | sin asignar | Elegirlos y anotarlos antes del bloque E |

El pinout sigue sin aprobación formal del equipo.

## Orden de trabajo

El orden pone primero lo que no pide recablear y lo que desbloquea la demo.

| # | Bloque | Imagen | Procedimiento | Cierra |
|---|---|---|---|---|
| A | Tests Unity en la placa. **Borran la NVS**: van antes del alta | `unity` | [T04_PLACA §1](../pruebas/T04_PLACA.md) | #8 (parte) |
| B | Producto: arranque, gestos, sesión, D14, OLED. Tres reinicios para E12 | `producto` | [T04_PLACA §2–3](../pruebas/T04_PLACA.md), [E12](../pruebas/eva02/FICHAS.md) | #7, #8 |
| C | Wi-Fi por USB, `:shared:benchPair` (cliente de PC y QR para el INFINIX), E01, E02, E05, E09 | `producto` | [conformidad](../pruebas/T03-conformidad.md), [FICHAS](../pruebas/eva02/FICHAS.md) | #5, #29 |
| D | INMP441: medir 3,3 V en el pad 10, la fila 24 y el SCK; corregir y repetir silencio y palmadas | `h01-sck`, luego `h01-mic` | [registro INMP441](../pruebas/resultados/2026-11-28-H01-inmp441.md) | #7; habilita E03 y E04 |
| E | MAX98357A: continuidad, tono, reinicios | compilar con los pines elegidos | [H01_BANCO](../hardware/H01_BANCO.md) | #7; habilita E06 |
| F | Consumo C1–C6 y tensión bajo carga | `h01-ttp-led`, `h01-oled`, `producto` | [CONSUMO](../pruebas/eva02/CONSUMO.md#placa) | #29 |
| G | E07 y E08 con cliente de PC; E11 | `producto` | [conformidad](../pruebas/T03-conformidad.md) | #6, #16 |

**El primer cliente debe ser el de banco.** El USB solo emite ofertas con la placa sin clientes; si el INFINIX o Windows se emparejan antes, `:shared:benchPair` responde `ALREADY_PAIRED` y E08 queda bloqueada hasta borrar los clientes. Pasos en [conformidad](../pruebas/T03-conformidad.md). La herramienta está probada solo contra la placa simulada; abrir el puerto USB podría reiniciar la placa (pendiente de [#75](https://github.com/wmrDev/agentic-iot-pet/pull/75)).

Si el tiempo no alcanza, el recorrido de la demo es A → B → C.

## Imágenes preparadas

Imágenes de firmware compiladas el 04-12 desde `main` en `45ecf5e`, con ESP-IDF v5.5.6 en Windows. La APK se recompiló desde `b4cc2b3` (acceso en español). Compilar no equivale a probar. Si `main` cambia o se recompila, hay que anotar el hash nuevo.

| Imagen | SHA-256 |
|---|---|
| `producto` | `2a0680098827b5dba6614f15d11938a0c39f2d92b65786d6b8d4004b6c0a4f91` |
| `unity` | `3c8101e99aabffa97e372d4c4db10ebc42067c65c067e3342637404f289e6e56` |
| `h01-ttp-led` | `0c6e7a21be6cd7c943891cb3194deaa3b5024ac24ba994df3a51e1cafb3a40ec` |
| `h01-sck` | `7e0e89ce96f13ce5ee8d78057b6f9488fbe53bc3db6485109762b37a1830e07d` |
| `h01-mic` | `b05d57b282b392b945455ee27711e17b61ccb1fcb68fa97eee46625c583b3b3c` |
| `h01-oled` | `15f9de908806df6d2426730a3398ac5797081349e42f423ee61d089e8820f267` |
| `APK debug` (con el acceso en español) | `04638facb02606d0898ee518c1d1271a446edeadf8ad4870a25c91972139bac4` |

Cargar una imagen ya compilada, desde la terminal «ESP-IDF 5.5.6», en la carpeta del proyecto de la imagen (`firmware`, `firmware\test` o `firmware\diagnostics\h01`):

```powershell
idf.py -B build/banco-producto -p COM12 flash
```

Cambiar `producto` por el nombre de la imagen y `COM12` por el puerto detectado. La APK queda en `apps\androidApp\build\outputs\apk\debug\`.

## Registro

Un archivo por prueba en `docs/pruebas/resultados/` con la [plantilla](../pruebas/PLANTILLA_RESULTADO.md): revisión, SHA-256 de la imagen, entorno, observado y estado. Lo que no se ejecute se anota `NO EJECUTADA` con el motivo. Sin contraseñas, ofertas QR ni credenciales en fotos o logs.
