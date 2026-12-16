const fs = require("fs");
const path = require("path");
const {
  Document, Packer, Paragraph, TextRun, ImageRun, Table, TableRow, TableCell, Header, Footer,
  AlignmentType, WidthType, ShadingType, BorderStyle, LevelFormat, PageBreak, HeadingLevel,
  HorizontalPositionRelativeFrom, VerticalPositionRelativeFrom, TextWrappingType, ExternalHyperlink,
  VerticalAlign,
} = require("docx");

const IMG = path.join(__dirname, "img");
const PR88 = path.join(__dirname, "integrado");
const FONT = "Verdana";
const RED = "C0002B";
const BODY = 19; // 9.5 pt, as in the team's PDF
const SMALL = 16;
const PAGE_W = 12240, MARGIN_X = 1060, CONTENT_W = PAGE_W - 2 * MARGIN_X; // 10120 dxa

// ---------- helpers ----------
const read = (p) => fs.readFileSync(p);
const run = (text, o = {}) => new TextRun({ text, font: FONT, size: o.size || BODY, bold: o.bold, italics: o.italics, color: o.color });

function rich(parts, o = {}) {
  // parts: string or [text, {bold,italics,code}]
  return (Array.isArray(parts) ? parts : [parts]).map((p) => {
    if (typeof p === "string") return run(p, o);
    const [t, f] = p;
    if (f.code) return new TextRun({ text: t, font: "Consolas", size: (o.size || BODY) - 1 });
    if (f.link) return new ExternalHyperlink({ link: f.link, children: [new TextRun({ text: t, font: FONT, size: o.size || BODY, color: "1F4E9A", underline: {} })] });
    return run(t, { ...o, ...f });
  });
}

const P = (parts, o = {}) => new Paragraph({
  children: rich(parts, o),
  alignment: o.align || AlignmentType.JUSTIFIED,
  spacing: { after: o.after ?? 120, before: o.before ?? 0, line: 276 },
  keepNext: o.keepNext,
});
const B = (parts, level = 0, align = AlignmentType.JUSTIFIED) => new Paragraph({
  children: rich(parts), numbering: { reference: "bullets", level },
  alignment: align, spacing: { after: 60, line: 276 },
});
const H1 = (t) => new Paragraph({ heading: HeadingLevel.HEADING_1, children: [run(t, { size: 26, bold: true, color: RED })] });
const H2 = (t) => new Paragraph({ heading: HeadingLevel.HEADING_2, children: [run(t, { size: 22, bold: true })] });
const caption = (label, text) => new Paragraph({
  alignment: AlignmentType.CENTER, spacing: { before: 80, after: 160 }, keepNext: false,
  children: [run(label + " ", { bold: true, size: 17 }), run(text, { size: 17 })],
});
const tableCaption = (label, text) => new Paragraph({
  alignment: AlignmentType.CENTER, spacing: { before: 120, after: 80 }, keepNext: true,
  children: [run(label + " ", { bold: true, size: 17 }), run(text, { size: 17 })],
});

const border = { style: BorderStyle.SINGLE, size: 4, color: "BFBFBF" };
const codeBlock = (title, lines) => [
  new Paragraph({ keepNext: true, spacing: { before: 100, after: 40 }, children: [run(title, { bold: true, size: 17 })] }),
  ...lines.map((l, i) => new Paragraph({
    keepNext: i < lines.length - 1, keepLines: true,
    shading: { type: ShadingType.CLEAR, fill: "F4F4F4", color: "auto" },
    spacing: { after: 0, line: 228 }, indent: { left: 200 },
    children: [new TextRun({ text: l, font: "Consolas", size: 15 })],
  })),
];
const borders = { top: border, bottom: border, left: border, right: border };

function table(widths, header, rows, o = {}) {
  const total = widths.reduce((a, b) => a + b, 0);
  const cell = (content, w, head, fill) => new TableCell({
    width: { size: w, type: WidthType.DXA }, borders,
    shading: head ? { type: ShadingType.CLEAR, fill: "F8E1E3", color: "auto" } : fill ? { type: ShadingType.CLEAR, fill, color: "auto" } : undefined,
    margins: { top: 50, bottom: 50, left: 90, right: 90 },
    verticalAlign: VerticalAlign.CENTER,
    children: (Array.isArray(content) && content.length && content[0] instanceof Paragraph ? content : [new Paragraph({
      children: rich(content, { size: o.size || SMALL, bold: head }), spacing: { after: 0, line: 252 },
    })]),
  });
  return new Table({
    width: { size: total, type: WidthType.DXA }, columnWidths: widths,
    rows: [
      new TableRow({ tableHeader: true, children: header.map((h, i) => cell(h, widths[i], true)) }),
      ...rows.map((r) => new TableRow({ cantSplit: true, children: r.map((c, i) => cell(c, widths[i], false, o.fills && o.fills(r, i))) })),
    ],
  });
}

// Screenshot grid: items [{file, label}], cols per row
function shotGrid(items, cols, w = 150) {
  const colW = Math.floor(CONTENT_W / cols);
  const widths = Array(cols).fill(colW);
  const rows = [];
  for (let i = 0; i < items.length; i += cols) {
    const slice = items.slice(i, i + cols);
    while (slice.length < cols) slice.push(null);
    rows.push(new TableRow({
      cantSplit: true,
      children: slice.map((it) => new TableCell({
        width: { size: colW, type: WidthType.DXA }, borders,
        margins: { top: 60, bottom: 60, left: 60, right: 60 },
        children: it ? [
          new Paragraph({ alignment: AlignmentType.CENTER, spacing: { after: 40 }, children: [new ImageRun({ type: "png", data: read(it.file), transformation: { width: w, height: Math.round(w * it.h / it.w) } })] }),
          new Paragraph({ alignment: AlignmentType.CENTER, spacing: { after: 0 }, children: [run(it.label, { size: 15 })] }),
        ] : [new Paragraph({ children: [] })],
      })),
    }));
  }
  return new Table({ width: { size: colW * cols, type: WidthType.DXA }, columnWidths: widths, rows });
}

function jpgShot(xref, label) {
  // Screenshots embedded in the team's PDF are JPEG 459x995.
  return { file: path.join(IMG, `p0${xref.page}-x${xref.x}.jpeg`), label, w: 459, h: 995, jpg: true };
}

// The grid uses PNG by default; JPEG shots need their own type.
function shotGridMixed(items, cols, w = 150) {
  const colW = Math.floor(CONTENT_W / cols);
  const rows = [];
  for (let i = 0; i < items.length; i += cols) {
    const slice = items.slice(i, i + cols);
    while (slice.length < cols) slice.push(null);
    rows.push(new TableRow({
      cantSplit: true,
      children: slice.map((it) => new TableCell({
        width: { size: colW, type: WidthType.DXA }, borders,
        margins: { top: 60, bottom: 60, left: 60, right: 60 },
        children: it ? [
          new Paragraph({ alignment: AlignmentType.CENTER, spacing: { after: 40 }, children: (it.files || [it.file]).map((f) => new ImageRun({ type: it.jpg ? "jpg" : "png", data: read(f), transformation: { width: w, height: Math.round(w * it.h / it.w) } })) }),
          new Paragraph({ alignment: AlignmentType.CENTER, spacing: { after: 0 }, children: [run(it.label, { size: 15 })] }),
        ] : [new Paragraph({ children: [] })],
      })),
    }));
  }
  return new Table({ width: { size: colW * cols, type: WidthType.DXA }, columnWidths: Array(cols).fill(colW), rows });
}

// ---------- header / footer (INACAP template from the team's PDF) ----------
const banner = new ImageRun({
  type: "jpg", data: read(path.join(IMG, "p01-x4.jpeg")),
  transformation: { width: 816, height: 153 },
  floating: {
    horizontalPosition: { relative: HorizontalPositionRelativeFrom.PAGE, offset: 0 },
    verticalPosition: { relative: VerticalPositionRelativeFrom.PAGE, offset: 0 },
    wrap: { type: TextWrappingType.NONE }, behindDocument: true, allowOverlap: true,
  },
});
const bar = new ImageRun({
  type: "png", data: read(path.join(IMG, "p01-x5.png")),
  transformation: { width: 816, height: 8 },
  floating: {
    horizontalPosition: { relative: HorizontalPositionRelativeFrom.PAGE, offset: 0 },
    verticalPosition: { relative: VerticalPositionRelativeFrom.PAGE, offset: 778 * 12700 },
    wrap: { type: TextWrappingType.NONE }, behindDocument: true, allowOverlap: true,
  },
});

// ---------- content ----------
const shot = (page, x, label) => ({ file: path.join(IMG, `p01-x${x}.jpeg`), label, w: 459, h: 995, jpg: true });
const pr = (f, label) => ({ file: path.join(PR88, f), label, w: 738, h: 1512 });

const cover = [
  new Paragraph({ spacing: { before: 1800, after: 0 }, border: { bottom: { style: BorderStyle.SINGLE, size: 6, color: "7F7F7F", space: 1 } }, children: [] }),
  new Paragraph({ alignment: AlignmentType.CENTER, spacing: { before: 1400, after: 300 }, children: [run("INFORME DE LA EVALUACIÓN 2", { size: 32, bold: true, color: RED })] }),
  new Paragraph({ alignment: AlignmentType.CENTER, spacing: { after: 700 }, children: [run("Pet agéntico IoT", { size: 28, color: RED })] }),
  new Paragraph({ border: { bottom: { style: BorderStyle.SINGLE, size: 6, color: RED, space: 1 } }, spacing: { after: 1000 }, children: [] }),
  ...[
    ["INTEGRANTES: ", "Walther Vicente Mora Rivera, Maximiliano Soto y Winderson Castrillo García"],
    ["CARRERA: ", "Analista Programador"],
    ["ASIGNATURA: ", "Aplicaciones Móviles para IoT (TI3V42)"],
    ["PROFESOR: ", "Juan Pablo Díaz Saba"],
    ["FECHA: ", "16 de diciembre de 2026"],
  ].map(([k, v]) => new Paragraph({ spacing: { after: 100 }, children: [run(k, { bold: true }), run(v)] })),
  new Paragraph({ children: [new PageBreak()] }),
];

const intro = [
  P([["Evaluación: ", { bold: true }], "13, sumativa, Aplicación Android + Hardware Microcontrolador."]),
  P([["Integrantes y roles: ", { bold: true }], "Walther (líder; app, contrato, firmware y banco), Winderson (interfaz, design system, capturas, usabilidad y redacción del informe) y Maximiliano (revisión de seguridad, pruebas, tabla de pruebas, guion de la demo y revisión cruzada)."]),
  P([["Repositorio: ", { bold: true }], ["https://github.com/wmrDev/agentic-iot-pet", { link: "https://github.com/wmrDev/agentic-iot-pet" }]]),
  P([["Evidencia: ", { bold: true }], "cada prueba citada tiene un registro en ", ["docs/pruebas/resultados/", { code: true }], " del repositorio, con commit, equipo, procedimiento, resultado y lo que no demuestra. Se distingue siempre lo probado en la placa real de lo probado en simulación."]),
];

const sec1 = [
  H1("1 Problema y solución"),
  P("Al estudiar en un escritorio cuesta notar cuánto ruido hay alrededor y mantener un ritmo de trabajo. El Pet es un objeto de escritorio que acompaña el estudio: lleva el temporizador de la sesión, mide la intensidad relativa del sonido cercano, cambia la expresión de su cara y avisa cuando se supera un umbral. El teléfono sirve para consultar y ajustar; la placa funciona sin él."),
  P("La pauta pide un segundo microcontrolador que monitoree y controle el primero. En este proyecto ese papel lo cumple una app Android en Kotlin (y su par para Windows), y la «comunicación serial» es Wi-Fi local con HTTPS y JSON, equivalencia aprobada por el profesor el 26-11.", { after: 160 }),
  new Paragraph({ alignment: AlignmentType.CENTER, keepNext: true, spacing: { after: 40 }, children: [new ImageRun({ type: "png", data: read(path.join(__dirname, "diagrama.png")), transformation: { width: 640, height: 356 } })] }),
  caption("Figura 1.", "Diagrama de bloques del Pet y sus conexiones. En gris punteado, lo no disponible en esta entrega."),
  P([["Estado del prototipo al 16-12", { bold: true }], ", según los registros del repositorio:"], { keepNext: true }),
  B("La placa con OLED, TTP223 y LED funciona sola: los gestos cambian la sesión y la sesión termina sola a los 25 min, sin red ni teléfono. La cara parpadea en reposo."),
  B("Un Android real (INFINIX X6731, Android 14) se emparejó con la placa por QR, con la identidad verificada, y leyó su estado e historial. El 16-12 cambió el umbral con confirmación física y se recuperó solo de un corte de red mientras la placa seguía la sesión."),
  B("La placa rechaza sin efecto credenciales ajenas o revocadas, órdenes viejas, mensajes mal formados y reintentos con otro contenido: la batería de conformidad de 11 casos pasó contra la placa real el 16-12."),
  B("El INMP441 falló: no entrega datos y, activo, deja colgado el bus de la OLED en este montaje, por lo que las pruebas integradas se hicieron con el micrófono desactivado. El MAX98357A no se adquirió (sin stock). Detalle en la sección 6."),
  H2("1.1 Equivalencias con la pauta"),
  P("La pauta oficial (Evaluación 13) toma el prototipo de la EVA1 y reemplaza el segundo microcontrolador por una app Android en Kotlin que lo monitorea y lo controla de forma segura. El profesor aprobó el 26-11 que la terna presentara el Pet con estas equivalencias funcionales:", { keepNext: true }),
  tableCaption("Tabla 1.", "Requisitos de la pauta y su equivalente en el Pet."),
  table([3000, 7120], ["Concepto de la pauta", "Equivalente en el Pet"], [
    ["Sensor", "INMP441: nivel relativo de ruido (0 a 1, no dB), procesado en la placa, sin guardar ni enviar audio"],
    ["Actuador", "Aviso: LED, expresión en la OLED y sonido por el MAX98357A (este último no adquirido)"],
    ["Umbral y modo automático", "Umbral de ruido y reacción autónoma de la placa, con sesión de estudio"],
    ["Segundo microcontrolador de la EVA1", "App Android (y su par para Windows)"],
    ["«Comunicación serial»", "Wi-Fi local con HTTPS y JSON: lecturas con GET /v1/state y órdenes con POST /v1/commands. El USB serie solo se usa para el alta inicial y el banco"],
    ["Checksum", "Integridad de TLS más análisis estricto del JSON (tamaños, campos y duplicados)"],
    ["Comando firmado y contador anti-repetición", "Credencial por cliente sobre TLS con huella fijada, más época, secuencia e idempotencia por request_id"],
    ["Rechazos 401 y 409", "UNAUTHENTICATED (401) y STALE_SEQUENCE / STALE_EPOCH (409), sin efecto"],
    ["Confirmación del comando", "Respuesta applied o rejected por cada orden y, en cambios protegidos, toque en el TTP223 dentro de 15 s"],
    ["Login con SQLite, Firebase o API", "Login local con verificador PBKDF2 e historial en Room (SQLite); sin nube, porque el Pet debe funcionar sin Internet"],
    ["Dos dispositivos (emuladores en Hertzbench)", "Dos Android físicos: INFINIX ZERO 30 y Galaxy S24 Ultra"],
    ["Evidencia de Hertzbench (.ino, eva2.yaml, RESULT: PASS)", "Firmware ESP-IDF, simulador y tests en CI, más registros de la placa real en docs/pruebas/resultados/"],
    ["Contingencia: la app muestra «Reconectando» y reintenta", "La placa sigue en modo automático; la app indica la desconexión y reintenta con espera creciente"],
    ["Trabajo en dupla", "Terna aprobada por el profesor (26-11)"],
  ]),
];

const sec2 = [
  H1("2 Funciones que atienden el problema"),
  tableCaption("Tabla 2.", "Funciones que atienden el problema y su evidencia al 16-12."),
  table([2000, 2900, 1500, 3720], ["Necesidad", "Función", "Dónde ocurre", "Evidencia"], [
    ["Saber que solo el dueño controla el Pet", "Login local, alta con toque físico y credencial por equipo", "App y placa", "Test automático y simulación; emparejamiento real del INFINIX con la placa por QR: PASÓ EN HARDWARE"],
    ["Mantener un ritmo de estudio", "Sesión con temporizador: iniciar, pausar, reanudar y terminar", "Placa (autónoma) y panel", "Gestos del TTP223 y fin de sesión a los 25 min en la placa: PASÓ EN HARDWARE"],
    ["Notar el ruido", "Nivel relativo, umbral ajustable y reacción de la mascota", "Placa; lectura en el panel", "Simulación (incluido el cambio de umbral con toque). Micrófono físico: FALLÓ; cambio de umbral con toque en la placa (INFINIX): PASÓ"],
    ["Revisar lo ocurrido", "Historial en Room y búfer en la placa con brechas visibles", "Android, Windows y placa", "Test automático (JVM y QEMU); historial leído desde la placa en el INFINIX"],
    ["Actuar sobre el aviso", "Aviso manual o vuelta al modo automático, con confirmación física", "Panel y placa", "Simulación; con la placa y el Galaxy S24 Ultra el 09-12: PASÓ EN HARDWARE (registro pendiente de revisión del equipo)"],
    ["Seguir ante un corte", "Modo automático en la placa y reconexión de la app", "Placa y app", "Test automático y simulación; corte de red con la placa (INFINIX, menos de 5 min): PASÓ"],
    ["Entender el estado y saber qué hacer", "Interfaz con design system, textos de estado y accesibilidad", "App", "Revisión en el Galaxy S24 Ultra y galería de estados (2.1)"],
  ]),
  P("Quedan fuera de esta entrega la voz, el chat con IA, la cámara como sensor de la mascota y los avisos de agentes. La app sí usa la cámara del teléfono, solo para leer el QR del alta. Para retener y sincronizar datos (indicador 22), el destino elegido es la app de Windows: una réplica local del historial del Android, sin nube. La cola durable en el teléfono y el protocolo de envío con confirmación están implementados y probados con datos sintéticos; el envío por la red local quedó fuera de esta entrega (decisión D19), porque no había tiempo de probarlo en los dos Android.", { before: 160 }),
  H2("2.1 Interfaz de la app"),
  P("La app se rediseñó con un design system propio (tokens y componentes) y luego se revisó la experiencia completa en un teléfono Android real y en la app de escritorio de Windows. Se corrigieron tres defectos observados en las pruebas del avance anterior:"),
  B("Los iconos de la barra de estado eran ilegibles en tema claro: contraste de 1,08:1, ahora 8,25:1 (medido en el teléfono)."),
  B("La barra de navegación no seguía el tema oscuro."),
  B("Lo escrito en «Umbral» y «Duración» se perdía al cambiar de pestaña. Quedó cubierto con una prueba automática, que también comprueba que el formulario se reinicia al cambiar de mascota."),
  P("Los mensajes de estado de conexión y de órdenes se reescribieron para que cada uno diga qué pasó y qué hacer a continuación. Los de confirmación coinciden con la placa: el LED avisa y hay 15 segundos para tocar el sensor una vez. La pantalla distingue un nivel de sonido «0 %» (una medición) de «Sin lectura» (sin dato).", { before: 80 }),
  P("En accesibilidad se midió el contraste sobre capturas reales: todo el texto medido supera 6:1, por encima del mínimo de 4,5:1 de WCAG 2.1 AA. Se verificaron objetivos táctiles de al menos 48 dp, letra del sistema al 200 % (se corrigió un título que se partía a mitad de palabra), tema oscuro, pantalla de 360 dp, orientación horizontal y ventana de escritorio angosta."),
  P("Cada captura indica dónde se tomó. «S24 Ultra»: app real en el Galaxy S24 Ultra (SM-S928B) de Winderson, sin placa, solo en Acceso y Conexión, que no la necesitan. «Galería»: la misma interfaz dibujada en el PC con datos de muestra; muestra estados del panel que piden la placa y no es una prueba con hardware.", { keepNext: true }),
  shotGridMixed([
    shot(4, 198, "Acceso, tema claro (S24 Ultra)"), shot(4, 203, "Acceso, tema oscuro (S24 Ultra)"),
    shot(4, 208, "Conexión sin emparejar (S24 Ultra)"), shot(4, 213, "QR inválido: dice qué hacer (S24 Ultra)"),
    shot(5, 230, "Conexión con letra al 200 % (S24 Ultra)"), shot(5, 235, "Inicio conectada (Galería)"),
    shot(5, 240, "Estudio en curso, tema oscuro (Galería)"), shot(5, 245, "Esperando el toque: LED, 15 s, una vez (Galería)"),
    shot(5, 251, "Orden cancelada: no se aplicó y qué hacer (Galería)"), shot(5, 256, "Identidad cambiada: no se envían órdenes (Galería)"),
    shot(5, 261, "Historial con brecha (Galería)"),
    shot(6, 288, "Sonido «Sin lectura»: sin dato (Galería)"),
    shot(6, 290, "Sonido «0 %»: una medición (Galería)"),
  ], 5, 112),
  caption("Figura 2.", "Capturas de la app por pantalla y equipo."),
  tableCaption("Tabla 3.", "Correcciones de interfaz: antes y después del rediseño."),
  table([2600, 3760, 3760], ["Tema", "Antes", "Después"], [
    ["Barra de estado, tema claro", "Hora blanca sobre fondo claro, 1,08:1 · S24 Ultra", "Hora oscura, 8,25:1 · S24 Ultra"],
    ["Barra de navegación, tema oscuro", "Barra #CBCBCB · S24 Ultra", "Barra #08090A · S24 Ultra"],
    ["QR inválido", "Solo decía qué pasó · S24 Ultra", "Dice qué hacer · S24 Ultra"],
    ["Letra al 200 % en Conexión", "Título partido («Conexió/n»), observado sin captura", "Título entero · S24 Ultra"],
    ["Esperando el toque", "Sin indicaciones · galería", "LED, 15 s, una vez · galería"],
    ["Orden cancelada", "Sin explicación · galería", "Explica que no se aplicó y qué hacer · galería"],
    ["Sonido", "Solo «Sin lectura» · galería", "«Sin lectura» y «0 %» · galería"],
  ]),
  P("Al cierre de este informe quedaron dos correcciones más en revisión del equipo: el aviso de «confirmación ocupada» invitaba a tocar el sensor, lo que podía aprobar la operación pendiente de otro equipo, y ahora solo pide esperar; y el teclado de Android desplazaba la app bajo la barra de estado, corregido con adjustResize y comprobado en el S24 Ultra.", { before: 160 }),
];

const sec3 = [
  H1("3 Herramientas de desarrollo"),
  P("Kotlin Multiplatform y Compose permiten escribir una vez el protocolo, la autoridad y la interfaz para Android y Windows, y probar el contrato en la JVM sin teléfono. El proyecto se organiza en cuatro módulos: apps/shared (código común: protocolo, seguridad, historial e interfaz), apps/androidApp, apps/desktopApp y el simulador de la placa. La misma interfaz se dibuja en el PC con datos de muestra (galería de estados), lo que permitió revisar los estados del panel sin placa."),
  tableCaption("Tabla 4.", "Herramientas de desarrollo y su justificación."),
  table([2500, 3400, 4220], ["Herramienta", "Para qué", "Por qué"], [
    ["Android Studio, Kotlin", "Desarrollar y depurar la app Android", "Entorno y lenguaje oficiales de Android; acceso nativo a red, cámara y Keystore"],
    ["Jetpack Compose, Material 3", "Interfaz de la app", "Sigue las guías de diseño de Android; la misma interfaz se reutiliza en Windows y en la galería de estados"],
    ["Kotlin Multiplatform", "Código común Android y Windows", "Protocolo, seguridad e historial se escriben una vez y se prueban en la JVM sin teléfono"],
    ["Room (SQLite)", "Historial y datos pendientes", "Base local, consultable y sin nube, porque el Pet funciona sin Internet"],
    ["Android Keystore, DPAPI", "Guardar credenciales y huella", "Cifrado provisto por el sistema, sin claves en el código"],
    ["Gradle Wrapper", "Compilar", "Misma versión en todos los equipos; compilación reproducible desde un clon limpio"],
    ["ESP-IDF v5.5.6 (C)", "Firmware de la ESP32-S3", "Acceso directo a Wi-Fi, servidor HTTPS, TLS, I2C e I2S del fabricante"],
    ["Unity y QEMU", "Pruebas del firmware", "Las mismas pruebas corren en un emulador y en la placa real"],
    ["GitHub Actions", "Integración continua", "Compila la app, el simulador y los tres proyectos de firmware en cada cambio"],
    ["adb", "Pruebas en el teléfono", "Capturas, tema, tamaño de letra y árbol de accesibilidad sin tocar el código"],
  ]),
  P([["Repositorio y ejecución: ", { bold: true }], "el repositorio es público y compila en la integración continua (último resultado en verde sobre el commit 3426540). La guía de instalación (docs/pruebas/eva02/evidencia-sin-placa/R01-instalacion.md) explica cómo compilar e instalar la APK, abrir la app de Windows y cargar el firmware; las versiones exactas están en la sección 2 del README."], { before: 160 }),
];

const sec4 = [
  H1("4 Enlace elegido"),
  P("Se eligió Wi-Fi de la red local con HTTPS y JSON. La comparación con las alternativas es de diseño, salvo la fila «Observado», que se midió con la placa:", { keepNext: true }),
  tableCaption("Tabla 5.", "Comparación de enlaces para el Pet."),
  table([1900, 2900, 2600, 2720], ["Criterio", "Wi-Fi local + HTTPS (elegido)", "BLE", "MQTT"], [
    ["Alcance", "El de la red local del hogar o la sala", "Corto, del orden de una habitación", "El de la red IP; agrega un broker"],
    ["Consumo", "Mayor: radio Wi-Fi activa", "Menor", "Como Wi-Fi, más el broker"],
    ["Estabilidad", "Reconexión estándar de la red; la app reintenta", "Emparejamiento y reconexión Bluetooth en cada sistema", "Depende además de la disponibilidad del broker"],
    ["Complejidad", "Un solo protocolo para Android y Windows, con TLS estándar", "Un segundo protocolo para Windows, más permisos Bluetooth", "Un broker que operar y proteger, para solo dos extremos"],
    ["Observado (11-12)", "40 de 40 pings en 2 min (98 a 507 ms) y puerto 443 abierto, con el micrófono desactivado", "No probado", "No probado"],
  ]),
  P("Con la placa el 11-12, el INFINIX se emparejó por HTTPS con la huella fijada y leyó estado e historial. El bloqueo de red visto antes ese día no era del enlace: el firmware se quedaba esperando el bus de la OLED cuando el micrófono estaba activo. El consumo comparado entre enlaces queda pendiente de medición.", { before: 160 }),
  H2("4.1 Formato de mensajes y comunicación en ambos sentidos"),
  P("Todos los mensajes son JSON en UTF-8 sobre HTTPS, de hasta 1 024 bytes por orden. Los valores siguientes son los ejemplos del contrato del proyecto, no datos reales de la placa.", { keepNext: true }),
  ...codeBlock("Lectura · la app consulta el estado (GET /v1/state, respuesta 200)", [
    "{",
    '  "version": 1,',
    '  "boot_id": "33333333-3333-4333-8333-333333333333",',
    '  "expression": "idle",',
    '  "owner_client_id": "22222222-2222-4222-8222-222222222222",',
    '  "lease_epoch": 1,',
    '  "lease_remaining_ms": 6000,',
    '  "uptime_ms": 1000,',
    '  "study": { "session_id": 4, "phase": "running", "elapsed_ms": 125000, "target_ms": 1500000 },',
    '  "alert_mode": "auto",',
    '  "sound_threshold": 0.5,',
    '  "sound_level": 0.021,',
    '  "confirmation": null',
    "}",
  ]),
  ...codeBlock("Comando · la app pide el aviso manual (POST /v1/commands)", [
    "{",
    '  "version": 1,',
    '  "request_id": "11111111-1111-4111-8111-000000000003",',
    '  "client_id": "22222222-2222-4222-8222-222222222222",',
    '  "boot_id": "33333333-3333-4333-8333-333333333333",',
    '  "lease_epoch": 1,',
    '  "sequence": 4,',
    '  "action": "alert.set",',
    '  "params": { "mode": "manual" }',
    "}",
  ]),
  ...codeBlock("Respuestas · la placa confirma o rechaza cada orden", [
    '202  { "status": "pending_confirmation", "confirmation": { "id": 12, "expires_in_ms": 15000, ... } }',
    '200  { "status": "applied", "code": null, "state": { ... } }        tras el toque en el TTP223',
    '409  { "status": "rejected", "code": "STALE_EPOCH", "state": null }   orden de un permiso anterior',
  ]),
  P([["Comunicación en ambos sentidos. ", { bold: true }], "De la placa al teléfono viajan el estado, las lecturas y el historial de eventos; con la placa real, el INFINIX leyó estado e historial el 11-12. Del teléfono a la placa viajan las órdenes de expresión, estudio, umbral y aviso; con la placa real, el Galaxy S24 Ultra aplicó el aviso manual y la vuelta a automático el 09-12, y el INFINIX cambió el umbral el 16-12."], { before: 160 }),
  P([["Validación y confirmación de cada orden. ", { bold: true }], "La placa valida tamaño, formato, identidad del cliente, arranque, época y secuencia antes de cualquier efecto. Cada orden recibe una respuesta con su request_id: applied si se aplicó o rejected con un código estable si no. Los cambios protegidos (umbral y aviso) responden primero pending_confirmation y solo se aplican si el usuario toca el TTP223 dentro de 15 s; si no, se cancelan sin efecto."]),
];

const sec5 = [
  H1("5 Seguridad y privacidad"),
  P("La pauta pide seguridad según ISO/IEC 27400 con tres exigencias: credenciales sin texto plano, control de acceso y conexión o comandos protegidos. Se agregan los permisos de Android y la privacidad, que también evalúa la rúbrica.", { keepNext: true }),
  tableCaption("Tabla 6.", "Exigencias de seguridad de la pauta y medidas aplicadas."),
  table([2400, 7720], ["Exigencia", "Medida"], [
    ["Credenciales sin texto plano", "Contraseña como verificador PBKDF2-HMAC-SHA256 con sal y 600 000 iteraciones; secretos de la app cifrados en Keystore (Android) o DPAPI (Windows); la placa guarda solo el SHA-256 de cada credencial"],
    ["Control de acceso", "Oferta de un uso, toque físico, credencial revocable por cliente (máximo 4) y un solo controlador a la vez con permiso que vence a los 6 s"],
    ["Conexión protegida", "TLS con la huella SHA-256 de la clave de la placa fijada en la app; con otra huella no se envía nada y la app lo explica («Identidad cambiada»). La placa negocia TLS 1.2"],
    ["Comandos protegidos", "Época, secuencia e idempotencia; validación estricta del JSON antes de cualquier efecto; toque físico para cambiar el umbral o el aviso"],
    ["Permisos de Android", "Solo INTERNET para el HTTPS local y CAMERA pedida al tocar «Escanear», con pegado manual del código si se deniega"],
    ["Privacidad", "Solo intensidad relativa: no se guarda ni se transmite audio; respaldo de Android desactivado; el contenido del QR se oculta como una contraseña al pegarlo"],
  ]),
  P([["Por qué login local y no SQLite remoto, Firebase o una API: ", { bold: true }], "la pauta permite cualquiera, justificándolo. El Pet tiene que funcionar sin Internet y el proyecto no agrega servicios propios en la nube, así que el usuario y su verificador viven en el propio equipo."], { before: 160 }),
  P("La ubicación de cada medida en el código está en la sección 5 del README. Una revisión de seguridad interna (Q02) contrastó esas medidas con el código, sin placa ni teléfono. Además, una batería de conformidad de 11 casos comprueba que los rechazos (401, 403, 400, 413, 415 y 409) no tienen efecto y que un reintento exacto no repite la orden; pasa en simulación y está lista para ejecutarse contra la placa."),
  P("La interfaz apoya estas medidas: las órdenes solo se habilitan con enlace verificado y sin otra orden en curso, y el aviso de confirmación recuerda que la app no puede confirmar por el usuario. Ocultar el contenido del QR impide que quien usa lector de pantalla compruebe qué pegó; queda como decisión del equipo."),
  H2("5.1 Límites de seguridad"),
  P("El diseño supone que quien tiene la placa en la mano es de confianza.", { keepNext: true }),
  tableCaption("Tabla 7.", "Hallazgos de seguridad y su tratamiento."),
  table([2500, 3900, 3720], ["Hallazgo", "Consecuencia", "Tratamiento"], [
    ["H1: partición pet_secure sin cifrar", "Quien lea la flash por USB obtiene la clave TLS y la contraseña Wi-Fi, y podría hacerse pasar por la placa", "No se activa el cifrado en la placa de desarrollo por ser prácticamente irreversible; los respaldos de flash se tratan como secretos"],
    ["H2: aprovisionamiento por gesto al arrancar", "Con la placa en la mano se puede cambiar su red; no se pueden agregar clientes", "Previsto en el contrato"],
    ["H3: bloqueo del login en memoria", "Cerrar la app permite otros 5 intentos", "Aceptado en esta entrega; cada intento sigue costando 600 000 iteraciones"],
    ["H4: sin restablecimiento físico en el firmware", "Si se pierden todos los clientes hay que borrar la partición desde un PC", "Procedimiento anotado en el contrato"],
  ]),
];

const sec6 = [
  H1("6 Pruebas y resultados"),
  P("Cada prueba se registró con commit, equipo, procedimiento, resultado y lo que no demuestra; las mediciones de interfaz tienen sus propios registros (R01 a R13). Se distinguen cinco niveles de evidencia: banco (placa real sin la app), integrada (Android real con la placa real), física solo Android (teléfono real sin la placa), simulación o test automático (QEMU, JVM o servidor HTTPS local) y documentación. Estado al 16-12:"),
  B([["Banco. ", { bold: true }], "Los 105 tests Unity de la lógica local pasaron en la ESP32-S3 (5 grupos, 0 fallos). Con el TTP223, el toque breve inicia la sesión, el doble toque la pausa o reanuda, mantener enciende el LED de escucha y un toque en pausa la termina; sin red ni teléfono, una sesión terminó sola a los 25 min exactos. La OLED muestra la cara con parpadeo en reposo. El 16-12 se identificó la placa (ESP32-S3 v0.2, 4 MB de flash y 2 MB de PSRAM, imagen verificada en la flash) y arrancó estable en tres reinicios, con la cara centrada en unos 3 s. El reinicio con sesión activa no se pudo observar porque el USB pierde el log de arranque: NO EJECUTADA."]),
  B([["Integrada. ", { bold: true }], "El INFINIX se emparejó con la placa por QR con la identidad verificada y leyó su estado e historial; con el micrófono desactivado, la placa respondió 40 de 40 pings en 2 minutos. Con el Galaxy S24 Ultra (09-12, registro pendiente de revisión del equipo) se aplicaron el aviso manual y el retorno a automático solo con toque físico, una solicitud sin toque no tuvo efecto y una sesión de estudio se inició con un toque y se pausó. El 16-12, con el INFINIX: el umbral cambió solo tras un toque nuevo dentro de 15 s; sin toque, con toque tardío o con el dedo apoyado desde antes, se canceló sin efecto, y la app no envía valores fuera de (0, 1]. Al apagar el Wi-Fi del teléfono la app marcó «Sin conexión · últimos datos disponibles» y bloqueó las órdenes; la placa siguió la sesión y la app se reconectó sola, sin duplicar eventos ni reenviar órdenes. El corte duró menos de 5 minutos, y estas pruebas se hicieron con una APK anterior al rediseño visual (la lógica de órdenes y conexión es la misma). Quedan NO EJECUTADAS las mismas fichas en el Galaxy, el corte de 5 minutos completo y la reacción del umbral a sonido real."]),
  B([["Simulación y tests automáticos. ", { bold: true }], "Contrato, login, emparejamiento, órdenes con confirmación, historial y reconexión pasan en simulación. La batería de conformidad (11 casos) pasa contra el simulador y, el 16-12, también contra la placa real desde el PC: 401 uniforme para credencial ajena o revocada, 403, 400, 413, 415, 409 por id reutilizado, permiso vencido, reintento exacto con el mismo ACK e invalidación del permiso tras cortar la alimentación."]),
  B([["Fallos y no ejecutados. ", { bold: true }], "INMP441: FALLÓ; entrega siempre muestras en cero aunque el 09-12 se midió reloj en SCK (1,56 V), causa sin determinar, y activo cuelga el bus I²C de la OLED. MAX98357A: NO EJECUTADA, no se pudo comprar por falta de stock. Consumo: NO EJECUTADA; la metodología con el multímetro DT-830B está lista, pero faltó un adaptador USB con VBUS accesible para medir en serie sin cortar cables."]),
  B([["Defectos observados. ", { bold: true }], "El historial muestra «Confirmación física» también cuando la confirmación vence sin toque; al vencer, la app dice «No se pudo confirmar el resultado» en vez de «se canceló»; un contacto de entre 300 y 800 ms no se reconoce como gesto y se descarta sin aviso (probable causa de dos toques no registrados durante el corte); sin micrófono, la placa informa «0 %» en vez de «Sin lectura»."]),
  tableCaption("Tabla 8.", "Resumen de pruebas por nivel de evidencia."),
  table([5320, 2400, 2400], ["Prueba", "Nivel", "Resultado"], [
    ["Tests Unity de lógica local (105)", "Banco", "PASÓ"],
    ["Gestos del TTP223 y fin de sesión a los 25 min sin red", "Banco", "PASÓ"],
    ["OLED con cara y parpadeo (micrófono desactivado)", "Banco", "PASÓ"],
    ["Identificación de la placa y tres reinicios (E12)", "Banco", "PASÓ"],
    ["Reinicio con sesión activa", "Banco", "NO EJECUTADA"],
    ["Emparejamiento por QR con identidad verificada (INFINIX)", "Integrada", "PASÓ"],
    ["Lectura de estado e historial desde Android", "Integrada", "PASÓ"],
    ["Aviso manual y automático con toque (Galaxy)", "Integrada", "PASÓ (pendiente de revisión)"],
    ["Cambio de umbral con toque y cancelaciones (E04, E05, INFINIX)", "Integrada", "PASÓ"],
    ["Corte de red y reconexión (E09, INFINIX)", "Integrada", "PASÓ con corte menor de 5 min"],
    ["Batería de conformidad contra la placa (11 casos, desde el PC)", "Banco con PC", "PASÓ"],
    ["Batería de conformidad: rechazos sin efecto y reintento exacto (11 casos)", "Simulación", "PASÓ"],
    ["Login PBKDF2 y bloqueo tras 5 fallos", "Test automático", "PASÓ"],
    ["Historial en Room y búfer de la placa", "Test automático y QEMU", "PASÓ"],
    ["Instalación en INFINIX y Galaxy", "Física solo Android", "PASÓ"],
    ["INMP441", "Banco", "FALLÓ"],
    ["MAX98357A", "Banco", "NO EJECUTADA"],
    ["Consumo de placa y teléfono", "—", "NO EJECUTADA"],
  ], { fills: (r, i) => i === 2 ? (r[2].startsWith("FALLÓ") ? "FDE2E2" : r[2].startsWith("NO") ? "F2F2F2" : "E6F4EA") : undefined }),
  tableCaption("Tabla 9.", "Compatibilidad de versiones y arquitecturas."),
  table([2800, 2000, 1100, 1300, 2920], ["Teléfono", "Android", "API", "ABI", "Qué se probó"], [
    ["INFINIX X6731 (ZERO 30 5G)", "14", "34", "arm64-v8a", "Instalación, emparejamiento, lectura, umbral y corte de red con la placa"],
    ["Galaxy S24 Ultra (SM-S928B)", "16 el 26-11; actualizado a 17 desde el 11-12", "No registrada", "arm64-v8a", "Instalación, acceso, interfaz y aviso con la placa"],
  ]),
  P("La Figura 3 muestra la app del Galaxy S24 Ultra conectada a la placa real el 09-12. El nivel «0 %» no es una medición, porque el micrófono no funcionaba.", { before: 160, keepNext: true }),
  shotGridMixed([
    pr("02-panel-conectado.png", "Panel conectado con identidad verificada"),
    pr("03-aviso-manual-aplicado.png", "Aviso manual aplicado con el toque"),
    pr("06-historial.png", "Historial: toques, estudio y aviso"),
  ], 3, 112),
  caption("Figura 3.", "App con la placa real (Galaxy S24 Ultra, 09-12)."),
];

const sec7 = [
  H1("7 Cómo se trabajó"),
  P("Cada cambio entra por un pull request ligado a su issue, con compilación en CI y una revisión registrada por otro integrante o agente distinto del que lo hizo. Un ejemplo es la interfaz: un primer cambio introdujo el design system, otro corrigió lo observado en las pruebas y documentó la auditoría, y la revisión de este último dejó dos arreglos que se prepararon en un tercer cambio, con sus propios registros de prueba y en revisión al cierre de este informe."),
  P("Cada prueba se anota con la misma plantilla: commit, equipo, procedimiento, resultado y lo que no demuestra. Lo no ejecutado se declara NO EJECUTADA y lo simulado no se presenta como físico. Parte del código, de las pruebas con adb y de las revisiones se hizo con agentes de IA (Claude y Codex); cada responsable puede explicar su solución. En la demo, cada integrante explica además un tema fuera de su foco: Walther la autonomía de la placa, Winderson la reproducción del proyecto desde un clon limpio y Maximiliano el permiso de control de las órdenes."),
];

const sec8 = [
  H1("8 Limitaciones y trabajo futuro"),
  P("El prototipo no pudo medir ruido real: el INMP441 falló y, activo, interfiere con la OLED. Tampoco emitió sonido, porque no hubo amplificador. Las fichas integradas en el Galaxy, el corte de red de 5 minutos completo y la medición de consumo quedaron sin ejecutar, y la réplica hacia Windows no envía por red (D19). En seguridad, la partición de la placa no está cifrada ante acceso físico y no hay gesto de restablecimiento. En la interfaz faltan la prueba con TalkBack y las capturas del panel rediseñado con datos reales de la placa (las del 16-12 son de la APK anterior), y siguen abiertos problemas menores de UX, como el chip de estado que aparece dos veces en Conexión."),
  P("Como trabajo futuro quedan reemplazar el módulo de micrófono y separar su cableado del bus de la OLED, calibrar la ventana del toque, distinguir en el historial una confirmación aplicada de una vencida, medir el consumo con un instrumento con registro y repetir las fichas integradas en los dos teléfonos con la APK de entrega."),
];

const sec9 = [
  H1("9 Conclusión"),
  P("El Pet cumple su función principal de forma autónoma en la placa real: lleva la sesión de estudio con gestos físicos, sin red ni teléfono, y un Android real se empareja con identidad verificada y la consulta por HTTPS. Las protecciones del enlace y de las órdenes están implementadas, probadas en simulación y confirmadas contra la placa real con la misma batería de 11 casos, y los cambios protegidos se confirmaron con el toque físico en la placa real. Las limitaciones (micrófono, amplificador, consumo y fichas integradas) están declaradas con su causa, sin presentar como probado lo que no se ejecutó."),
];

const refs = [
  H1("Referencias"),
  ...[
    "Espressif Systems. ESP-IDF Programming Guide, ESP32-S3 (v5.5). https://docs.espressif.com/projects/esp-idf/en/stable/esp32s3/",
    "ISO/IEC 27400:2022. Cybersecurity — IoT security and privacy — Guidelines.",
    "W3C. Web Content Accessibility Guidelines (WCAG) 2.1. https://www.w3.org/TR/WCAG21/",
    "JetBrains. Kotlin Multiplatform. https://kotlinlang.org/docs/multiplatform.html",
    "Android Developers. Android Keystore system. https://developer.android.com/privacy-and-security/keystore",
  ].map((t) => B(t, 0, AlignmentType.LEFT)),
];

const PROFESOR = process.env.EDICION === "profesor";

// Solo en la versión para el profesor: consulta abierta sobre micrófono y sonido.
const anexo = [
  H1("Anexo A. Consulta: opciones para el micrófono y el sonido"),
  P("Le pedimos orientación para completar las dos funciones que no pudimos probar: la medición del ruido y el sonido. Todavía no compramos nada nuevo. Las opciones de A.3 son propuestas del equipo, y no verificamos su disponibilidad ni su precio."),
  H2("A.1 Hardware actual"),
  tableCaption("Tabla A1.", "Placa, módulos y conexiones verificadas al 16-12."),
  table([2600, 7520], ["Elemento", "Especificación"], [
    ["Microcontrolador", "ESP32-S3 SuperMini, chip ESP32-S3 FH4R2 (QFN56), revisión v0.2, dos núcleos. Flash de 4 MB y PSRAM de 2 MB cuádruple, ambas integradas. Wi-Fi de 2,4 GHz y USB-Serial/JTAG nativo. Firmware con ESP-IDF 5.5.6"],
    ["Alimentación", "5 V por el USB-C desde el PC; todos los módulos se alimentan desde los 3,3 V de la placa. Los GPIO trabajan a 3,3 V y no toleran 5 V"],
    ["Pines reservados", "GPIO19 y 20 (USB) y GPIO26 a 32 (flash y PSRAM internas). Se evitan los pines de arranque 0, 3, 45 y 46"],
    ["OLED", "1,3 pulgadas, 128×64, controlador SH1106 por I²C en 0x3C, a 100 o 400 kHz. SDA en GPIO8 y SCL en GPIO9"],
    ["TTP223 y LED", "TTP223 en GPIO4, activo alto. LED en GPIO5 con una resistencia de 330 Ω"],
    ["Micrófono INMP441", "Módulo MEMS I²S de 6 pines, en protoboard con cables macho-hembra. SCK en GPIO10, WS en GPIO11 y SD en GPIO12 (también se probó en GPIO13); L/R a GND. El firmware usa I2S0 como maestro, formato Philips, slots de 32 bits, canal izquierdo y 16 kHz, con ventanas de 100 ms. Calcula un nivel relativo de 0 a 1, sin guardar ni enviar audio"],
    ["Salida de sonido prevista", "Amplificador MAX98357A (I²S1, 16 bits, 16 kHz) con un parlante de 3 W y 4 Ω. Los sonidos son PCM guardados en la flash (unos 130 KB). El parlante está, pero el amplificador no: los pines siguen sin asignar"],
    ["Instrumentos", "Multímetro DT-830B. No tenemos osciloscopio ni analizador lógico"],
  ]),
  H2("A.2 Qué observamos"),
  B([["Micrófono, 28-11. ", { bold: true }], "Todas las muestras llegaron en cero y SCK medía 0 V."]),
  B([["Micrófono, 09-12. ", { bold: true }], "Se retiró la soldadura que tocaba el aro del módulo. Con la prueba corriendo se midió VDD en 3,30 V, SCK en 1,56 V y WS en 1,64 V, lo que indica que el reloj llega, y SD tenía continuidad con el GPIO. Aun así, las muestras siguieron en cero con SD en GPIO12 y en GPIO13. Ese día el módulo recibió por error la alimentación invertida, pero ya fallaba antes. La causa no está determinada; el módulo es el principal sospechoso y no tenemos otro para comparar."]),
  B([["Interferencia con la OLED. ", { bold: true }], "Con el I²S del micrófono activo, el bus I²C de la OLED (SCL en GPIO9, junto a GPIO10) se cuelga y la pantalla muestra ruido. Con el micrófono desactivado, todo funciona. Lo más probable es un acoplamiento entre los cables largos de la protoboard, pero no pudimos medirlo."]),
  B([["Sonido. ", { bold: true }], "No conseguimos el MAX98357A por falta de stock, así que no hubo ninguna prueba de sonido."]),
  H2("A.3 Opciones que evaluamos"),
  tableCaption("Tabla A2.", "Opciones para medir el ruido."),
  table([2500, 2600, 2510, 2510], ["Opción", "Qué cambia", "A favor", "En contra"], [
    ["1. Otro INMP441, con los pines del I²S lejos de GPIO8–9 y cables cortos", "Solo el cableado y la configuración de pines", "El código ya está hecho y probado en QEMU", "Si el módulo no era la causa, el fallo se repite"],
    ["2. Micrófono MEMS con salida PDM", "La lectura pasa al modo PDM del ESP32-S3, con 2 pines (reloj y datos)", "Menos cables; el chip lo soporta por hardware", "Hay que cambiar la lectura en el firmware; disponibilidad local por confirmar"],
    ["3. Electret con preamplificador analógico (por ejemplo, MAX9814 o MAX4466) conectado al ADC", "La lectura pasa al ADC", "Se puede verificar con el multímetro (unos 1,6 V en reposo) y no necesita reloj; mantiene el nivel relativo de 0 a 1", "Más ruido y necesita calibración; hay que escribir la lectura nueva"],
  ]),
  tableCaption("Tabla A3.", "Opciones para el sonido."),
  table([2500, 2600, 2510, 2510], ["Opción", "Qué cambia", "A favor", "En contra"], [
    ["1. MAX98357A cuando haya stock (diseño actual)", "Nada en el software", "Ya está implementado, con los sonidos en la flash", "Depende del stock"],
    ["2. Otro amplificador clase D con entrada I²S", "Pines y, quizás, el formato de las muestras", "El cambio de código es mínimo", "Hay que confirmar que el módulo sea compatible"],
    ["3. Amplificador analógico (por ejemplo, PAM8403 a 5 V) alimentado con PWM filtrado", "Salida de audio por PWM (LEDC) con un filtro RC", "Usa el parlante de 3 W y 4 Ω que ya tenemos", "Menor calidad y ruido del PWM; hay que escribir la salida nueva"],
    ["4. Zumbador pasivo con PWM", "Tonos simples por PWM", "Lo más sencillo de montar", "No reproduce los sonidos PCM; el diseño aprobado lo excluye, así que solo lo usaríamos con su aprobación"],
  ]),
  H2("A.4 Preguntas"),
  B("¿Recomienda alguna de estas opciones para el micrófono, u otro módulo que se consiga en el país?"),
  B("Para el sonido, ¿acepta un amplificador distinto del MAX98357A, o un zumbador como alternativa temporal?"),
  B("Para esta evaluación, ¿podemos declarar el micrófono y el sonido como una limitación acordada, con su aprobación por escrito, y completarlos en la siguiente entrega?"),
  B("¿Tiene alguna sugerencia para diagnosticar el INMP441 sin osciloscopio, o podemos usar uno del laboratorio?"),
];

const doc = new Document({
  creator: "Equipo Pet IoT",
  title: "Informe de la Evaluación 2 · Pet agéntico IoT",
  styles: {
    default: { document: { run: { font: FONT, size: BODY } } },
    paragraphStyles: [
      { id: "Heading1", name: "Heading 1", basedOn: "Normal", next: "Normal", quickFormat: true, run: { font: FONT, size: 26, bold: true, color: RED }, paragraph: { spacing: { before: 280, after: 140 }, keepNext: true, outlineLevel: 0 } },
      { id: "Heading2", name: "Heading 2", basedOn: "Normal", next: "Normal", quickFormat: true, run: { font: FONT, size: 22, bold: true }, paragraph: { spacing: { before: 220, after: 100 }, keepNext: true, outlineLevel: 1 } },
    ],
  },
  numbering: { config: [{ reference: "bullets", levels: [
    { level: 0, format: LevelFormat.BULLET, text: "•", alignment: AlignmentType.LEFT, style: { paragraph: { indent: { left: 540, hanging: 270 } } } },
    { level: 1, format: LevelFormat.BULLET, text: "–", alignment: AlignmentType.LEFT, style: { paragraph: { indent: { left: 1000, hanging: 270 } } } },
  ] }] },
  sections: [{
    properties: { page: { size: { width: 12240, height: 15840 }, margin: { top: 2650, bottom: 1300, left: MARGIN_X, right: MARGIN_X, header: 0, footer: 300 } } },
    headers: { default: new Header({ children: [new Paragraph({ children: [banner] })] }) },
    footers: { default: new Footer({ children: [new Paragraph({ children: [bar] })] }) },
    children: [...cover, ...intro, ...sec1, ...sec2, ...sec3, ...sec4, ...sec5, ...sec6, ...sec7, ...sec8, ...sec9, ...refs, ...(PROFESOR ? anexo : [])],
  }],
});

Packer.toBuffer(doc).then((buf) => {
  fs.writeFileSync(path.join(__dirname, "..", PROFESOR ? "EVA2-informe-profesor.docx" : "EVA2-informe-final.docx"), buf);
  console.log("ok");
});
