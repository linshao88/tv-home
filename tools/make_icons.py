#!/usr/bin/env python3
"""Generate launcher icon + TV banner (gradient + tile motif)."""
import os
from PIL import Image, ImageDraw, ImageFont, ImageFilter

ROOT = os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "res")
FONT_CJK = "/usr/share/fonts/opentype/noto/NotoSerifCJK-Bold.ttc"
FONT_SANS = "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf"


def gradient(w, h, top, mid, bottom):
    img = Image.new("RGB", (w, h))
    px = img.load()
    for y in range(h):
        t = y / max(h - 1, 1)
        if t < 0.55:
            k = t / 0.55
            c = tuple(int(top[i] + (mid[i] - top[i]) * k) for i in range(3))
        else:
            k = (t - 0.55) / 0.45
            c = tuple(int(mid[i] + (bottom[i] - mid[i]) * k) for i in range(3))
        for x in range(w):
            px[x, y] = c
    return img


def glow(base, cx, cy, r, color, alpha=110):
    layer = Image.new("RGBA", base.size, (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)
    d.ellipse([cx - r, cy - r, cx + r, cy + r], fill=color + (alpha,))
    layer = layer.filter(ImageFilter.GaussianBlur(r // 2))
    return Image.alpha_composite(base.convert("RGBA"), layer)


def tiles(draw, x0, y0, tw, th, gap, cols, rows, radius):
    palette = [(255, 90, 95), (255, 159, 10), (48, 209, 88),
               (10, 132, 255), (191, 90, 242), (100, 210, 255)]
    i = 0
    for r in range(rows):
        for c in range(cols):
            x = x0 + c * (tw + gap)
            y = y0 + r * (th + gap)
            col = palette[i % len(palette)]
            draw.rounded_rectangle([x, y, x + tw, y + th], radius=radius,
                                   fill=col + (235,))
            i += 1


def make_icon():
    s = 512
    img = gradient(s, s, (11, 16, 38), (27, 42, 94), (59, 29, 94))
    img = glow(img, 400, 90, 170, (10, 132, 255), 120)
    img = glow(img, 80, 430, 150, (191, 90, 242), 100)
    d = ImageDraw.Draw(img)
    tiles(d, 86, 150, 100, 58, 20, 3, 3, 14)
    try:
        f = ImageFont.truetype(FONT_CJK, 64)
        d.text((s // 2, 92), "电视桌面", font=f, fill=(255, 255, 255, 255),
               anchor="mm")
    except Exception:
        pass
    out = os.path.join(ROOT, "mipmap-xxxhdpi", "ic_launcher.png")
    img.convert("RGB").save(out)
    print(out)


def make_banner():
    w, h = 1280, 720
    img = gradient(w, h, (11, 16, 38), (27, 42, 94), (59, 29, 94))
    img = glow(img, 1080, 110, 300, (10, 132, 255), 120)
    img = glow(img, 140, 640, 260, (191, 90, 242), 100)
    d = ImageDraw.Draw(img)
    tiles(d, 90, 430, 160, 92, 26, 6, 2, 18)
    try:
        f1 = ImageFont.truetype(FONT_CJK, 110)
        d.text((92, 120), "电视桌面", font=f1, fill=(255, 255, 255, 255))
        f2 = ImageFont.truetype(FONT_SANS, 44)
        d.text((96, 262), "TV HOME", font=f2, fill=(200, 215, 255, 255))
    except Exception:
        pass
    out = os.path.join(ROOT, "drawable-nodpi", "banner.png")
    img.convert("RGB").save(out)
    print(out)


if __name__ == "__main__":
    make_icon()
    make_banner()
