import os, struct, zlib

# Generate clean 48x48 RGBA PNG icon (dark background, orange Sony Alpha frame, crisp white "HD")
W, H = 48, 48
pixels = [[(16, 18, 22, 255) for _ in range(W)] for _ in range(H)]

# Rounded-ish orange border
ORANGE = (230, 126, 0, 255)
WHITE = (242, 244, 248, 255)
for y in range(2, H - 2):
    for x in range(2, W - 2):
        if x in (2, 3, W - 4, W - 3) or y in (2, 3, H - 4, H - 3):
            if not ((x < 5 or x >= W - 5) and (y < 5 or y >= H - 5)):
                pixels[y][x] = ORANGE

# Crisp pixel-art "HD" centered (5x7 glyphs scaled 2x -> 10x14 each)
glyph_H = [
    "10001",
    "10001",
    "10001",
    "11111",
    "10001",
    "10001",
    "10001",
]
glyph_D = [
    "11110",
    "10001",
    "10001",
    "10001",
    "10001",
    "10001",
    "11110",
]
def draw_glyph(g, ox, oy, scale=2, color=WHITE):
    for r, row in enumerate(g):
        for c, ch in enumerate(row):
            if ch == '1':
                for dy in range(scale):
                    for dx in range(scale):
                        pixels[oy + r * scale + dy][ox + c * scale + dx] = color

draw_glyph(glyph_H, 10, 17, scale=2, color=WHITE)
draw_glyph(glyph_D, 25, 17, scale=2, color=ORANGE)

def png_chunk(ctype, data):
    return struct.pack(">I", len(data)) + ctype + data + struct.pack(">I", zlib.crc32(ctype + data) & 0xFFFFFFFF)

raw = bytearray()
for y in range(H):
    raw.append(0)
    for x in range(W):
        raw.extend(pixels[y][x])

png = bytearray(b"\x89PNG\r\n\x1a\n")
png.extend(png_chunk(b"IHDR", struct.pack(">IIBBBBB", W, H, 8, 6, 0, 0, 0)))
png.extend(png_chunk(b"IDAT", zlib.compress(bytes(raw), 9)))
png.extend(png_chunk(b"IEND", b""))

out_path = r"d:\LLM\a5100_re\apk\res\drawable-mdpi\ic_launcher.png"
os.makedirs(os.path.dirname(out_path), exist_ok=True)
open(out_path, "wb").write(png)
print(f"Wrote {out_path} ({len(png)} bytes)")
