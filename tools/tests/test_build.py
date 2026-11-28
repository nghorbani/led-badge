"""build.py refuses a set that does not fit the badge before it writes a buffer."""

import pytest

import build
from badge import device
from badge.gfx import Canvas
from badge.scenes import Slot


def test_build_refuses_a_set_over_the_badge_memory(tmp_path, monkeypatch):
    monkeypatch.setattr(build, "OUT", tmp_path)
    monkeypatch.setattr(build, "slot_canvas", lambda slot: Canvas(8 * (device.MAX_BYTECOLS + 1)))
    with pytest.raises(SystemExit, match="1 byte-columns over the limit"):
        build.check_and_report("X", [Slot("scroll", 4, [])])
    assert not (tmp_path / "X" / "badge.bin").exists()
