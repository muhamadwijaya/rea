#!/usr/bin/env python3
"""Membuat ikon launcher & logo aplikasi dari gambar logo SHARX CODE.

Pemakaian: python3 tools/make_icons.py branding/sharx_logo_source.jpg
Butuh Pillow (pip install pillow).
"""
import os
import sys

from PIL import Image, ImageDraw, ImageFilter

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(ROOT, "app", "src", "main", "res")
BG = (15, 24, 39)  # warna latar logo asli (#0F1827)

# Kotak area logo pada gambar 1159x271 (sirip + tulisan), diskalakan proporsional.
FIN_BOX = (330, 48, 598, 210)
BANNER_BOX = (205, 45, 950, 271)


def to_transparent(img: Image.Image, only_green: bool = False) -> Image.Image:
    """Ubah latar navy menjadi transparan dengan alpha halus (anti-alias).

    only_green=True membuang piksel non-hijau (huruf putih di bawah sirip).
    """
    img = img.convert("RGB")
    out = Image.new("RGBA", img.size)
    src = img.load()
    dst = out.load()
    for y in range(img.height):
        for x in range(img.width):
            r, g, b = src[x, y]
            dist = max(abs(r - BG[0]), abs(g - BG[1]), abs(b - BG[2]))
            a = 0.0 if dist < 18 else min(1.0, (dist - 18) / 70.0)
            if a <= 0 or (only_green and not (g > r and g > b + 25)):
                dst[x, y] = (0, 0, 0, 0)
                continue
            # un-premultiply terhadap warna latar
            cr = int(max(0, min(255, (r - BG[0] * (1 - a)) / a)))
            cg = int(max(0, min(255, (g - BG[1] * (1 - a)) / a)))
            cb = int(max(0, min(255, (b - BG[2] * (1 - a)) / a)))
            dst[x, y] = (cr, cg, cb, int(a * 255))
    return out


def scale(img, box_w, box_h):
    ratio = min(box_w / img.width, box_h / img.height)
    return img.resize((max(1, int(img.width * ratio)), max(1, int(img.height * ratio))), Image.LANCZOS)


def save(img, *parts):
    path = os.path.join(RES, *parts)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    img.save(path, optimize=True)


def main(source):
    src = Image.open(source).convert("RGB")
    sx, sy = src.width / 1159.0, src.height / 271.0
    box = lambda b: (int(b[0] * sx), int(b[1] * sy), int(b[2] * sx), int(b[3] * sy))

    fin = to_transparent(src.crop(box(FIN_BOX)), only_green=True)
    banner = to_transparent(src.crop(box(BANNER_BOX)))
    fin = fin.crop(fin.getbbox())
    banner = banner.crop(banner.getbbox())

    # Logo di dalam aplikasi
    save(banner, "drawable-nodpi", "sharx_logo.png")
    save(scale(fin, 360, 360), "drawable-nodpi", "sharx_fin.png")

    # Adaptive icon foreground (108dp, area aman ~66dp di tengah)
    for folder, px in {"mdpi": 108, "hdpi": 162, "xhdpi": 216, "xxhdpi": 324, "xxxhdpi": 432}.items():
        canvas = Image.new("RGBA", (px, px), (0, 0, 0, 0))
        f = scale(fin, int(px * 0.56), int(px * 0.56))
        canvas.alpha_composite(f, ((px - f.width) // 2, (px - f.height) // 2 + int(px * 0.01)))
        save(canvas, f"mipmap-{folder}", "ic_launcher_foreground.png")

    # Ikon lama (API 24-25): persegi membulat & bundar dengan latar navy
    for folder, px in {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}.items():
        big = px * 4
        for name, round_icon in (("ic_launcher.png", False), ("ic_launcher_round.png", True)):
            canvas = Image.new("RGBA", (big, big), (0, 0, 0, 0))
            mask = Image.new("L", (big, big), 0)
            d = ImageDraw.Draw(mask)
            if round_icon:
                d.ellipse((0, 0, big - 1, big - 1), fill=255)
            else:
                d.rounded_rectangle((0, 0, big - 1, big - 1), radius=int(big * 0.22), fill=255)
            bg = Image.new("RGBA", (big, big), BG + (255,))
            canvas.paste(bg, (0, 0), mask)
            f = scale(fin, int(big * 0.66), int(big * 0.66))
            canvas.alpha_composite(f, ((big - f.width) // 2, (big - f.height) // 2))
            save(canvas.resize((px, px), Image.LANCZOS), f"mipmap-{folder}", name)

    # Ikon Play Store / README 512px
    store = Image.new("RGBA", (512, 512), BG + (255,))
    f = scale(fin, 330, 330)
    store.alpha_composite(f, ((512 - f.width) // 2, (512 - f.height) // 2))
    store.convert("RGB").save(os.path.join(ROOT, "branding", "ic_launcher_512.png"), optimize=True)
    print("Ikon dibuat.")


if __name__ == "__main__":
    main(sys.argv[1] if len(sys.argv) > 1 else os.path.join(ROOT, "branding", "sharx_logo_source.jpg"))
