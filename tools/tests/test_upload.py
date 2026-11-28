"""The calibration buffers that settle the badge's open behaviours from the laptop."""

import pytest

import upload
from badge import device


def build(name):
    cal = upload.calibration(name)
    buf, lengths = device.build_buffer(cal.canvases, cal.modes, cal.speeds, 100, cal.blink, cal.border)
    return cal, buf, lengths


def test_the_calibration_names():
    assert set(upload.CALIBRATIONS) == {"empty-banks", "blink-border", "hidden-columns", "scroll-speed",
                                        "wide-effects", "modes", "loop-timing"}


@pytest.mark.parametrize("name", sorted(upload.CALIBRATIONS))
def test_each_calibration_fits_the_badge_and_says_what_to_watch(name):
    cal, buf, lengths = build(name)
    assert len(buf) <= device.MAX_BYTES
    assert sum(lengths) <= device.MAX_BYTECOLS
    assert len(cal.canvases) == 8
    assert cal.look_for.strip()


def test_empty_banks_fills_only_banks_1_and_2():
    _, _, lengths = build("empty-banks")
    assert lengths[0] > 0 and lengths[1] > 0
    assert lengths[2:] == [0] * 6


def test_blink_border_marks_banks_1_to_3():
    cal = upload.calibration("blink-border")
    assert cal.blink[:4] == [True, False, True, False]
    assert cal.border[:4] == [False, True, True, False]


def test_hidden_columns_has_ten_frames_per_speed_with_edge_markers():
    cal = upload.calibration("hidden-columns")
    assert cal.modes == [5] * 8
    assert cal.speeds == list(range(1, 9))
    for canvas in cal.canvases:
        assert canvas.w == 10 * 48
        heights = [sum(canvas.px[y][x] for y in range(11)) for x in (0, 1, 2, 3, 44, 45, 46, 47)]
        assert heights == [11, 9, 7, 5, 5, 7, 9, 11]


def test_scroll_speed_has_one_equal_ruler_per_speed():
    cal = upload.calibration("scroll-speed")
    assert cal.modes == [0] * 8
    assert cal.speeds == list(range(1, 9))
    assert {c.w for c in cal.canvases} == {upload.RULER_W}


def test_wide_effects_sends_88_px_to_each_reveal_mode():
    cal = upload.calibration("wide-effects")
    assert cal.modes[:4] == [8, 7, 6, 4]
    assert [c.w for c in cal.canvases[:4]] == [88] * 4
    assert [c.w for c in cal.canvases[4:]] == [0] * 4


def test_modes_shows_every_mode_but_animation():
    cal = upload.calibration("modes")
    assert sorted(cal.modes) == [0, 1, 2, 3, 4, 6, 7, 8]
    assert all(c.w > 48 for c in cal.canvases)


def test_loop_timing_fills_all_eight_banks():
    _, _, lengths = build("loop-timing")
    assert all(lengths)


def test_unknown_calibration_is_refused():
    with pytest.raises(KeyError):
        upload.calibration("nope")
