"""The contact sheet shows every glyph and every sprite for a review by eye; GIF timing."""

import subprocess
import sys

from conftest import TOOLS

from badge import gfx, preview


def test_contact_sheet_shows_every_glyph_and_sprite():
    img, items = preview.contact_sheet()
    assert set(items) == set(gfx.big_glyphs()) | set(gfx.SPR) | set(gfx.EMOJI_ART)
    assert len(items) == len(set(items))
    width, height = img.size
    assert width == preview.SHEET_W * preview.P
    assert height % (gfx.H * preview.P) == 0 and height > 0


def test_scroll_previews_keep_every_timed_rate():
    # a GIF frame lasts at least 20 ms, so fast speeds advance several columns per frame
    rates = []
    for speed in range(1, 9):
        step, ms = preview.scroll_timing(speed)
        rate = step * 1000 / ms
        assert abs(rate - preview.SCROLL_PXS[speed - 1]) / preview.SCROLL_PXS[speed - 1] < 0.15, speed
        assert ms >= 20
        rates.append(rate)
    assert rates == sorted(rates) and rates[7] > rates[6]


def test_contact_sheet_command_without_a_path_prints_its_usage():
    run = subprocess.run([sys.executable, "-m", "badge.preview"], capture_output=True, text=True, cwd=TOOLS)
    assert run.returncode != 0
    assert "usage" in run.stderr and "Traceback" not in run.stderr
