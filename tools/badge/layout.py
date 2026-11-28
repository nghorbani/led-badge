"""Reference layout of a bank from the exported assets: the rules the app's Kotlin core follows.

A message is text plus `:name:` shortcodes for sprites. Items (glyphs and sprites) sit 1 px apart;
the space glyph is 3 px wide, so "WORD :mug:" leaves 5 blank columns before the sprite. Sprites
are 11-row bitmaps; a glyph is drawn from its `top` row. A shortcode is `:[a-z0-9_]{1,32}:` and
counts only when it names a known sprite; anything else stays literal text ("TIME: 10:30").
"""

import re

from badge.gfx import Canvas, gap, hstack

SHORTCODE = re.compile(r":([a-z0-9_]{1,32}):")
SCROLL_MODES = {0, 1, 2, 3}
ANIMATION = 5
FRAME_W = 48  # animation frame width on the wire (44 visible); still-type banks are one frame
SCROLL_GAP = 18  # blank columns between two messages of a scroll bank


def tokens(message, sprite_names):
    """Split a message into ("glyph", char) and ("sprite", name) items."""
    out, i = [], 0
    while i < len(message):
        m = SHORTCODE.match(message, i)
        if m and m.group(1) in sprite_names:
            out.append(("sprite", m.group(1)))
            i = m.end()
        else:
            out.append(("glyph", message[i]))
            i += 1
    return out


def _rows_canvas(rows, top):
    return Canvas(max(len(r) for r in rows)).blit(rows, 0, top)


def render_message(message, font, sprites):
    """One message as a strip exactly as wide as its items."""
    known = sprites["sprites"]
    parts = []
    for kind, value in tokens(message, known.keys()):
        if kind == "sprite":
            parts.append(_rows_canvas(known[value]["rows"], 0))
            continue
        glyph = font["glyphs"].get(value)
        if glyph is None:
            raise ValueError(f"no glyph for {value!r} in {message!r}")
        parts.append(_rows_canvas(glyph["rows"], glyph["top"]))
    spacing = font["spacing"]
    out = Canvas(sum(p.w for p in parts) + spacing * max(len(parts) - 1, 0))
    x = 0
    for p in parts:
        out.paste(p, x)
        x += p.w + spacing
    return out


def render_bank(bank, font, sprites):
    """The bitmap a bank sends: frames side by side, a scroll strip, or one centred frame."""
    if bank["mode"] == ANIMATION:
        return hstack([_rows_canvas(f["rows"], 0) for f in bank["frames"]])
    strips = [render_message(m, font, sprites) for m in bank["messages"]]
    if bank["mode"] in SCROLL_MODES:
        parts = []
        for i, strip in enumerate(strips):
            if i:
                parts.append(gap(SCROLL_GAP))
            parts.append(strip)
        return hstack(parts)
    if not strips:
        return Canvas(0)
    # Still, drop, curtain and laser show only the first message, centred in one 48-px frame.
    # Content wider than the frame is sent as it is until the badge's behaviour is measured.
    first = strips[0]
    if first.w > FRAME_W:
        return first
    return Canvas(FRAME_W).paste(first, (FRAME_W - first.w) // 2)
