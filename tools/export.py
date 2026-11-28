"""Export the app's assets from the Python sources: font, sprites, emoji map, presets, header vectors.

    uv run python export.py           write the files
    uv run python export.py --check   exit 1 if a committed file differs from a fresh export

The app reads the JSON from core/src/main/resources/badge; the header vectors in fixtures/ hold this
header for every mode, speed, brightness, blink and border case, for the app's header test to come.
"""

import argparse
import json
import sys
from datetime import datetime
from pathlib import Path

from badge import device, gfx
from badge.scenes import GAGS, MODE, SETS, slot_canvas, to_wire

TOOLS = Path(__file__).resolve().parent
REPO = TOOLS.parent
RES = "core/src/main/resources/badge"
FONT = f"{RES}/font5x9.json"
SPRITES = f"{RES}/sprites.json"
EMOJI = f"{RES}/emoji.json"
HEADER_VECTORS = "fixtures/header_vectors.json"
PRESETS = {"A": "Party A", "B": "Party B"}
PRESET_BRIGHTNESS = 50
VECTOR_WHEN = datetime(2026, 11, 27, 16, 31, 46)

# Phone emoji drawn with a sprite or with the emoji art in gfx.py. Keys carry no variation
# selector (U+FE0F); the app drops selectors and skin tones before the lookup.
EMOJI_TO_SPRITE = {
    "🍺": "mug", "🍻": "mug", "🥨": "pretzel", "👀": "eyes", "🌙": "moon", "🔋": "battery",
    "⚠": "warning", "❤": "heart", "♥": "heart", "🙂": "smiley", "😊": "smiley", "😵": "deadface",
    "🥱": "yawn", "🎵": "note", "🎶": "note", "🎮": "gamepad", "🐌": "snail", "🦆": "duck",
    "🐱": "cat", "🐈": "cat", "😴": "sleepy", "🐭": "mouse", "🐁": "mouse", "👻": "ghost",
    "🛸": "ufo", "🪩": "disco", "💃": "dance_up", "🕺": "dance_up", "🏃": "runner",
    "😀": "smiley", "😃": "smiley", "☺": "smiley", "😂": "laugh", "🤣": "laugh", "😆": "laugh",
    "😄": "laugh", "😁": "laugh", "😍": "heart_eyes", "🥰": "heart_eyes", "😎": "cool",
    "🤪": "crazy", "😜": "crazy", "😝": "crazy", "👽": "alien", "👾": "alien", "🥂": "cheers",
    "🎉": "party", "🎊": "party", "🥳": "party", "💔": "broken_heart", "🔥": "fire", "⭐": "star",
    "🌟": "star", "✨": "sparkles", "👍": "thumbs_up", "👋": "wave", "✋": "wave", "🖐": "wave",
    "💀": "skull", "☠": "skull", "☀": "sun", "🌞": "sun", "💕": "heart", "💖": "heart",
    "💗": "heart", "🧡": "heart", "💛": "heart", "💚": "heart", "💙": "heart", "💜": "heart",
}


def preset_path(name):
    return f"{RES}/presets/{name}.json"


def parse_when(text):
    return datetime.fromisoformat(text)


def dump(obj):
    return (json.dumps(obj, ensure_ascii=False, indent=1) + "\n").encode("utf-8")


def canvas_rows(canvas):
    return ["".join("#" if canvas.px[y][x] else "." for x in range(canvas.w)) for y in range(gfx.H)]


def font_json():
    glyphs = {ch: {"top": top, "rows": rows} for ch, (top, rows) in sorted(gfx.big_glyphs().items())}
    return {"version": 1, "spacing": 1, "glyphs": glyphs}


def sprites_json():
    art = {**gfx.SPR, **gfx.EMOJI_ART}
    sprites = {name: {"rows": canvas_rows(gfx.sprite(rows))} for name, rows in art.items()}
    clash = (gfx.SPR.keys() & gfx.EMOJI_ART.keys()) | (sprites.keys() & GAGS.keys())
    if clash:
        raise ValueError(f"sprite names clash: {sorted(clash)}")
    sprites.update({name: {"rows": canvas_rows(build().strip)} for name, build in GAGS.items()})
    return {"version": 1, "sprites": dict(sorted(sprites.items()))}


def emoji_json():
    unknown = set(EMOJI_TO_SPRITE.values()) - set(gfx.SPR) - set(gfx.EMOJI_ART)
    if unknown:
        raise ValueError(f"emoji map names unknown sprites: {sorted(unknown)}")
    return {"version": 1, "emoji": dict(sorted(EMOJI_TO_SPRITE.items()))}


def bank_json(slot):
    if slot.mode == "anim":
        frames = [{"rows": canvas_rows(to_wire(f))} for p in slot.pieces for f in p.frames]
        return {"mode": MODE[slot.mode], "speed": slot.speed, "blink": False, "border": False,
                "messages": [], "frames": frames}
    messages = [p.message for p in slot.pieces]
    if None in messages:
        raise ValueError(f"a {slot.mode} piece has no message text")
    return {"mode": MODE[slot.mode], "speed": slot.speed, "blink": False, "border": False,
            "messages": messages, "frames": []}


def preset_json(name):
    return {"version": 1, "name": PRESETS[name], "brightness": PRESET_BRIGHTNESS,
            "banks": [bank_json(s) for s in SETS[name]()]}


def vector(name, lengths, modes, speeds, blink, border, brightness, when=VECTOR_WHEN):
    head = device.header(lengths, modes, speeds, blink, border, brightness, when)
    return {"name": name, "lengths": lengths, "modes": modes, "speeds": speeds, "blink": blink,
            "border": border, "brightness": brightness, "when": when.isoformat(), "hex": head.hex()}


def golden_when(name):
    y, mo, d, h, mi, s = (REPO / "fixtures" / "golden" / name / "badge.bin").read_bytes()[38:44]
    return datetime(2000 + y, mo, d, h, mi, s)


def header_vectors_json():
    lengths = [10 * (i + 1) for i in range(8)]
    off, on = [False] * 8, [True] * 8
    vectors = [vector(f"mode{m}-speed{s}", lengths, [m] * 8, [s] * 8, off, off, 100)
               for m in range(9) for s in (1, 8)]
    vectors += [vector(f"brightness-{p}", lengths, [0] * 8, [4] * 8, off, off, p) for p in (100, 75, 50, 25)]
    vectors += [
        vector("blink-border", lengths, [4] * 8, [1] * 8,
               [True, False, True, False, False, False, False, True],
               [False, True, True, False, False, False, True, False], 100),
        vector("blink-border-all", lengths, [4] * 8, [1] * 8, on, on, 100),
        vector("empty-banks", [5, 0, 0, 0, 0, 0, 0, 0], [0] * 8, [1] * 8, off, off, 100),
        vector("mixed", [738, 1, 2, 3, 0, 255, 256, 65535], list(range(8)), list(range(1, 9)), off, off, 75,
               datetime(2099, 12, 31, 23, 59, 59)),
    ]
    for name in PRESETS:
        slots = SETS[name]()
        vectors.append(vector(f"golden-{name}", [device.encode(slot_canvas(s))[1] for s in slots],
                              [MODE[s.mode] for s in slots], [s.speed for s in slots], off, off, 50,
                              golden_when(name)))
    return {"version": 1, "vectors": vectors}


def generate():
    """Every exported file as {path relative to the repo: bytes}."""
    files = {FONT: dump(font_json()), SPRITES: dump(sprites_json()), EMOJI: dump(emoji_json()),
             HEADER_VECTORS: dump(header_vectors_json())}
    files.update({preset_path(n): dump(preset_json(n)) for n in PRESETS})
    return files


def main():
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument("--check", action="store_true", help="only report stale files")
    args = ap.parse_args()
    stale = []
    for path, data in generate().items():
        target = REPO / path
        if target.is_file() and target.read_bytes() == data:
            continue
        stale.append(path)
        if not args.check:
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_bytes(data)
    if args.check and stale:
        sys.exit("stale: " + ", ".join(stale) + "\nrun: uv run python export.py")
    print(("stale: " if args.check else "written: ") + (", ".join(stale) or "none"))


if __name__ == "__main__":
    main()
