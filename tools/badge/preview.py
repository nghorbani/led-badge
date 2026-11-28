"""LED-look GIF previews: round dots on black, timed roughly like the badge."""

from PIL import Image, ImageDraw

from badge.gfx import Canvas, H, hstack

DISPLAY_W = 44
P = 8  # pixels per LED in the preview
ANIM_FPS = [1.2, 1.3, 2.0, 2.4, 2.8, 4.5, 7.5, 15]  # from the lednamebadge mode help
SCROLL_PXS = [6, 8, 11, 15, 19, 25, 33, 45]  # estimate, not measured on this badge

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


def scroll_gif(strip, speed, path, rgb):
    padded = hstack([Canvas(DISPLAY_W), strip, Canvas(DISPLAY_W)])
    big = strip_image(padded, rgb)
    ms = max(20, round(1000 / SCROLL_PXS[speed - 1], -1))
    frames = [big.crop((x * P, 0, (x + DISPLAY_W) * P, H * P))
              for x in range(padded.w - DISPLAY_W + 1)]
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
