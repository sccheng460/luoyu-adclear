#!/usr/bin/env python3
"""落念ad 图标生成：浅薄荷底 + 白色盾牌 + AD 斜杠 + 粉爱心/小叶子。
程序化绘制（1024 超采样后缩放），输出全部 mipmap 密度 + 512 预览图。
用法: python3 tools/make_icon.py [repo_root] [preview_path]
"""
import math
import os
import sys

from PIL import Image, ImageDraw, ImageFont

S = 1024  # 超采样画布
MINT_TOP = (223, 245, 234)      # #DFF5EA
MINT_BOTTOM = (169, 230, 201)   # #A9E6C9
TEAL = (13, 148, 136)           # #0D9488
TEAL_DARK = (15, 118, 110)      # #0F766E
PINK = (244, 114, 182)          # #F472B6
PINK_DARK = (236, 72, 153)      # #EC4899
LEAF = (52, 199, 123)           # #34C77B
WHITE = (255, 255, 255)
FONT = "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf"


def shield_points(cx, cy, w, h):
    """盾牌轮廓点：上沿微弧、两侧收至底部尖角。"""
    pts = []
    # 顶部左 -> 顶部中（微凸）-> 顶部右
    for i in range(21):
        t = i / 20
        x = cx - w / 2 + w * t
        y = cy - h / 2 + h * 0.045 * (1 - (2 * t - 1) ** 2) * -1 + h * 0.02
        pts.append((x, y))
    # 右侧向下收至底尖（二次贝塞尔近似）
    p0 = (cx + w / 2, cy - h / 2 + h * 0.02)
    p1 = (cx + w / 2, cy + h * 0.18)
    p2 = (cx, cy + h / 2)
    for i in range(1, 31):
        t = i / 30
        x = (1 - t) ** 2 * p0[0] + 2 * (1 - t) * t * p1[0] + t ** 2 * p2[0]
        y = (1 - t) ** 2 * p0[1] + 2 * (1 - t) * t * p1[1] + t ** 2 * p2[1]
        pts.append((x, y))
    # 左侧镜像回顶部
    p0 = (cx, cy + h / 2)
    p1 = (cx - w / 2, cy + h * 0.18)
    p2 = (cx - w / 2, cy - h / 2 + h * 0.02)
    for i in range(1, 31):
        t = i / 30
        x = (1 - t) ** 2 * p0[0] + 2 * (1 - t) * t * p1[0] + t ** 2 * p2[0]
        y = (1 - t) ** 2 * p0[1] + 2 * (1 - t) * t * p1[1] + t ** 2 * p2[1]
        pts.append((x, y))
    return pts


def heart_points(cx, cy, size):
    pts = []
    for i in range(60):
        t = 2 * math.pi * i / 60
        x = 16 * math.sin(t) ** 3
        y = (13 * math.cos(t) - 5 * math.cos(2 * t)
             - 2 * math.cos(3 * t) - math.cos(4 * t))
        pts.append((cx + x * size / 32, cy - y * size / 32))
    return pts


def leaf(draw, cx, cy, length, angle_deg, color):
    """一片小叶子：两段弧围成的叶形 + 叶脉。"""
    a = math.radians(angle_deg)
    tip = (cx + length * math.cos(a), cy + length * math.sin(a))
    base = (cx - length * 0.55 * math.cos(a), cy - length * 0.55 * math.sin(a))
    width = length * 0.42
    perp = a + math.pi / 2
    pts = []
    for i in range(21):
        t = i / 20
        x = base[0] + (tip[0] - base[0]) * t
        y = base[1] + (tip[1] - base[1]) * t
        off = width * math.sin(math.pi * t)
        pts.append((x + off * math.cos(perp), y + off * math.sin(perp)))
    for i in range(20, -1, -1):
        t = i / 20
        x = base[0] + (tip[0] - base[0]) * t
        y = base[1] + (tip[1] - base[1]) * t
        off = width * 0.55 * math.sin(math.pi * t)
        pts.append((x - off * math.cos(perp), y - off * math.sin(perp)))
    draw.polygon(pts, fill=color + (255,))
    draw.line([base, tip], fill=WHITE + (200,), width=max(3, int(length * 0.05)))


def draw_foreground(scale=1.0):
    """透明底前景：盾牌居中，scale 控制图形占画布比例。"""
    img = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    cx, cy = S / 2, S * 0.52
    w, h = S * 0.56 * scale, S * 0.64 * scale

    # 盾牌投影
    shadow = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    sd = ImageDraw.Draw(shadow)
    sd.polygon(shield_points(cx, cy + S * 0.018, w, h), fill=(15, 118, 110, 70))
    img.alpha_composite(shadow)
    d = ImageDraw.Draw(img)

    # 盾牌本体：白底 + 青色描边，内圈浅薄荷
    d.polygon(shield_points(cx, cy, w, h), fill=WHITE + (255,))
    d.line(shield_points(cx, cy, w, h) + [shield_points(cx, cy, w, h)[0]],
           fill=TEAL + (255,), width=int(S * 0.022 * scale), joint="curve")
    d.polygon(shield_points(cx, cy, w * 0.84, h * 0.86), fill=(236, 253, 245, 255))

    # AD 字样
    font = ImageFont.truetype(FONT, int(S * 0.235 * scale))
    d.text((cx, cy - S * 0.045 * scale), "AD", font=font,
           fill=TEAL_DARK + (255,), anchor="mm")

    # 粉色斜杠（左下 -> 右上，穿过 AD）
    slash_w = int(S * 0.045 * scale)
    x0, y0 = cx - w * 0.36, cy + h * 0.20
    x1, y1 = cx + w * 0.36, cy - h * 0.30
    d.line([(x0, y0), (x1, y1)], fill=PINK_DARK + (255,), width=slash_w)
    for (x, y) in [(x0, y0), (x1, y1)]:
        r = slash_w / 2
        d.ellipse([x - r, y - r, x + r, y + r], fill=PINK_DARK + (255,))

    # 粉爱心：盾牌右上外侧
    hx, hy = cx + w * 0.52, cy - h * 0.42
    d.polygon(heart_points(hx, hy, S * 0.17 * scale), fill=PINK + (255,))
    # 小叶子：盾牌左上外侧
    leaf(d, cx - w * 0.54, cy - h * 0.40, S * 0.13 * scale, -38, LEAF)
    return img


def mint_background():
    img = Image.new("RGBA", (S, S))
    px = img.load()
    for y in range(S):
        t = y / (S - 1)
        c = tuple(int(MINT_TOP[i] + (MINT_BOTTOM[i] - MINT_TOP[i]) * t)
                  for i in range(3)) + (255,)
        for x in range(S):
            px[x, y] = c
    return img


def rounded_mask(radius_ratio=0.22):
    mask = Image.new("L", (S, S), 0)
    d = ImageDraw.Draw(mask)
    d.rounded_rectangle([0, 0, S - 1, S - 1], radius=int(S * radius_ratio), fill=255)
    return mask


def circle_mask():
    mask = Image.new("L", (S, S), 0)
    d = ImageDraw.Draw(mask)
    d.ellipse([0, 0, S - 1, S - 1], fill=255)
    return mask


def compose(mask):
    img = mint_background()
    img.alpha_composite(draw_foreground(scale=1.0))
    out = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    out.paste(img, (0, 0), mask)
    return out


def save(img, path, size):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    img.resize((size, size), Image.LANCZOS).save(path)
    print("wrote", path, size)


def main():
    repo = sys.argv[1] if len(sys.argv) > 1 else os.path.dirname(
        os.path.dirname(os.path.abspath(__file__)))
    square = compose(rounded_mask())
    round_ = compose(circle_mask())
    # 自适应图标前景：图形收进安全区（约中心 66%），透明底
    fg = draw_foreground(scale=0.78)

    densities = [("ldpi", 36, 81), ("mdpi", 48, 108), ("hdpi", 72, 162),
                 ("xhdpi", 96, 216), ("xxhdpi", 144, 324), ("xxxhdpi", 192, 432)]
    for name, icon, fgsize in densities:
        base = os.path.join(repo, "res", "mipmap-" + name)
        save(square, os.path.join(base, "ic_launcher.png"), icon)
        save(round_, os.path.join(base, "ic_launcher_round.png"), icon)
        save(fg, os.path.join(base, "ic_launcher_fg.png"), fgsize)

    if len(sys.argv) > 2:
        save(square, sys.argv[2], 512)


if __name__ == "__main__":
    main()
