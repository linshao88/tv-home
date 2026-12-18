#!/usr/bin/env python3
"""生成 README 效果图（示意图）：镜像 TileArt.java 磁贴设计与 Wallpapers.java 壁纸场景，
用 PIL 绘制，非真机截图。用法：python3 tools/make_mockups.py
输出：docs/img/home.jpg、docs/img/focus.jpg（屏保图不在此生成）。"""
import math
import os
import random

import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "docs", "img")
SANS = "/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc"
SANS_B = "/usr/share/fonts/opentype/noto/NotoSansCJK-Bold.ttc"
SC = 2  # NotoSansCJK ttc 中简体中文索引


def font(size, bold=False):
    return ImageFont.truetype(SANS_B if bold else SANS, int(size), index=SC)


def rgb(hexint):
    return ((hexint >> 16) & 255, (hexint >> 8) & 255, hexint & 255)


def rgba(hexint):
    return ((hexint >> 16) & 255, (hexint >> 8) & 255, hexint & 255,
            (hexint >> 24) & 255)


# ---------------------------------------------------------------- 渐变工具

def diag_gradient(w, h, stops):
    """对角三段渐变，stops=[(pos, (r,g,b)), ...]"""
    y, x = np.mgrid[0:h, 0:w].astype(np.float32)
    t = (x / max(w - 1, 1) * 0.72 + y / max(h - 1, 1) * 0.28)
    img = np.zeros((h, w, 3), np.float32)
    for i in range(len(stops) - 1):
        p0, c0 = stops[i]
        p1, c1 = stops[i + 1]
        m = (t >= p0) & (t <= p1)
        f = np.clip((t - p0) / max(p1 - p0, 1e-6), 0, 1)[..., None]
        seg = np.array(c0, np.float32) * (1 - f) + np.array(c1, np.float32) * f
        img = np.where(m[..., None], seg, img)
    img = np.where((t > stops[-1][0])[..., None],
                   np.array(stops[-1][1], np.float32), img)
    return Image.fromarray(img.astype(np.uint8), "RGB").convert("RGBA")


def v_gradient(w, h, stops):
    t = np.linspace(0, 1, h, dtype=np.float32)[:, None]
    img = np.zeros((h, w, 3), np.float32)
    tt = np.repeat(t, w, axis=1)
    for i in range(len(stops) - 1):
        p0, c0 = stops[i]
        p1, c1 = stops[i + 1]
        m = (tt >= p0) & (tt <= p1)
        f = np.clip((tt - p0) / max(p1 - p0, 1e-6), 0, 1)[..., None]
        seg = np.array(c0, np.float32) * (1 - f) + np.array(c1, np.float32) * f
        img = np.where(m[..., None], seg, img)
    return Image.fromarray(img.astype(np.uint8), "RGB").convert("RGBA")


def glow(base, cx, cy, r, color_rgba):
    w, h = base.size
    y, x = np.mgrid[0:h, 0:w].astype(np.float32)
    d = np.sqrt((x - cx) ** 2 + (y - cy) ** 2) / r
    a = np.clip(1 - d, 0, 1) ** 1.6 * (color_rgba[3] / 255.0)
    overlay = np.zeros((h, w, 4), np.uint8)
    overlay[..., 0], overlay[..., 1], overlay[..., 2] = color_rgba[:3]
    overlay[..., 3] = (a * 255).astype(np.uint8)
    base.alpha_composite(Image.fromarray(overlay, "RGBA"))


def v_overlay(base, y0, y1, top_rgba, bot_rgba):
    w, h = base.size
    hh = max(int(y1 - y0), 1)
    t = np.linspace(0, 1, hh, dtype=np.float32)[:, None, None]
    top = np.array(top_rgba, np.float32)
    bot = np.array(bot_rgba, np.float32)
    strip = (top * (1 - t) + bot * t).astype(np.uint8)
    strip = np.repeat(strip, w, axis=1)
    base.alpha_composite(Image.fromarray(strip, "RGBA"), (0, int(y0)))


def stars(base, count, seed, max_alpha=0.7, ymax=0.85):
    w, h = base.size
    rnd = random.Random(seed)
    d = ImageDraw.Draw(base, "RGBA")
    for _ in range(count):
        x = rnd.random() * w
        y = rnd.random() * h * ymax
        r = 0.8 + rnd.random() * 1.9
        a = int((0.25 + rnd.random() * 0.75) * max_alpha * 255)
        d.ellipse([x - r, y - r, x + r, y + r], fill=(255, 255, 255, a))


def ridge(base, base_ratio, color, seed, amp_ratio):
    w, h = base.size
    rnd = random.Random(seed)
    peaks = 9
    pts = [(0, h), (0, h * base_ratio)]
    for i in range(peaks + 1):
        x = w * i / peaks
        y = h * base_ratio - rnd.random() * h * amp_ratio
        pts.append((x, y))
    pts.append((w, h))
    ImageDraw.Draw(base, "RGBA").polygon(pts, fill=color + (255,))


# ---------------------------------------------------------------- 壁纸：极光

def wallpaper_aurora(w, h):
    img = v_gradient(w, h, [(0, rgb(0x02141C)), (0.55, rgb(0x06303A)),
                            (1, rgb(0x0A1F33))])
    stars(img, 160, 21, 0.7)
    colors = [0x5530FF9E, 0x402ED3C6, 0x338A6CFF, 0x2E30FF9E]
    for band in range(4):
        base_y = h * (0.16 + band * 0.085)
        amp = h * (0.075 + band * 0.018)
        thick = h * (0.16 - band * 0.022)
        layer = Image.new("RGBA", (w, h), (0, 0, 0, 0))
        pts = []
        for i in range(25):
            x = w * i / 24
            y = base_y + math.sin(i / 24 * math.pi * 2.2 + band * 1.1) * amp \
                - h * 0.10 * (i / 24)
            pts.append((x, y))
        for i in range(24, -1, -1):
            x = w * i / 24
            y = base_y + thick + math.sin(i / 24 * math.pi * 2.2 + band * 1.1) * amp \
                - h * 0.10 * (i / 24)
            pts.append((x, y))
        ImageDraw.Draw(layer).polygon(pts, fill=rgba(colors[band]))
        # 纵向渐隐：用 alpha 渐变蒙版
        mask = Image.new("L", (w, h), 0)
        md = ImageDraw.Draw(mask)
        md.polygon(pts, fill=255)
        grad = np.linspace(255, 0, h, dtype=np.float32)[:, None]
        grad = np.repeat(grad, w, axis=1)
        m = np.array(mask, np.float32) * grad / 255.0
        arr = np.array(layer)
        arr[..., 3] = (arr[..., 3].astype(np.float32) * m / 255.0).astype(np.uint8)
        img.alpha_composite(Image.fromarray(arr, "RGBA").filter(
            ImageFilter.GaussianBlur(6)))
    ridge(img, 0.86, rgb(0x04141F), 5, 0.05)
    ridge(img, 0.93, rgb(0x020B12), 9, 0.035)
    v_overlay(img, h * 0.55, h, (0, 0, 0, 0), (0, 0, 0, 64))
    return img


# ---------------------------------------------------------------- 品牌磁贴
# (name, sub, c0, c1, c2, glow, glyph, accent, text, glyph_id) 与 TileArt.java 对应
W_ = 0xFFFFFFFF
BRANDS = {
    "爱奇艺": ("IQIYI", 0x0A5C3F, 0x00A862, 0x04301F, 0x66A7F3C9, W_, 0xFFB9FFD9, W_, "ring_play"),
    "腾讯视频": ("TENCENT VIDEO", 0x0B3D91, 0x0A6CFF, 0x041E4D, 0x668FCBFF, W_, 0xFFFF9F0A, W_, "squircle_play"),
    "优酷": ("YOUKU", 0x123A8F, 0x2E7CF6, 0x1B1050, 0x669FC2FF, W_, 0xFF7FE7FF, W_, "swoosh_play"),
    "哔哩哔哩": ("BILIBILI", 0xFF8FAB, 0xFB7299, 0xC93A63, 0x66FFE3EC, W_, 0xFFFFD9E4, W_, "tv_face"),
    "芒果TV": ("MANGO TV", 0xFFB03A, 0xFF7A1A, 0xC23A04, 0x66FFE9B8, W_, 0xFF7BC950, W_, "mango"),
    "Netflix": ("", 0x2B2B2E, 0x141416, 0x000000, 0x55E50914, 0xFFE50914, 0xFF8E060D, W_, "ribbon_n"),
    "YouTube": ("", 0xFFFFFF, 0xF2F2F4, 0xD9D9DE, 0x33FF3B30, 0xFFFF0033, W_, 0xFF1C1C1E, "tube"),
    "Disney+": ("", 0x1B3FA0, 0x113CCF, 0x060F3D, 0x668FB4FF, W_, 0xFF9FD8FF, W_, "castle_arc"),
    "Emby": ("", 0x14401F, 0x2E7D46, 0x071F0E, 0x669FE8A8, 0xFF6FE36B, 0xFF2FA8C9, W_, "facet_play"),
    "Plex": ("", 0x33373C, 0x1F2226, 0x0C0E10, 0x55E5A00D, 0xFFE5A00D, 0xFFB97A08, W_, "chevron"),
    "Kodi": ("", 0x0B4F7C, 0x17A8DE, 0x062A4A, 0x66BDEBFF, W_, 0xFFBDEBFF, W_, "diamond_k"),
    "当贝市场": ("DANGBEI", 0x8F2D04, 0xF45D0C, 0x571B02, 0x66FFD9A8, W_, 0xFFFFE3C2, W_, "bag"),
    "沙发管家": ("SHAFA", 0x075E57, 0x12A594, 0x03332F, 0x66A8F0E2, W_, 0xFFC9FFF2, W_, "sofa"),
    "Apple TV": ("", 0x3A3A3C, 0x1C1C1E, 0x000000, 0x44FFFFFF, W_, 0xFFC7C7CC, W_, "squircle_play"),
    "Prime Video": ("", 0x063A5C, 0x0A6FA8, 0x02182B, 0x6600C2FF, W_, 0xFF00C2FF, W_, "smile_arrow"),
    "Spotify": ("", 0x1A2B20, 0x0E1F14, 0x050D08, 0x551DB954, 0xFF1ED760, 0xFF0E1F14, W_, "sound_circle"),
    "Twitch": ("", 0x5B2BC4, 0x9146FF, 0x2A0A5E, 0x66D9C2FF, W_, 0xFFD9C2FF, W_, "bubble"),
    "VLC": ("", 0x3D2A1E, 0x241812, 0x0F0906, 0x55FF7900, 0xFFFF8A2A, W_, W_, "cone"),
    "设置": ("SETTINGS", 0x48484A, 0x636366, 0x1C1C1E, 0x44FFFFFF, 0xFFE8E8EC, 0xFFAEAEB2, W_, "gear"),
    "文件管理": ("FILES", 0x243B8F, 0x5E7CE6, 0x101E4D, 0x66B9C9FF, 0xFFFFC94D, 0xFFFFE3A8, W_, "folder"),
}


def draw_glyph(d, gid, name, cx, cy, s, main, accent):
    """在 ImageDraw 上画标志，坐标约定与 TileArt.java 一致（s=半尺寸）。"""
    def P(x, y):
        return (cx + x * s, cy + y * s)

    def poly(pts, fill):
        d.polygon([P(x, y) for x, y in pts], fill=fill)

    def line(p1, p2, fill, width):
        d.line([P(*p1), P(*p2)], fill=fill, width=max(int(width * s), 1))
        r = width * s / 2
        for px, py in (P(*p1), P(*p2)):
            d.ellipse([px - r, py - r, px + r, py + r], fill=fill)

    def arc(box, a0, a1, fill, width):
        d.arc([cx + box[0] * s, cy + box[1] * s, cx + box[2] * s, cy + box[3] * s],
              a0, a1, fill=fill, width=max(int(width * s), 1))

    def rrect(box, rad, fill=None, outline=None, width=1):
        d.rounded_rectangle(
            [cx + box[0] * s, cy + box[1] * s, cx + box[2] * s, cy + box[3] * s],
            radius=rad * s, fill=fill, outline=outline,
            width=max(int(width * s), 1) if outline else 1)

    def circle(x, y, r, fill):
        px, py = P(x, y)
        d.ellipse([px - r * s, py - r * s, px + r * s, py + r * s], fill=fill)

    if gid == "ring_play":
        arc((-1, -1, 1, 1), -38, 280, main, 0.20)
        poly([(-0.30, -0.44), (-0.30, 0.44), (0.50, 0)], accent)
    elif gid == "squircle_play":
        rrect((-1, -1, 1, 1), 0.42, outline=main, width=0.17)
        poly([(-0.28, -0.42), (-0.28, 0.42), (0.48, 0)], main)
        circle(0.98, -0.98, 0.16, accent)
    elif gid == "swoosh_play":
        arc((-1.12, -1.12, 1.12, 1.12), 118, 370, main, 0.16)
        arc((-0.78, -0.78, 0.78, 0.78), -64, 86, accent, 0.16)
        poly([(-0.30, -0.46), (-0.30, 0.46), (0.52, 0)], main)
    elif gid == "tv_face":
        line((-0.55, -0.62), (-0.95, -1.22), main, 0.15)
        line((0.55, -0.62), (0.95, -1.22), main, 0.15)
        circle(-0.95, -1.22, 0.13, main)
        circle(0.95, -1.22, 0.13, main)
        rrect((-1.18, -0.62, 1.18, 0.95), 0.34, outline=main, width=0.17)
        circle(-0.42, -0.02, 0.14, main)
        circle(0.42, -0.02, 0.14, main)
        arc((-0.34, 0.02, 0.34, 0.62), 24, 156, main, 0.14)
    elif gid == "mango":
        pts = []
        # 芒果形：用参数曲线近似贝塞尔轮廓
        ctrl = [(0.22, -0.95), (0.82, -0.72), (0.88, 0.22), (0.44, 0.92),
                (-0.08, 1.30), (-0.72, 0.96), (-0.80, 0.05), (-0.72, -0.72),
                (-0.28, -1.08), (0.22, -0.95)]
        for i in range(len(ctrl) - 1):
            p0 = ctrl[max(i - 1, 0)]
            p1, p2 = ctrl[i], ctrl[i + 1]
            p3 = ctrl[min(i + 2, len(ctrl) - 1)]
            for t in np.linspace(0, 1, 14):
                x = 0.5 * ((2 * p1[0]) + (-p0[0] + p2[0]) * t
                           + (2 * p0[0] - 5 * p1[0] + 4 * p2[0] - p3[0]) * t ** 2
                           + (-p0[0] + 3 * p1[0] - 3 * p2[0] + p3[0]) * t ** 3)
                y = 0.5 * ((2 * p1[1]) + (-p0[1] + p2[1]) * t
                           + (2 * p0[1] - 5 * p1[1] + 4 * p2[1] - p3[1]) * t ** 2
                           + (-p0[1] + 3 * p1[1] - 3 * p2[1] + p3[1]) * t ** 3)
                pts.append(P(x, y))
        d.polygon(pts, fill=main)
        leaf = [(0.20, -0.94), (0.42, -1.42), (0.95, -1.44), (1.08, -1.40),
                (0.96, -0.98), (0.55, -0.82), (0.20, -0.94)]
        poly(leaf, accent)
    elif gid == "ribbon_n":
        bw, top, bot = 0.52, -1.08, 1.08
        poly([(-0.86, top), (-0.86 + bw, top), (-0.86 + bw, bot), (-0.86, bot)], accent)
        right = (main[0], main[1], main[2], int(main[3] * 0.78))
        poly([(0.86 - bw, top), (0.86, top), (0.86, bot), (0.86 - bw, bot)], right)
        poly([(-0.86, top), (-0.86 + bw, top), (0.86, bot), (0.86 - bw, bot)], main)
    elif gid == "tube":
        rrect((-1.22, -0.84, 1.22, 0.84), 0.44, fill=main)
        poly([(-0.30, -0.44), (-0.30, 0.44), (0.54, 0)], accent)
    elif gid == "castle_arc":
        arc((-1.30, -1.02, 1.30, 0.72), 196, 344, main, 0.13)
        # 星
        pts = []
        for i in range(10):
            a = -math.pi / 2 + i * math.pi / 5
            r = 0.22 if i % 2 == 0 else 0.10
            pts.append(P(1.06 + math.cos(a) * r, -0.86 + math.sin(a) * r))
        d.polygon(pts, fill=accent)
        base = 1.02
        poly([(-0.92, base), (-0.92, 0.28), (-0.70, -0.06), (-0.48, 0.28),
              (-0.34, 0.28), (-0.34, -0.30), (0, -0.78), (0.34, -0.30),
              (0.34, 0.28), (0.48, 0.28), (0.70, -0.06), (0.92, 0.28),
              (0.92, base)], main)
        d.pieslice([cx - 0.18 * s, cy + 0.34 * s, cx + 0.18 * s, cy + 0.70 * s],
                   180, 360, fill=(11, 37, 102, 255))
        d.rectangle([cx - 0.18 * s, cy + 0.52 * s, cx + 0.18 * s, cy + base * s],
                    fill=(11, 37, 102, 255))
    elif gid == "facet_play":
        poly([(-0.72, -0.98), (0.95, 0), (-0.72, 0)], main)
        poly([(-0.72, 0), (0.95, 0), (-0.72, 0.98)], accent)
    elif gid == "chevron":
        poly([(-0.78, -1.02), (0.28, -1.02), (1.02, 0), (0.28, 1.02),
              (-0.78, 1.02), (-0.04, 0)], main)
    elif gid == "diamond_k":
        pts = [P(0, -1.08), P(0.92, 0), P(0, 1.08), P(-0.92, 0), P(0, -1.08)]
        d.line(pts, fill=main, width=max(int(0.16 * s), 1), joint="curve")
        poly([(-0.34, -0.52), (-0.10, -0.52), (-0.10, -0.10), (0.30, -0.52),
              (0.54, -0.52), (0.08, 0.02), (0.56, 0.52), (0.28, 0.52),
              (-0.10, 0.12), (-0.10, 0.52), (-0.34, 0.52)], main)
    elif gid == "bag":
        arc((-0.42, -1.06, 0.42, -0.22), 180, 360, main, 0.16)
        poly([(-0.82, -0.52), (0.82, -0.52), (0.68, 0.98), (0.52, 1.10),
              (-0.52, 1.10), (-0.68, 0.98)], main)
        poly([(-0.24, -0.02), (-0.24, 0.62), (0.36, 0.30)], accent)
    elif gid == "sofa":
        rrect((-0.98, -0.72, 0.98, 0.30), 0.30, fill=main)
        rrect((-1.26, -0.18, -0.78, 0.72), 0.22, fill=main)
        rrect((0.78, -0.18, 1.26, 0.72), 0.22, fill=main)
        rrect((-0.80, 0.18, 0.80, 0.72), 0.18, fill=accent)
        d.rectangle([cx - 1.02 * s, cy + 0.80 * s, cx - 0.86 * s, cy + 1.02 * s], fill=main)
        d.rectangle([cx + 0.86 * s, cy + 0.80 * s, cx + 1.02 * s, cy + 1.02 * s], fill=main)
    elif gid == "smile_arrow":
        poly([(-0.42, -0.96), (-0.42, 0.18), (0.62, -0.39)], main)
        arc((-1.05, -0.30, 1.05, 1.30), 28, 152, accent, 0.17)
        poly([(1.28, 0.66), (0.80, 0.42), (0.92, 1.00)], accent)
    elif gid == "sound_circle":
        circle(0, 0, 1.02, main)
        for r, wd in ((0.68, 0.15), (0.50, 0.14), (0.33, 0.13)):
            arc((-r, -r + 0.34, r, r + 0.34), 205, 335, accent, wd)
    elif gid == "bubble":
        rrect((-0.92, -1.02, 0.92, 0.62), 0.18, fill=main)
        poly([(-0.52, 0.55), (-0.10, 0.55), (-0.52, 1.08)], main)
        rrect((-0.46, -0.62, -0.24, -0.02), 0.10, fill=accent)
        rrect((0.24, -0.62, 0.46, -0.02), 0.10, fill=accent)
    elif gid == "cone":
        poly([(-0.16, -1.10), (0.16, -1.10), (0.78, 0.78), (-0.78, 0.78)], main)
        poly([(-0.55, -0.28), (0.55, -0.28), (0.68, 0.14), (-0.68, 0.14)], accent)
        poly([(-0.34, -0.82), (0.34, -0.82), (0.42, -0.56), (-0.42, -0.56)], accent)
        rrect((-1.02, 0.78, 1.02, 1.04), 0.10, fill=main)
    elif gid == "gear":
        for i in range(8):
            a = math.pi / 4 * i + math.pi / 8
            line((math.cos(a) * 0.66, math.sin(a) * 0.66),
                 (math.cos(a) * 0.98, math.sin(a) * 0.98), main, 0.34)
        circle(0, 0, 0.72, main)
        circle(0, 0, 0.34, accent)
    elif gid == "folder":
        poly([(-1.08, -0.62), (-0.34, -0.62), (-0.14, -0.34), (1.08, -0.34),
              (1.08, 0.92), (0.92, 1.02), (-0.92, 1.02), (-1.08, 0.92)], accent)
        poly([(-1.14, -0.10), (1.02, -0.10), (0.88, 0.88), (0.72, 1.02),
              (-0.98, 1.02), (-1.14, 0.88)], main)


def render_tile(name, w=640, h=360):
    sub, c0, c1, c2, gl, glyph, accent, text, gid = BRANDS[name]
    SS = 2
    W, H = w * SS, h * SS
    img = diag_gradient(W, H, [(0, rgb(c0)), (0.52, rgb(c1)), (1, rgb(c2))])
    glow(img, W * 0.22, H * 0.08, W * 0.72, rgba(gl))
    glow(img, W * 1.02, H * 1.08, W * 0.78, (0, 0, 0, 71))
    # 水印与投影须画在独立图层上再 alpha 合成（PIL 直接 draw 不混合 alpha）
    wm = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    draw_glyph(ImageDraw.Draw(wm, "RGBA"), gid, name, W * 0.86, H * 0.30,
               62 * SS * 2.6 / 2, (255, 255, 255, 20), (255, 255, 255, 15))
    img.alpha_composite(wm)
    sh = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    draw_glyph(ImageDraw.Draw(sh, "RGBA"), gid, name, W / 2,
               H * 0.37 + 6 * SS, 62 * SS, (0, 0, 0, 64), (0, 0, 0, 64))
    img.alpha_composite(sh.filter(ImageFilter.GaussianBlur(3 * SS)))
    d = ImageDraw.Draw(img, "RGBA")
    draw_glyph(d, gid, name, W / 2, H * 0.37, 62 * SS, rgba(glyph), rgba(accent))
    # 字标
    f = font(54 * SS, bold=False)
    while d.textlength(name, font=f) > W * 0.78 and f.size > 30 * SS:
        f = font(f.size - 3 * SS)
    tc = rgba(text)
    if text == W_:
        d.text((W / 2, H * 0.785 + 3 * SS), name, font=f, anchor="ms",
               fill=(0, 0, 0, 102))
    d.text((W / 2, H * 0.785), name, font=f, anchor="ms", fill=tc)
    if sub:
        sf = font(21 * SS)
        spacing = 21 * SS * 0.42
        total = sum(d.textlength(ch, font=sf) + spacing for ch in sub) - spacing
        x = W / 2 - total / 2
        for ch in sub:
            d.text((x, H * 0.87), ch, font=sf, anchor="ls",
                   fill=(tc[0], tc[1], tc[2], 184))
            x += d.textlength(ch, font=sf) + spacing
    # 玻璃高光 + 底部暗角 + 内描边
    v_overlay(img, 0, H * 0.52, (255, 255, 255, 46), (255, 255, 255, 0))
    v_overlay(img, H * 0.62, H, (0, 0, 0, 0), (0, 0, 0, 56))
    d = ImageDraw.Draw(img, "RGBA")
    border = (255, 255, 255, 46) if text == W_ else (0, 0, 0, 26)
    d.rounded_rectangle([1, 1, W - 2, H - 2], radius=26 * SS, outline=border,
                        width=2 * SS)
    return img.resize((w, h), Image.LANCZOS)


# ---------------------------------------------------------------- 组合画面

def paste_tile(base, name, x, y, w, focused=False):
    h = int(w * 9 / 16)
    tile = render_tile(name, w * 2, h * 2).resize((w, h), Image.LANCZOS)
    mask = Image.new("L", (w, h), 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, w - 1, h - 1], radius=14,
                                           fill=255)
    if focused:
        shadow = Image.new("RGBA", (w + 60, h + 60), (0, 0, 0, 0))
        ImageDraw.Draw(shadow).rounded_rectangle(
            [30, 34, 30 + w, 34 + h], radius=16, fill=(0, 0, 0, 150))
        base.alpha_composite(shadow.filter(ImageFilter.GaussianBlur(14)),
                             (x - 30, y - 30))
    base.paste(tile, (x, y), mask)
    d = ImageDraw.Draw(base, "RGBA")
    if focused:
        d.rounded_rectangle([x - 2, y - 2, x + w + 1, y + h + 1], radius=16,
                            outline=(255, 255, 255, 255), width=4)
    else:
        d.rounded_rectangle([x, y, x + w - 1, y + h - 1], radius=14,
                            outline=(255, 255, 255, 51), width=1)
    return h


def cell_label(base, name, x, y, w, focused=False):
    d = ImageDraw.Draw(base, "RGBA")
    f = font(20, bold=focused)
    d.text((x + w / 2, y), name, font=f, anchor="ma",
           fill=(255, 255, 255, 255) if focused else (255, 255, 255, 204))


def make_home():
    W, H = 1600, 900
    img = wallpaper_aurora(W, H)
    d = ImageDraw.Draw(img, "RGBA")
    # 顶栏
    d.text((72, 44), "哔哩哔哩", font=font(44, bold=True), fill=(255, 255, 255, 255))
    d.text((74, 104), "tv.danmaku.bili", font=font(19), fill=(255, 255, 255, 179))
    d.text((W - 72, 40), "20:18", font=font(52, bold=True), anchor="ra",
           fill=(255, 255, 255, 255))
    d.text((W - 72, 106), "12月18日 星期五", font=font(19), anchor="ra",
           fill=(255, 255, 255, 179))
    cols, spacing, side = 6, 22, 72
    tile_w = (W - side * 2 - (cols - 1) * spacing) // cols
    tile_h = tile_w * 9 // 16
    # Dock 玻璃底板
    dock = ["爱奇艺", "腾讯视频", "哔哩哔哩", "芒果TV", "Netflix", "YouTube"]
    dock_y = 168
    dock_h = tile_h + 30 + 34
    glass = Image.new("RGBA", (W - side * 2 + 36, dock_h), (0, 0, 0, 0))
    gd = ImageDraw.Draw(glass, "RGBA")
    gd.rounded_rectangle([0, 0, glass.width - 1, dock_h - 1], radius=30,
                         fill=(255, 255, 255, 38), outline=(255, 255, 255, 64),
                         width=1)
    img.alpha_composite(glass, (side - 18, dock_y))
    for i, name in enumerate(dock):
        x = side + i * (tile_w + spacing)
        focused = name == "哔哩哔哩"
        if focused:
            fw = int(tile_w * 1.10)
            paste_tile(img, name, x - (fw - tile_w) // 2,
                       dock_y + 16 - int(tile_h * 0.05), fw, focused=True)
        else:
            paste_tile(img, name, x, dock_y + 16, tile_w)
        cell_label(img, name, x, dock_y + 16 + tile_h + 8, tile_w, focused)
    # 全部应用
    gy = dock_y + dock_h + 44
    d = ImageDraw.Draw(img, "RGBA")
    d.text((side, gy), "全部应用", font=font(25, bold=True),
           fill=(255, 255, 255, 230))
    rows = [["Disney+", "Emby", "Plex", "Kodi", "优酷", "Prime Video"],
            ["Spotify", "Twitch", "当贝市场", "沙发管家", "Apple TV", "VLC"]]
    for r, row in enumerate(rows):
        y = gy + 48 + r * (tile_h + 52)
        for i, name in enumerate(row):
            x = side + i * (tile_w + spacing)
            paste_tile(img, name, x, y, tile_w)
            cell_label(img, name, x, y + tile_h + 8, tile_w)
    img.convert("RGB").save(os.path.join(OUT, "home.jpg"), quality=88)
    print("home.jpg done")


def make_focus():
    W, H = 1600, 900
    img = wallpaper_aurora(W, H)
    d = ImageDraw.Draw(img, "RGBA")
    d.text((72, 52), "哔哩哔哩", font=font(48, bold=True), fill=(255, 255, 255, 255))
    d.text((W - 72, 48), "20:18", font=font(52, bold=True), anchor="ra",
           fill=(255, 255, 255, 255))
    names = ["腾讯视频", "哔哩哔哩", "芒果TV"]
    tile_w = 452
    tile_h = tile_w * 9 // 16
    total = tile_w * 3 + 44 * 2
    x0 = (W - total) // 2
    y = 300
    for i, name in enumerate(names):
        x = x0 + i * (tile_w + 44)
        if i == 1:
            fw = int(tile_w * 1.12)
            paste_tile(img, name, x - (fw - tile_w) // 2,
                       y - int(tile_h * 0.06), fw, focused=True)
        else:
            paste_tile(img, name, x, y, tile_w)
        cell_label(img, name, x, y + tile_h + 18, tile_w, i == 1)
    img.convert("RGB").save(os.path.join(OUT, "focus.jpg"), quality=88)
    print("focus.jpg done")


if __name__ == "__main__":
    os.makedirs(OUT, exist_ok=True)
    make_home()
    make_focus()
