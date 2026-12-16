# Informe final EVA_02

Versión del 16-12-2026 (actualizada por Walther con las pruebas de ese día; la del 13-12 la preparó Maximiliano) del informe de la Evaluación 2, preparada por Maximiliano a partir del borrador del equipo (`EVA2-informe-prueba.pdf`) y de la [revisión contra la rúbrica](https://github.com/wmrDev/agentic-iot-pet/issues/19).

| Archivo | Para qué |
|---|---|
| `EVA2-informe-final.pdf` | Documento para entregar (13 páginas) |
| `EVA2-informe-final.docx` | Versión editable en Word, con la plantilla de INACAP |
| `fuente/` | Script que genera el Word (`build.js`), imágenes y diagrama (ver «Cómo regenerar el informe») |

## Qué cambió respecto del borrador

- Portada completa (carrera y fecha). Se quitaron las notas internas de trabajo y las referencias a números de PR.
- Diagrama de bloques en lugar de la tabla de bloques (indicador 1).
- Tabla de equivalencias entre la pauta (Evaluación 13) y el Pet: checksum, comando firmado, rechazos 401 y 409, dupla y Hertzbench, entre otros.
- Tabla de herramientas con su justificación (indicador 3), y una nota de que el repositorio es público, compila en CI y tiene guía de instalación (R01).
- Ejemplos JSON de lectura y de comando, con las respuestas `pending_confirmation`, `applied` y `rejected`, más un párrafo sobre la comunicación en ambos sentidos y la confirmación de cada orden (indicadores 17, 20, 21, 23 y 24).
- Explicación del indicador 22: qué es la réplica y por qué el envío por red quedó fuera (D19).
- Cambio de umbral con la placa declarado como NO EJECUTADO (pasa en simulación).
- Tabla comparativa Wi-Fi, BLE y MQTT, con lo medido el 11-12 (indicador 5).
- Seguridad: ISO/IEC 27400, permisos de Android y justificación del login local (indicadores 9 y 10).
- Sección 6 al 13-12, coherente con [`EVA2-tabla-pruebas.md`](../EVA2-tabla-pruebas.md): resumen por nivel (indicador 11) y compatibilidad de los dos teléfonos (indicador 29).
- Figura 3 con la app conectada a la placa real (Galaxy S24 Ultra, 09-12; registro en revisión en #88).
- «Limitaciones y trabajo futuro», «Conclusión» y «Referencias» en lugar de la lista de pendientes.

Cada dato del informe sale de un registro en `docs/pruebas/resultados/` o de un PR abierto, y lo que está en revisión se indica como tal.

## Cómo regenerar el informe

La fuente está en `fuente/`. El texto, las tablas y las figuras se editan en `fuente/build.js`.

```powershell
cd docs\entrega\informe-final\fuente
npm install
node build.js        # escribe ..\EVA2-informe-final.docx
```

Después se abre `EVA2-informe-final.docx` en Word y se exporta a PDF con el mismo nombre (Archivo → Exportar → PDF). En Windows también puede hacerse sin abrir Word:

```powershell
$w = New-Object -ComObject Word.Application
$d = $w.Documents.Open("$PWD\..\EVA2-informe-final.docx", $false, $true)
$d.ExportAsFixedFormat("$PWD\..\EVA2-informe-final.pdf", 17); $d.Close(0); $w.Quit()
```

Revisar el PDF página por página antes de subirlo: tablas cortadas, figuras que no caben y numeración de tablas. `fuente/img/` tiene la plantilla de INACAP y las capturas del borrador; `fuente/integrado/`, las capturas del 09-12 con la placa (PR #88). El diagrama se genera con `python diagrama.py` (requiere Pillow).

## Cambios del 16-12

Se agregaron las pruebas con la placa de ese día, cada una con su registro en `docs/pruebas/resultados/2026-12-16-*`: E12 (identificación y tres reinicios), la batería de conformidad de 11 casos contra la placa desde el PC (E08 y tramo de E07), E04/E05 (umbral con toque y cancelaciones, INFINIX) y E09 (corte de red y reconexión, INFINIX, con un corte de menos de 5 min). Las pruebas con el INFINIX usaron una APK anterior al rediseño visual; el informe lo declara. Fecha de portada, Tablas 2, 8 y 9, sección 6, limitaciones y conclusión quedaron al día.

## Versión para el profesor

`EVA2-informe-profesor.pdf` y `.docx` son el mismo informe con el «Anexo A. Consulta: opciones para el micrófono y el sonido» (15 páginas): especificaciones del hardware actual, qué se observó, opciones evaluadas y preguntas. Se generan con `EDICION=profesor node build.js` (en PowerShell: `$env:EDICION="profesor"; node build.js`) y se exportan a PDF igual que el informe.
