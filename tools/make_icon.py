# -*- coding: utf-8 -*-
"""Generate a 256x256 Windows .ico for EasyCase (teal rounded square + white record + cross)."""
import struct
import zlib
from pathlib import Path

SIZE = 256


def rounded_rect_inside(x, y, x0, y0, x1, y1, r):
    if x < x0 or x >= x1 or y < y0 or y >= y1:
        return False
    cx = min(max(x, x0 + r), x1 - r - 1)
    cy = min(max(y, y0 + r), y1 - r - 1)
    return (x - cx) ** 2 + (y - cy) ** 2 <= r * r


def pixel(x, y):
    # transparent outside the rounded app tile
    if not rounded_rect_inside(x, y, 8, 8, 248, 248, 52):
        return (0, 0, 0, 0)
    # subtle diagonal gradient teal
    t = (x + y) / 512.0
    bg = (int(15 + 8 * t), int(118 + 30 * t), int(110 + 35 * t), 255)
    # document body
    if rounded_rect_inside(x, y, 66, 46, 190, 214, 16):
        # darker page header strip
        if y < 84:
            return (204, 251, 241, 255)
        # cross
        if 112 <= x <= 144 and 96 <= y <= 180:
            return (15, 118, 110, 255)
        if 88 <= x <= 168 and 122 <= y <= 154:
            return (15, 118, 110, 255)
        # text lines
        if 86 <= x <= 170 and y in range(176, 184):
            return (15, 118, 110, 255)
        if 86 <= x <= 140 and y in range(190, 198):
            return (15, 118, 110, 255)
        return (255, 255, 255, 255)
    return bg


def main():
    raw = bytearray()
    for y in range(SIZE):
        raw.append(0)
        for x in range(SIZE):
            raw.extend(pixel(x, y))

    def chunk(tag, data):
        return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)

    png = b"\x89PNG\r\n\x1a\n"
    png += chunk(b"IHDR", struct.pack(">IIBBBBB", SIZE, SIZE, 8, 6, 0, 0, 0))
    png += chunk(b"IDAT", zlib.compress(bytes(raw), 9))
    png += chunk(b"IEND", b"")

    ico = struct.pack("<HHH", 0, 1, 1)
    ico += struct.pack("<BBBBHHII", 0, 0, 0, 0, 1, 32, len(png), 22)
    ico += png

    out = Path(__file__).resolve().parent.parent / "windows" / "EasyCase" / "Assets" / "app-icon.ico"
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_bytes(ico)
    png_out = out.with_suffix(".png")
    png_out.write_bytes(png)
    print(f"wrote {out} ({len(ico)} bytes) and {png_out}")


if __name__ == "__main__":
    main()
