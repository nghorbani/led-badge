"""LED-look GIF previews: round dots on black, timed roughly like the badge."""

from PIL import Image, ImageDraw

from badge.gfx import EMOJI_ART, SPR, Canvas, H, big_glyphs, hstack, sprite

DISPLAY_W = 44
P = 8  # pixels per LED in the preview
SHEET_W = 120  # LED columns per contact-sheet line
ANIM_FPS = [1.2, 1.3, 2.0, 2.4, 2.8, 4.5, 7.5, 15]  # from the lednamebadge mode help
# Timed on the badge at speeds 1, 3, 5, 7 and roughly 8; 2, 4 and 6 interpolated (README).
SCROLL_PXS = [5.2, 7.5, 10.6, 14.3, 19.3, 29.7, 45.7, 95]

COLORS = {
    "red": (255, 45, 25),
    "blue": (40, 120, 255),
    "white": (235, 235, 255),
    "green": (40, 255, 90),
    "pink": (255, 70, 190),
    "orange": (255, 140, 20),
}


def _palette(rgb):
    r, g, b = rgb
    pal = [8, 6, 6, r // 7, g // 7, b // 7, r, g, b, r // 2, g // 2, b // 2]
    return pal + [0] * (768 - len(pal))


def _tiles(rgb):
    off = Image.new("P", (P, P), 0)
    ImageDraw.Draw(off).ellipse((1, 1, P - 2, P - 2), fill=1)
    on = Image.new("P", (P, P), 0)
    d = ImageDraw.Draw(on)
    d.ellipse((0, 0, P - 1, P - 1), fill=3)
    d.ellipse((1, 1, P - 2, P - 2), fill=2)
    for t in (off, on):
        t.putpalette(_palette(rgb))
    return off, on


def strip_image(canvas, rgb):
    off, on = _tiles(rgb)
    img = Image.new("P", (canvas.w * P, H * P), 0)
    img.putpalette(_palette(rgb))
    for y in range(H):
        for x in range(canvas.w):
            img.paste(on if canvas.px[y][x] else off, (x * P, y * P))
    return img


def _save(frames, durations, path):
    frames[0].save(path, save_all=True, append_images=frames[1:], duration=durations, loop=0,
                   optimize=False, disposal=1)


def scroll_timing(speed):
    """(columns per GIF frame, ms per frame) for a scroll speed. A GIF frame lasts at least
    20 ms, so faster speeds move several columns per frame to keep their rate."""
    rate = SCROLL_PXS[speed - 1]
    step = max(1, round(rate * 20 / 1000))
    return step, max(20, round(1000 * step / rate, -1))


def scroll_gif(strip, speed, path, rgb):
    padded = hstack([Canvas(DISPLAY_W), strip, Canvas(DISPLAY_W)])
    big = strip_image(padded, rgb)
    step, ms = scroll_timing(speed)
    frames = [big.crop((x * P, 0, (x + DISPLAY_W) * P, H * P))
              for x in range(0, padded.w - DISPLAY_W + 1, step)]
    _save(frames, [ms] * len(frames), path)


def frames_gif(frames40, speed, path, rgb):
    """Animation frames (40 wide) shown inside a 44-wide display, 2 blank columns each side."""
    ms = round(1000 / ANIM_FPS[speed - 1], -1)
    imgs = []
    for f in frames40:
        d = Canvas(DISPLAY_W).paste(f, 2)
        imgs.append(strip_image(d, rgb))
    _save(imgs, [ms] * len(imgs), path)


def reveal_gif(frame40, path, rgb):
    """Rough stand-in for the laser/curtain/drop effects: columns appear, then the text holds."""
    full = Canvas(DISPLAY_W).paste(frame40, 2)
    imgs, durs = [], []
    for k in range(0, DISPLAY_W + 1, 4):
        part = Canvas(DISPLAY_W)
        for y in range(H):
            part.px[y][:k] = full.px[y][:k]
        imgs.append(strip_image(part, rgb))
        durs.append(60)
    imgs.append(strip_image(full, rgb))
    durs.append(2500)
    _save(imgs, durs, path)


def _sheet_lines(parts, gap):
    """Pack canvases into lines of at most SHEET_W columns, `gap` blank columns apart."""
    lines, line, w = [], [], 0
    for part in parts:
        if line and w + gap + part.w > SHEET_W:
            lines.append(line)
            line, w = [], 0
        line.append(part)
        w += part.w + (gap if len(line) > 1 else 0)
    if line:
        lines.append(line)
    out = []
    for line in lines:
        c = Canvas(SHEET_W)
        x = 0
        for part in line:
            c.paste(part, x)
            x += part.w + gap
        out.append(c)
    return out


def contact_sheet(rgb=COLORS["red"]):
    """Every glyph, then every sprite and emoji art, as LEDs: (image, items in sheet order)."""
    glyphs = big_glyphs()
    chars = sorted(glyphs)
    names = list(SPR) + list(EMOJI_ART)
    art = {**SPR, **EMOJI_ART}
    glyph_parts = [sprite(glyphs[ch][1], y=glyphs[ch][0]) for ch in chars]
    sprite_parts = [sprite(art[name]) for name in names]
    lines = _sheet_lines(glyph_parts, 2) + [Canvas(SHEET_W)] + _sheet_lines(sprite_parts, 4)
    img = Image.new("P", (SHEET_W * P, len(lines) * H * P), 0)
    img.putpalette(_palette(rgb))
    for i, line in enumerate(lines):
        img.paste(strip_image(line, rgb), (0, i * H * P))
    return img, chars + names


if __name__ == "__main__":
    import sys

    if len(sys.argv) != 2:
        sys.exit("usage: python -m badge.preview OUT.png  (writes the contact sheet)")
    contact_sheet()[0].save(sys.argv[1])
