# Design system de la app Pet IoT

Parte de #10 (V02, interfaz compartida y estados de error). Relacionado con #3 (V01, lenguaje visual) y #17 (V03, usabilidad).

Este documento describe los tokens y componentes de `apps/shared/src/commonMain/kotlin/pet/ui/theme/`. Solo cubre presentación: los presentadores (`ConnectionPresenter`, `PanelPresenter`), los codecs, `contracts/` y el firmware no cambian.

## Origen de la paleta

La base sale de la cara de la mascota (`docs/diseno/cara-mascota.html`): pantalla OLED negra (`#000000`), tinta blanca (`#FFFFFF`) y marco `#222222`. La app usa esa tinta como color principal (botones y textos fuertes) y añade un acento turquesa para el progreso y la información, más tres colores de estado. La cara se dibuja igual en tema claro y oscuro, como la pantalla real.

## Tokens

### Color

Definidos en `PetPalette` y aplicados con `PetTheme`. Material 3 recibe el esquema completo (`lightColorScheme` / `darkColorScheme`) y los tonos semánticos viven en `PetTheme.colors`.

| Token | Claro | Oscuro | Uso |
|---|---|---|---|
| Tinta (`primary`) | `#1D1F24` | `#F2F3F5` | Botones principales, texto fuerte |
| Fondo (`background`) | `#F5F5F2` | `#0E0F11` | Fondo de pantalla |
| Superficie (`surface`) | `#FFFFFF` | `#17191C` | Tarjetas y secciones |
| Superficie atenuada | `#ECEDEF` | `#22252A` | Chips neutros, pistas de barras |
| Texto | `#16181C` | `#ECEDEF` | Texto normal |
| Texto secundario | `#4A4F57` | `#B7BBC2` | Notas y ayudas |
| Contorno (`outline`) | `#6B7078` | `#8E939B` | Bordes de campos |
| Acento (`secondary`) | `#0B6E63` | `#5BD3C2` | Progreso, información |
| Éxito | `#1B6E36` sobre `#D7F0DE` | `#7DD99A` sobre `#1C3B26` | Orden aplicada, conectada |
| Advertencia | `#8A5300` sobre `#FCE7C4` | `#F5BE6B` sobre `#3F2E10` | Sin conexión, brecha, cancelada |
| Peligro | `#B3261E` sobre `#F9DEDC` | `#FFB4AB` sobre `#4A1714` | Rechazo, identidad cambiada |

### Contraste (WCAG 2.1, mínimo AA 4,5:1)

Calculado con la fórmula de luminancia relativa de WCAG sobre los valores hexadecimales de `PetPalette`. Es un cálculo, no una medición en pantalla.

| Par de texto | Claro | Oscuro |
|---|---|---|
| Texto sobre fondo | 16,27:1 | 16,37:1 |
| Texto sobre superficie | 17,77:1 | 15,04:1 |
| Texto secundario sobre superficie | 8,24:1 | 9,14:1 |
| Texto del botón principal sobre tinta | 16,49:1 | 16,88:1 |
| Acento sobre superficie | 6,13:1 | 9,68:1 |
| Contorno sobre superficie | 4,98:1 | 5,70:1 |
| Error sobre superficie | 6,54:1 | 10,37:1 |
| Aviso de información (texto sobre contenedor) | 9,68:1 | 10,18:1 |
| Aviso de éxito | 10,19:1 | 10,06:1 |
| Aviso de advertencia | 10,52:1 | 10,45:1 |
| Aviso de peligro | 10,36:1 | 11,41:1 |
| Chip neutro | 15,17:1 | 13,12:1 |

### Tipografía

`PetTypography` parte de la escala de Material 3 con la fuente del sistema (sin fuentes nuevas). Los títulos (`headline*`, `title*`, `displaySmall`) y `labelLarge` usan peso semibold. Todo el texto está en `sp`, así que respeta el tamaño de letra del sistema; la galería prueba el 200 %.

### Formas

`PetShapes`: 6, 10, 16, 24 y 32 dp (extra pequeña a extra grande). Las secciones usan la grande (16 dp); los avisos, la mediana.

### Espaciado

`PetTheme.spacing` (`PetSpacing`): `xs` 4, `sm` 8, `md` 12, `lg` 16, `xl` 24, `xxl` 32 dp; `touchTarget` 48 dp (área táctil mínima) y `contentMaxWidth` 560 dp (ancho máximo del contenido en pantallas anchas).

## Componentes

Ninguno conoce presentadores ni red: reciben valores listos y avisan con lambdas. Las capturas las genera la galería (ver más abajo) en `docs/pruebas/eva02/ui-design-system/despues/galeria/`; la página `00-componentes-claro.png` y `00-componentes-oscuro.png` muestra todos juntos.

| Componente | Archivo | Qué muestra | Accesibilidad |
|---|---|---|---|
| `StatusChip` | `PetComponents.kt` | Conectada, Consultando, Sin conexión, Identidad cambiada, Con problemas, Sin emparejar | Cada estado tiene icono y texto propios; el color no es la única señal |
| `PetFace` / `PetCard` | `PetFace.kt`, `PetComponents.kt` | Cara dibujada con Canvas: en reposo, contenta, pensando, aviso | La cara tiene descripción («Cara de la mascota: …») y la expresión se repite en texto |
| `StudyTimerRing` | `PetComponents.kt` | Anillo de avance con tiempo transcurrido y total | Se expone como barra de progreso con el tiempo en palabras |
| `SoundMeter` | `PetComponents.kt` | Nivel relativo con marca del umbral; «Sin lectura» si la placa no lo envía | Barra de progreso para el lector; la marca del umbral es una línea, no solo un color |
| `ConfirmOnPetBanner` | `PetComponents.kt` | «Confirma en la mascota» con la orden pendiente | Región viva (`liveRegion`); dice que la app no puede confirmar sola |
| `FeedbackBanner` | `PetComponents.kt` | Resultado de una orden o aviso breve, por tono | Región viva; icono distinto por tono |
| `EmptyState` / `ErrorState` | `PetComponents.kt` | Estados vacío y de error de una sección, con acción opcional | Botón de 48 dp como mínimo |
| `PetSection` | `PetComponents.kt` | Tarjeta con título | El título es encabezado para navegar con lector |
| `PetIcon` | `PetIcons.kt` | Iconos simples dibujados con Canvas | Sin `material-icons-extended`; el texto acompaña al icono |

## Pantallas

- **Acceso:** cara de la mascota, nombre de la app y el formulario de acceso local dentro de una sección. La lógica del formulario no cambia.
- **Conexión:** estado con chip, emparejamiento por QR o pegado, dirección manual, revocar y olvidar, con las mismas confirmaciones y textos de estado.
- **Panel:** navegación inferior con Inicio (mascota, sonido, modo de aviso, umbral), Estudio (temporizador e iniciar, pausar, reanudar, terminar), Historial (eventos por arranque y brechas) y Conexión. Los avisos de órdenes se ven arriba en todas las pestañas.

Las órdenes que cambian la configuración (umbral y modo de aviso) siguen necesitando el toque físico en la mascota. La app lo dice en el aviso de espera y en la nota de la sección de sonido.

## Galería de estados

Solo para desarrollo; no entra en los paquetes que se distribuyen. Vive en el source set `gallery` de `apps/desktopApp` y usa `PanelContent`, la versión sin estado del panel, con datos de muestra (`Samples.kt`). No usa placa, red, credenciales ni QR reales.

```bash
./gradlew :desktopApp:runGallery
```

La ventana tiene la lista de estados, tema oscuro y texto al 200 %. Para guardar una captura PNG de cada estado sin abrir ventana:

```bash
./gradlew :desktopApp:runGallery --args="--capturas docs/pruebas/eva02/ui-design-system/despues/galeria"
```

Estados incluidos: cargando, conectada con sesión en curso, inicio conectada, en pausa, terminada, sin conexión, identidad cambiada, esperando toque, orden aplicada, rechazada (BUSY, WRONG_PHASE, CONFIRMATION_BUSY), cancelada, sin confirmar, historial vacío, historial con brecha, historial con error, sonido sin lectura, placa sin controles del panel y umbral inválido. Tres de ellos también se exportan en tema oscuro y con texto al 200 %.
