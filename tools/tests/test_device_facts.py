"""The GIF previews and the app use the same timed rates (core/.../DeviceFacts.kt)."""

import re

from conftest import REPO

from badge import preview

FACTS = REPO / "core/src/main/kotlin/io/github/nghorbani/ledbadge/core/DeviceFacts.kt"


def test_scroll_rates_match_the_app():
    rates = re.findall(r"Rate\(([\d.]+), (?:true|false)\)", FACTS.read_text(encoding="utf-8"))
    kotlin = [float(v) for v in rates]
    assert kotlin == [float(v) for v in preview.SCROLL_PXS]


def test_frame_rates_match_the_app():
    found = re.search(r"listOf\(([\d., ]+)\)\.map", FACTS.read_text(encoding="utf-8"))
    assert found, "frame rate list not found in DeviceFacts.kt"
    assert [float(v) for v in found.group(1).split(",")] == [float(v) for v in preview.ANIM_FPS]
