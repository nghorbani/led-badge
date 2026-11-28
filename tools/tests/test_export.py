"""The app's assets: exported from the Python sources, committed, and able to rebuild both sets."""

import json

import pytest
from conftest import REPO

import export
from badge import device, gfx, layout
from badge.scenes import MODE, SETS, slot_canvas


def test_committed_assets_equal_a_fresh_export():
    stale = [path for path, data in export.generate().items()
             if not (REPO / path).is_file() or (REPO / path).read_bytes() != data]
    assert not stale, f"run `uv run python export.py`; stale: {stale}"


def test_presets_rebuild_every_golden_bank(set_name):
    files = export.generate()
    font = json.loads(files[export.FONT])
    sprites = json.loads(files[export.SPRITES])
    preset = json.loads(files[export.preset_path(set_name)])
    for i, (bank, slot) in enumerate(zip(preset["banks"], SETS[set_name](), strict=True), 1):
        assert bank["mode"] == MODE[slot.mode] and bank["speed"] == slot.speed, f"bank {i}"
        assert layout.render_bank(bank, font, sprites).px == slot_canvas(slot).px, f"bank {i}"


def test_preset_jokes_are_editable_text():
    preset = json.loads(export.generate()[export.preset_path("A")])
    assert preset["banks"][0]["messages"][0] == "DANCE LIKE NOBODY'S FILMING :dance_up:"
    assert preset["banks"][0]["messages"][-1] == ":chase:"
    assert preset["banks"][4]["messages"] == ["PROST!"]
    assert preset["banks"][1]["messages"] == [] and len(preset["banks"][1]["frames"]) == 132 // 6


def test_animation_frames_are_48_by_11():
    preset = json.loads(export.generate()[export.preset_path("B")])
    for bank in preset["banks"]:
        for frame in bank["frames"]:
            assert len(frame["rows"]) == 11 and {len(r) for r in frame["rows"]} == {48}


def test_every_emoji_points_at_a_sprite():
    files = export.generate()
    sprites = json.loads(files[export.SPRITES])["sprites"]
    emoji = json.loads(files[export.EMOJI])["emoji"]
    assert emoji["🍺"] == "mug"
    assert set(emoji.values()) <= set(sprites)
    assert not any("️" in key for key in emoji)


def test_sprites_are_eleven_rows_and_bottom_aligned():
    sprites = json.loads(export.generate()[export.SPRITES])["sprites"]
    assert {"chase", "duck_quack", "snail_race"} <= set(sprites)
    for name, sprite in sprites.items():
        rows = sprite["rows"]
        assert len(rows) == 11 and len({len(r) for r in rows}) == 1, name
        assert "#" in rows[-1], name


def test_header_vectors_match_the_header_function():
    vectors = json.loads(export.generate()[export.HEADER_VECTORS])["vectors"]
    assert len(vectors) == 28
    for v in vectors:
        head = device.header(v["lengths"], v["modes"], v["speeds"], v["blink"], v["border"],
                             v["brightness"], export.parse_when(v["when"]))
        assert head.hex() == v["hex"], v["name"]
    names = {v["name"] for v in vectors}
    assert {"golden-A", "golden-B", "mode8-speed8", "blink-border", "empty-banks"} <= names


@pytest.mark.parametrize(("message", "expected"), [
    ("BEER :mug:", [("glyph", "B"), ("glyph", "E"), ("glyph", "E"), ("glyph", "R"), ("glyph", " "),
                    ("sprite", "mug")]),
    ("TIME: 10:30", [("glyph", c) for c in "TIME: 10:30"]),
    (":nosuch: X", [("glyph", c) for c in ":nosuch: X"]),
    (":mug::mug:", [("sprite", "mug"), ("sprite", "mug")]),
    (":Mug:", [("glyph", c) for c in ":Mug:"]),
])
def test_shortcodes_are_only_known_lowercase_names(message, expected):
    assert layout.tokens(message, {"mug"}) == expected


def test_a_still_message_is_centred_in_one_48_px_frame():
    files = export.generate()
    font, sprites = json.loads(files[export.FONT]), json.loads(files[export.SPRITES])
    canvas = layout.render_bank({"mode": 8, "speed": 5, "messages": ["HI", "IGNORED"], "frames": []},
                                font, sprites)
    assert canvas.w == 48
    lit = [x for x in range(48) if any(canvas.px[y][x] for y in range(11))]
    width = layout.render_message("HI", font, sprites).w
    assert (lit[0], lit[-1]) == ((48 - width) // 2, (48 - width) // 2 + width - 1)


def test_new_emoji_art_is_exported_and_reachable_from_phone_emoji():
    files = export.generate()
    sprites = json.loads(files[export.SPRITES])["sprites"]
    emoji = json.loads(files[export.EMOJI])["emoji"]
    assert set(gfx.EMOJI_ART) <= set(sprites)
    assert set(gfx.EMOJI_ART) <= set(emoji.values())
    assert emoji["\U0001f525"] == "fire" and emoji["\U0001f602"] == "laugh"


def test_font_export_carries_lowercase_with_descenders():
    glyphs = json.loads(export.generate()[export.FONT])["glyphs"]
    assert glyphs["g"]["top"] == 1 and len(glyphs["g"]["rows"]) == 10
    assert glyphs["a"]["rows"] != glyphs["A"]["rows"]
