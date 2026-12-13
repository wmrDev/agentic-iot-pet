"""Block diagram of the Pet IoT for the report (indicator 1)."""
from PIL import Image, ImageDraw, ImageFont

W, H = 1800, 1000
img = Image.new("RGB", (W, H), "white")
d = ImageDraw.Draw(img)
F = r"C:\Windows\Fonts\verdana.ttf"
FB = r"C:\Windows\Fonts\verdanab.ttf"
f_title = ImageFont.truetype(FB, 30)
f_box = ImageFont.truetype(FB, 26)
f_sub = ImageFont.truetype(F, 21)
f_link = ImageFont.truetype(F, 21)

RED = (192, 0, 43)
GREY = (90, 90, 90)
FILL_HW = (252, 236, 238)
FILL_APP = (235, 241, 250)
FILL_MCU = (255, 247, 225)


def box(x0, y0, x1, y1, title, sub, fill, border=GREY):
    d.rounded_rectangle((x0, y0, x1, y1), radius=18, fill=fill, outline=border, width=3)
    cx = (x0 + x1) / 2
    lines = [(title, f_box)] + [(s, f_sub) for s in sub]
    total = sum(f.getbbox(t)[3] + 8 for t, f in lines)
    y = (y0 + y1) / 2 - total / 2
    for t, f in lines:
        w = d.textlength(t, font=f)
        d.text((cx - w / 2, y), t, font=f, fill=(20, 20, 20))
        y += f.getbbox(t)[3] + 8


def arrow(x0, y0, x1, y1, both=False, dashed=False, color=GREY):
    if dashed:
        import math
        length = math.hypot(x1 - x0, y1 - y0)
        n = int(length // 22)
        for i in range(0, n, 2):
            a = i / n
            b = min((i + 1) / n, 1)
            d.line((x0 + (x1 - x0) * a, y0 + (y1 - y0) * a, x0 + (x1 - x0) * b, y0 + (y1 - y0) * b),
                   fill=color, width=4)
    else:
        d.line((x0, y0, x1, y1), fill=color, width=4)

    def head(xa, ya, xb, yb):
        import math
        ang = math.atan2(yb - ya, xb - xa)
        s = 18
        p1 = (xb - s * math.cos(ang - 0.45), yb - s * math.sin(ang - 0.45))
        p2 = (xb - s * math.cos(ang + 0.45), yb - s * math.sin(ang + 0.45))
        d.polygon([(xb, yb), p1, p2], fill=color)

    head(x0, y0, x1, y1)
    if both:
        head(x1, y1, x0, y0)


def label(x, y, text, color=GREY):
    for i, line in enumerate(text.split("|")):
        w = d.textlength(line, font=f_link)
        d.text((x - w / 2, y + i * 27), line, font=f_link, fill=color)


# Pet frame
d.rounded_rectangle((40, 70, 1040, 960), radius=24, outline=RED, width=4)
d.text((70, 20), "Pet · ESP32-S3 SuperMini", font=f_title, fill=RED)

box(80, 130, 380, 290, "INMP441", ["nivel de ruido relativo", "(falló en banco)"], FILL_HW)
box(80, 360, 380, 520, "TTP223", ["gestos y", "confirmación física"], FILL_HW)
box(470, 245, 1000, 545, "Lógica autónoma", ["sesión de estudio, umbral,", "aviso, gestos y búfer", "de 600 muestras", "servidor HTTPS"], FILL_MCU, RED)
box(80, 640, 330, 790, "OLED 128×64", ["cara de la mascota"], FILL_HW)
box(380, 640, 630, 790, "LED", ["aviso y escucha"], FILL_HW)
box(680, 640, 1000, 790, "MAX98357A", ["y parlante", "(no adquirido)"], FILL_HW)

arrow(380, 210, 470, 330)
arrow(380, 440, 470, 440)
arrow(600, 545, 205, 640)
arrow(700, 545, 505, 640)
arrow(830, 545, 840, 640, dashed=True)
d.text((80, 840), "Funciona sin teléfono ni red: la sesión y los avisos", font=f_sub, fill=GREY)
d.text((80, 872), "viven en la placa.", font=f_sub, fill=GREY)

# Clients
box(1300, 150, 1760, 370, "App Android", ["acceso local (PBKDF2),", "panel e historial (Room)", "INFINIX · Galaxy S24 Ultra"], FILL_APP)
box(1300, 620, 1760, 920, "App Windows", ["mismo protocolo", "alta inicial por USB"], FILL_APP)

arrow(1000, 330, 1300, 260, both=True, color=RED)
label(1160, 165, "Wi-Fi local|HTTPS + JSON|clave fijada (pin)", RED)
arrow(1000, 480, 1300, 700, both=True, color=RED)
label(1170, 470, "mismo enlace", RED)
arrow(1300, 880, 1044, 880, dashed=True)
label(1170, 895, "USB: alta inicial")

img.save("diagrama.png")
print("ok")
