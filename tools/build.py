"""Build a set: bank bitmaps, budget check, the protocol buffer and LED-look GIF previews.

    uv run python build.py A          (or B, or all; --color blue etc.; --no-gifs for speed)
"""

import argparse
import html
from pathlib import Path

from badge import device, preview
from badge.scenes import MODE, SETS, slot_canvas

ROOT = Path(__file__).resolve().parent
OUT = ROOT / "out"


def check_and_report(name, slots):
    rows, total = [], 0
    set_dir = OUT / name
    set_dir.mkdir(parents=True, exist_ok=True)
    canvases = []
    for i, s in enumerate(slots, 1):
        c = slot_canvas(s)
        canvases.append(c)
        _, cols = device.encode(c)
        img = preview.Image.new("L", (c.w, 11))
        img.putdata([255 if c.px[y][x] else 0 for y in range(11) for x in range(c.w)])
        png = set_dir / f"slot{i}.png"
        img.save(png)
        if s.mode != "scroll":
            assert c.w % 48 == 0, f"slot {i}: frames must be 48 px wide"
            assert c.w // 48 <= device.MAX_FRAMES, f"slot {i}: more than {device.MAX_FRAMES} frames"
        total += cols
        rows.append((i, s.mode, s.speed, len(s.pieces), c.w, cols))

    print(f"\nSet {name}")
    print(f"{'slot':>4} {'mode':<8} {'speed':>5} {'pieces':>6} {'px':>6} {'bytecols':>8}")
    for r in rows:
        print(f"{r[0]:>4} {r[1]:<8} {r[2]:>5} {r[3]:>6} {r[4]:>6} {r[5]:>8}")
    print(f"total {total} of {device.MAX_BYTECOLS} byte-columns ({100 * total / device.MAX_BYTECOLS:.0f} %)")
    if total > device.MAX_BYTECOLS:
        raise SystemExit(f"Set {name} is {total - device.MAX_BYTECOLS} byte-columns over the limit")
    buf, _ = device.build_buffer(canvases, [MODE[s.mode] for s in slots], [s.speed for s in slots], 50)
    (set_dir / "badge.bin").write_bytes(buf)
    print(f"protocol buffer {len(buf)} bytes (limit {device.MAX_BYTES})")
    return canvases


def make_gifs(name, slots, canvases, rgb, cards):
    pdir = OUT / "previews"
    pdir.mkdir(parents=True, exist_ok=True)
    for i, (s, c) in enumerate(zip(slots, canvases, strict=True), 1):
        slot_gif = f"{name}-slot{i}.gif"
        if s.mode == "scroll":
            preview.scroll_gif(c, s.speed, pdir / slot_gif, rgb)
        elif s.mode == "anim":
            preview.frames_gif([f for p in s.pieces for f in p.frames], s.speed, pdir / slot_gif, rgb)
        else:
            preview.reveal_gif(s.pieces[0].frames[0], pdir / slot_gif, rgb)
        cards.append((f"Set {name}, slot {i}: {s.mode}, speed {s.speed}", slot_gif, True))
        if len(s.pieces) == 1:
            continue
        for p in s.pieces:
            gif = f"{name}-{p.pid}.gif"
            if p.strip is not None:
                preview.scroll_gif(p.strip, s.speed, pdir / gif, rgb)
            else:
                preview.frames_gif(p.frames, s.speed, pdir / gif, rgb)
            cards.append((p.title, gif, False))


def write_index(cards):
    items = "\n".join(
        f'<figure class="{"slot" if is_slot else "piece"}"><img src="{gif}" alt=""><figcaption>'
        f"{html.escape(title)}</figcaption></figure>"
        for title, gif, is_slot in cards
    )
    (OUT / "previews" / "index.html").write_text(
        "<!doctype html><meta charset='utf-8'><title>LED badge previews</title><style>"
        "body{background:#111;color:#ddd;font:14px system-ui;margin:16px}"
        "figure{display:inline-block;margin:10px;vertical-align:top}"
        "img{width:352px;image-rendering:pixelated;border:1px solid #333}"
        "figure.slot figcaption{color:#fc6;font-weight:600}"
        "</style><h1>LED badge previews</h1>"
        "<p>Slot GIFs (yellow) are what each memory bank plays; the others are the single pieces. "
        "Scroll speed is an estimate.</p>" + items,
        encoding="utf-8",
    )


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("set", choices=["A", "B", "all"])
    ap.add_argument("--color", default="red", choices=sorted(preview.COLORS))
    ap.add_argument("--no-gifs", action="store_true")
    args = ap.parse_args()
    names = ["A", "B"] if args.set == "all" else [args.set]
    cards = []
    for n in names:
        slots = SETS[n]()
        canvases = check_and_report(n, slots)
        if not args.no_gifs:
            make_gifs(n, slots, canvases, preview.COLORS[args.color], cards)
    if cards:
        write_index(cards)
        print(f"previews: {OUT / 'previews' / 'index.html'}")


if __name__ == "__main__":
    main()
