#!/usr/bin/env python3
"""Generates simple launcher icons (rounded square + video camera glyph) as PNGs.
No external deps: raw PNG encoding via zlib. Run once; output is checked in under res/."""
import os
import struct
import zlib

DENSITIES = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
ROOT = os.path.join(os.path.dirname(__file__), "..", "res")

BG = (33, 150, 243, 255)      # blue
FG = (255, 255, 255, 255)     # white glyph


def draw(size):
    px = [[BG for _ in range(size)] for _ in range(size)]
    r = size * 0.18  # corner radius
    cx0, cy0 = r, r
    for y in range(size):
        for x in range(size):
            # rounded-rect mask: outside if in corner area and beyond radius
            inx = min(max(x, cx0), size - 1 - cx0)
            iny = min(max(y, cy0), size - 1 - cy0)
            if (x - inx) ** 2 + (y - iny) ** 2 > r * r:
                px[y][x] = (0, 0, 0, 0)
    # video camera glyph: body rect + lens triangle, centered
    bw, bh = int(size * 0.52), int(size * 0.36)
    x0, y0 = int(size * 0.16), int(size * 0.32)
    for y in range(y0, y0 + bh):
        for x in range(x0, x0 + bw):
            px[y][x] = FG
    tx0 = x0 + bw
    ty0, ty1 = y0, y0 + bh
    tmid = (ty0 + ty1) // 2
    th = int(size * 0.30)
    for y in range(tmid - th // 2, tmid + th // 2):
        half = int((y - (tmid - th // 2)) / max(1, th - 1) * (size * 0.14)) if y >= tmid else int((tmid + th // 2 - y) / max(1, th - 1) * (size * 0.14))
        for x in range(tx0, tx0 + half + 1):
            px[y][x] = FG
    # inner cutout to make the body look like a camera (small dark dot as lens ring)
    lx, ly = x0 + int(bw * 0.22), y0 + int(bh * 0.5)
    lr = max(2, int(size * 0.05))
    for y in range(ly - lr, ly + lr):
        for x in range(lx - lr, lx + lr):
            if 0 <= x < size and 0 <= y < size and (x - lx) ** 2 + (y - ly) ** 2 <= lr * lr:
                px[y][x] = BG
    return px


def write_png(path, px, size):
    raw = b"".join(b"\x00" + b"".join(struct.pack("4B", *p) for p in row) for row in px)

    def chunk(tag, data):
        c = struct.pack(">I", len(data)) + tag + data
        return c + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)

    png = b"\x89PNG\r\n\x1a\n"
    png += chunk(b"IHDR", struct.pack(">IIBBBBB", size, size, 8, 6, 0, 0, 0))
    png += chunk(b"IDAT", zlib.compress(raw, 9))
    png += chunk(b"IEND", b"")
    with open(path, "wb") as f:
        f.write(png)


def main():
    for density, size in DENSITIES.items():
        d = os.path.abspath(os.path.join(ROOT, "mipmap-" + density))
        os.makedirs(d, exist_ok=True)
        p = os.path.join(d, "ic_launcher.png")
        write_png(p, draw(size), size)
        print("wrote", p)


if __name__ == "__main__":
    main()
