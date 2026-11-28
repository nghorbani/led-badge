"""The sets built by the tools still match the golden buffers and bank images byte for byte."""

from conftest import GOLDEN
from PIL import Image

from badge import device
from badge.scenes import SETS, slot_canvas


def png_rows(path):
    img = Image.open(path).convert("L")
    w, h = img.size
    data = img.tobytes()
    return [[1 if data[y * w + x] > 127 else 0 for x in range(w)] for y in range(h)]


def test_every_bank_matches_its_golden_image(set_name):
    for i, slot in enumerate(SETS[set_name](), 1):
        assert slot_canvas(slot).px == png_rows(GOLDEN / set_name / f"slot{i}.png"), f"bank {i}"


def test_every_set_fits_the_badge(set_name):
    slots = SETS[set_name]()
    assert sum(device.encode(slot_canvas(s))[1] for s in slots) <= device.MAX_BYTECOLS
    for i, slot in enumerate(slots, 1):
        if slot.mode != "scroll":
            width = slot_canvas(slot).w
            assert width % 48 == 0 and width // 48 <= device.MAX_FRAMES, f"bank {i}"


def test_byte_columns_per_set():
    totals = {name: sum(device.encode(slot_canvas(s))[1] for s in SETS[name]()) for name in "AB"}
    assert totals == {"A": 625, "B": 636}
