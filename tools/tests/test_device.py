from datetime import datetime

import pytest
from conftest import golden_bytes, golden_date

from badge import device
from badge.gfx import Canvas
from badge.scenes import MODE, SETS, slot_canvas

WHEN = datetime(2026, 11, 27, 16, 31, 46)


def eight(value):
    return [value] * 8


def plain(**changes):
    args = dict(lengths=eight(0), modes=eight(0), speeds=eight(1), blink=eight(False),
                border=eight(False), brightness=100, when=WHEN)
    args.update(changes)
    return device.header(**args)


def test_header_reproduces_the_golden_headers(set_name):
    slots = SETS[set_name]()
    lengths = [device.encode(slot_canvas(s))[1] for s in slots]
    head = device.header(lengths, [MODE[s.mode] for s in slots], [s.speed for s in slots],
                         eight(False), eight(False), 50, golden_date(set_name))
    assert head == golden_bytes(set_name)[:64]


def test_magic_and_fixed_zero_bytes():
    head = plain()
    assert head[:4] == b"wang"
    assert len(head) == 64
    assert head[4] == 0
    assert head[32:38] == bytes(6)
    assert head[44:] == bytes(20)


@pytest.mark.parametrize(("percent", "byte"), [(100, 0x00), (75, 0x10), (50, 0x20), (25, 0x40)])
def test_brightness_byte(percent, byte):
    assert plain(brightness=percent)[5] == byte


def test_unknown_brightness_is_refused():
    with pytest.raises(ValueError, match="brightness"):
        plain(brightness=60)


def test_blink_and_border_set_one_bit_per_bank():
    head = plain(blink=[True, False, False, False, False, False, False, True],
                 border=[False, True, False, False, False, False, False, False])
    assert head[6] == 0b1000_0001
    assert head[7] == 0b0000_0010


@pytest.mark.parametrize("mode", range(9))
@pytest.mark.parametrize("speed", [1, 8])
def test_speed_and_mode_share_one_byte(mode, speed):
    head = plain(modes=[mode] + eight(0)[1:], speeds=[speed] + eight(1)[1:])
    assert head[8] == 16 * (speed - 1) + mode


@pytest.mark.parametrize(("field", "value"), [("modes", 9), ("speeds", 0), ("speeds", 9)])
def test_out_of_range_mode_or_speed_is_refused(field, value):
    with pytest.raises(ValueError):
        plain(**{field: [value] + eight(1)[1:]})


def test_lengths_are_big_endian_per_bank():
    head = plain(lengths=[0x0102, 0, 0, 0, 0, 0, 0, 738])
    assert head[16:18] == b"\x01\x02"
    assert head[30:32] == (738).to_bytes(2, "big")


def test_date_bytes():
    assert plain()[38:44] == bytes([26, 11, 27, 16, 31, 46])


def test_banks_must_be_eight():
    with pytest.raises(ValueError, match="8 banks"):
        device.header([0], [0], [1], [False], [False], 100, WHEN)


def test_buffer_reproduces_the_golden_files(set_name):
    slots = SETS[set_name]()
    buf, _ = device.build_buffer([slot_canvas(s) for s in slots], [MODE[s.mode] for s in slots],
                                 [s.speed for s in slots], 50, when=golden_date(set_name))
    assert buf == golden_bytes(set_name)


def test_buffer_pads_to_whole_blocks():
    canvases = [Canvas(8)] + [Canvas(0)] * 7
    buf, lengths = device.build_buffer(canvases, eight(0), eight(1), 100, when=WHEN)
    assert lengths == [1, 0, 0, 0, 0, 0, 0, 0]
    assert len(buf) == 128


def test_buffer_over_the_badge_memory_is_refused():
    canvases = [Canvas(8 * 739)] + [Canvas(0)] * 7
    with pytest.raises(ValueError, match="over the badge limit"):
        device.build_buffer(canvases, eight(0), eight(1), 100, when=WHEN)


def test_a_full_badge_still_fits():
    canvases = [Canvas(8 * 738)] + [Canvas(0)] * 7
    buf, _ = device.build_buffer(canvases, eight(0), eight(1), 100, when=WHEN)
    assert len(buf) == device.MAX_BYTES
