#!/usr/bin/env python3
"""
Genera las imágenes con el nombre de la app (Dutti TV) a partir de la letra de la app (Bebas Neue).

    python3 tools/make_brand_images.py

Escribe:
  - core/ui/src/main/res/drawable-nodpi/brand_wordmark.png   palabra de la barra superior, bienvenida y perfiles
  - core/ui/src/main/res/drawable-nodpi/intro_letter_N.png    una imagen por letra para la animación de entrada
  - app/src/main/res/drawable-*/banner.png                    banner del menú de apps de la tele (borra el texto
                                                              antiguo del dibujo y escribe el nombre nuevo)
y muestra los rectángulos de las letras para LetterBoxes en IntroScreen.kt.
Necesita Pillow (pip3 install pillow).
"""
from pathlib import Path

from PIL import Image, ImageChops, ImageDraw, ImageFilter, ImageFont

ROOT = Path(__file__).resolve().parent.parent
FONT = ROOT / "core/ui/src/main/res/font/bebas_neue.ttf"
NODPI = ROOT / "core/ui/src/main/res/drawable-nodpi"
WORD = "DUTTI TV"

LIGHT_TOP = (246, 246, 246)
LIGHT_BOTTOM = (214, 214, 216)
EDGE = (70, 6, 6)  # relieve rojo muy oscuro, como el de las letras del logo original


def font_for_cap_height(cap_height: int) -> ImageFont.FreeTypeFont:
    """Tamaño de letra cuya mayúscula mide [cap_height] píxeles."""
    size = cap_height
    for _ in range(6):
        font = ImageFont.truetype(str(FONT), size)
        top, bottom = font.getbbox("H")[1], font.getbbox("H")[3]
        size = round(size * cap_height / (bottom - top))
    return ImageFont.truetype(str(FONT), size)


def glyph_mask(text: str, font: ImageFont.FreeTypeFont, pad: int) -> Image.Image:
    left, top, right, bottom = font.getbbox(text)
    mask = Image.new("L", (right - left + 2 * pad, bottom - top + 2 * pad), 0)
    ImageDraw.Draw(mask).text((pad - left, pad - top), text, font=font, fill=255)
    return mask


def vertical_gradient(size, top, bottom) -> Image.Image:
    w, h = size
    grad = Image.new("RGB", (1, h))
    for y in range(h):
        f = y / max(1, h - 1)
        grad.putpixel((0, y), tuple(round(top[i] + (bottom[i] - top[i]) * f) for i in range(3)))
    return grad.resize((w, h))


def embossed(text: str, cap_height: int) -> Image.Image:
    """Letras claras con relieve oscuro abajo a la derecha (estilo del logo original)."""
    depth = max(2, cap_height // 40)
    pad = depth + 2
    mask = glyph_mask(text, font_for_cap_height(cap_height), pad)
    out = Image.new("RGBA", mask.size, (0, 0, 0, 0))
    edge = Image.new("L", mask.size, 0)
    for k in range(1, depth + 1):
        edge = ImageChops.lighter(edge, ImageChops.offset(mask, k, k // 2))
    out.paste(Image.new("RGBA", mask.size, EDGE + (255,)), (0, 0), edge)
    face = vertical_gradient(mask.size, LIGHT_TOP, LIGHT_BOTTOM).convert("RGBA")
    out.paste(face, (0, 0), mask)
    return out.crop(out.getbbox())


def write_wordmark():
    image = embossed(WORD, 112)
    canvas = Image.new("RGBA", (image.width + 4, 120), (0, 0, 0, 0))
    canvas.paste(image, (2, (120 - image.height) // 2), image)
    canvas.save(NODPI / "brand_wordmark.png", optimize=True)
    print("brand_wordmark.png", canvas.size)


def write_intro_letters():
    # Unidades del logo original (1254 × 1254). Las letras de BAMBI medían ~255 de alto y ocupaban x 320–944
    # sobre el suelo y = 1095; aquí son algo más pequeñas porque DUTTI TV tiene más letras.
    cap = 214
    baseline = 1095
    gap = 22
    space = 62
    letters = [(i, ch) for i, ch in enumerate(WORD) if ch != " "]
    images = [embossed(ch, cap) for _, ch in letters]
    total = sum(im.width for im in images) + gap * (len(images) - 1) + (space - gap) * WORD.count(" ")
    x = 632 - total / 2
    boxes = []
    for n, ((index, ch), image) in enumerate(zip(letters, images), start=1):
        if index > 0 and WORD[index - 1] == " ":
            x += space - gap
        image.save(NODPI / f"intro_letter_{n}.png", optimize=True)
        boxes.append((round(x), baseline - image.height, round(x) + image.width, baseline))
        x += image.width + gap
    print("LetterBoxes:")
    for box in boxes:
        print("    Rect(%sf, %sf, %sf, %sf)," % box)


def write_banners():
    for density in ("xhdpi", "xxhdpi", "xxxhdpi"):
        path = ROOT / f"app/src/main/res/drawable-{density}/banner.png"
        banner = Image.open(path).convert("RGB")
        w, h = banner.size
        # El texto antiguo es la zona clara de la derecha (el gato está a la izquierda de 0.62 del ancho).
        x0 = int(w * 0.62)
        px = banner.load()
        light = [(x, y) for x in range(x0, w) for y in range(h) if min(px[x, y]) > 150]
        if light:
            left = min(p[0] for p in light) - 4
            right = max(p[0] for p in light) + 4
            top = min(p[1] for p in light) - 6
            bottom = max(p[1] for p in light) + 8
            # Rellena columna a columna mezclando el rojo de encima y de debajo: el degradado del fondo sigue liso.
            for x in range(left, min(w, right + 1)):
                above, below = px[x, max(0, top - 1)], px[x, min(h - 1, bottom + 1)]
                for y in range(top, bottom + 1):
                    f = (y - top) / max(1, bottom - top)
                    px[x, y] = tuple(round(above[i] + (below[i] - above[i]) * f) for i in range(3))
            region = banner.crop((left - 8, top - 8, right + 8, bottom + 8)).filter(ImageFilter.GaussianBlur(3))
            banner.paste(region.crop((8, 8, region.width - 8, region.height - 8)), (left, top))
        title = embossed("DUTTI", round(h * 0.23))
        subtitle = embossed("TV", round(h * 0.13))
        block_h = title.height + round(h * 0.035) + subtitle.height
        cx = round(w * 0.79)
        y = (h - block_h) // 2
        out = banner.convert("RGBA")
        shadow = Image.new("RGBA", out.size, (0, 0, 0, 0))
        for image, top_y in ((title, y), (subtitle, y + title.height + round(h * 0.035))):
            pos = (cx - image.width // 2, top_y)
            shadow.paste(Image.new("RGBA", image.size, (0, 0, 0, 120)), (pos[0] + 2, pos[1] + 3), image)
        out = Image.alpha_composite(out, shadow.filter(ImageFilter.GaussianBlur(max(1, h // 120))))
        for image, top_y in ((title, y), (subtitle, y + title.height + round(h * 0.035))):
            out.paste(image, (cx - image.width // 2, top_y), image)
        out.convert("RGB").save(path, optimize=True)
        print(path.relative_to(ROOT), out.size)


if __name__ == "__main__":
    write_wordmark()
    write_intro_letters()
    write_banners()
