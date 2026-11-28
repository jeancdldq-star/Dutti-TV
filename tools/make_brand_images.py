#!/usr/bin/env python3
"""
Genera las imágenes de la marca Dutti TV a partir de la letra de la app (Bebas Neue).

    python3 tools/make_brand_images.py

Logo: «D-TV» en rojo sobre negro, letra alta y estrecha, con los extremos algo más altos que el centro (la base hace
una sonrisa). Escribe:
  - app/src/main/res/drawable-*/ic_launcher.png            icono de la app (cuadrado negro redondeado con D-TV)
  - app/src/main/res/drawable-*/banner.png                 banner del menú de apps de la tele (DUTTI TV en rojo)
  - core/ui/src/main/res/drawable-nodpi/brand_logo.png     cuadrado D-TV de la barra superior, bienvenida y perfiles
  - core/ui/src/main/res/drawable-nodpi/brand_wordmark.png palabra DUTTI TV en rojo, al lado del cuadrado
  - core/ui/src/main/res/drawable-nodpi/intro_logo.png     D-TV grande para la entrada (fondo transparente)
  - feature/settings/src/main/assets/phone_config_logo.png logo de la página de configuración desde el móvil
Necesita Pillow (pip3 install pillow).
"""
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = Path(__file__).resolve().parent.parent
FONT = ROOT / "core/ui/src/main/res/font/bebas_neue.ttf"
NODPI = ROOT / "core/ui/src/main/res/drawable-nodpi"

MARK = "D-TV"
NAME = "DUTTI TV"
RED_TOP = (240, 20, 30)
RED_BOTTOM = (176, 6, 16)
BLACK = (10, 10, 12)
LAUNCHER = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
BANNER = {"xhdpi": (320, 180), "xxhdpi": (480, 270), "xxxhdpi": (640, 360)}


def font_for_cap_height(cap: int) -> ImageFont.FreeTypeFont:
    """Tamaño de letra cuya mayúscula mide [cap] píxeles."""
    size = cap
    for _ in range(6):
        font = ImageFont.truetype(str(FONT), size)
        top, bottom = font.getbbox("H")[1], font.getbbox("H")[3]
        size = round(size * cap / (bottom - top))
    return ImageFont.truetype(str(FONT), size)


def red_mark(text: str, cap: int, curve: float = 0.10, tracking: float = 0.06, shadow: bool = True) -> Image.Image:
    """Letras rojas con degradado; cada columna se alarga hacia abajo según su distancia al centro."""
    font = font_for_cap_height(cap)
    cap_top = font.getbbox("H")[1]
    widths = [cap * 0.18 if ch == " " else font.getbbox(ch)[2] - font.getbbox(ch)[0] for ch in text]
    gap = round(cap * tracking)
    pad = max(4, cap // 20)
    w = int(sum(widths) + gap * (len(text) - 1) + 2 * pad)
    mask = Image.new("L", (w, cap + 2 * pad), 0)
    draw = ImageDraw.Draw(mask)
    x = pad
    for ch, cw in zip(text, widths):
        if ch != " ":
            draw.text((x - font.getbbox(ch)[0], pad - cap_top), ch, font=font, fill=255)
        x += cw + gap
    h = int(mask.height * (1 + curve)) + 1
    warped = Image.new("L", (w, h), 0)
    for cx in range(w):
        k = abs(cx - w / 2) / (w / 2)
        column = mask.crop((cx, 0, cx + 1, mask.height))
        warped.paste(column.resize((1, round(mask.height * (1 + curve * k * k))), Image.BICUBIC), (cx, 0))
    gradient = Image.new("RGB", (1, h))
    for y in range(h):
        f = y / (h - 1)
        gradient.putpixel((0, y), tuple(round(RED_TOP[i] + (RED_BOTTOM[i] - RED_TOP[i]) * f) for i in range(3)))
    out = Image.new("RGBA", (w + 2 * pad, h + 2 * pad), (0, 0, 0, 0))
    if shadow:
        dark = Image.new("RGBA", out.size, (0, 0, 0, 0))
        dark.paste(Image.new("RGBA", (w, h), (0, 0, 0, 200)), (pad, pad + max(1, cap // 60)), warped)
        out = Image.alpha_composite(out, dark.filter(ImageFilter.GaussianBlur(max(1, cap / 30))))
    out.paste(gradient.resize((w, h)).convert("RGBA"), (pad, pad), warped)
    return out.crop(out.getbbox())


def fit(image: Image.Image, max_w: float, max_h: float) -> Image.Image:
    scale = min(max_w / image.width, max_h / image.height)
    return image.resize((max(1, round(image.width * scale)), max(1, round(image.height * scale))), Image.LANCZOS)


def tile(size: int) -> Image.Image:
    """Cuadrado negro de esquinas redondeadas con D-TV (se dibuja grande y se reduce para que quede nítido)."""
    big = max(size, 512)
    out = Image.new("RGBA", (big, big), (0, 0, 0, 0))
    mask = Image.new("L", (big, big), 0)
    ImageDraw.Draw(mask).rounded_rectangle((0, 0, big - 1, big - 1), big // 6, fill=255)
    out.paste(Image.new("RGBA", (big, big), BLACK + (255,)), (0, 0), mask)
    logo = fit(red_mark(MARK, big), big * 0.78, big * 0.62)
    out.alpha_composite(logo, ((big - logo.width) // 2, (big - logo.height) // 2))
    return out if big == size else out.resize((size, size), Image.LANCZOS)


def save(image: Image.Image, path: Path):
    image.save(path, optimize=True)
    print(path.relative_to(ROOT), image.size)


def main():
    for density, px in LAUNCHER.items():
        save(tile(px), ROOT / f"app/src/main/res/drawable-{density}/ic_launcher.png")
    for density, (w, h) in BANNER.items():
        banner = Image.new("RGBA", (w, h), BLACK + (255,))
        name = fit(red_mark(NAME, h), w * 0.80, h * 0.46)
        banner.alpha_composite(name, ((w - name.width) // 2, (h - name.height) // 2))
        save(banner.convert("RGB"), ROOT / f"app/src/main/res/drawable-{density}/banner.png")
    save(tile(256), NODPI / "brand_logo.png")
    wordmark = fit(red_mark(NAME, 240), 10_000, 116)
    canvas = Image.new("RGBA", (wordmark.width + 4, 120), (0, 0, 0, 0))
    canvas.alpha_composite(wordmark, (2, (120 - wordmark.height) // 2))
    save(canvas, NODPI / "brand_wordmark.png")
    save(fit(red_mark(MARK, 900), 1_400, 900), NODPI / "intro_logo.png")
    save(tile(192), ROOT / "feature/settings/src/main/assets/phone_config_logo.png")


if __name__ == "__main__":
    main()
