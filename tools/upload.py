"""Send a set, or a calibration buffer, to the badge over USB (all 8 memory banks at once).

    uv run python upload.py A                       (brightness 50 % by default)
    uv run python upload.py B -B 75
    uv run python upload.py --calibrate modes       (one test buffer; see the README's device facts)
"""

import argparse
from dataclasses import dataclass, field

from badge import device
from badge.gfx import Canvas, hstack, text
from badge.layout import FRAME_W
from badge.scenes import MODE, SETS, slot_canvas

RULER_W = 200  # width of each scroll-speed ruler
LABEL_X = 2  # where the S1..S8 label starts on its ruler
# Columns the strip moves from the label's first column entering on the right (display column 43)
# until the line's last column has left on the left.
SCROLL_PASS = (RULER_W - 1) - LABEL_X + 44


@dataclass
class Calibration:
    canvases: list
    modes: list
    speeds: list
    blink: list = field(default_factory=lambda: [False] * 8)
    border: list = field(default_factory=lambda: [False] * 8)
    look_for: str = ""


def centred(canvas):
    return Canvas(FRAME_W).paste(canvas, (FRAME_W - canvas.w) // 2)


def edge_frame(number):
    """A 48-px frame: a staircase on each edge (heights 11, 9, 7, 5 from the outside in) and a
    big frame number in the middle. Which steps are missing tells which columns the badge hides."""
    f = Canvas(FRAME_W)
    for step, height in enumerate((11, 9, 7, 5)):
        for x in (step, FRAME_W - 1 - step):
            f.vline(x, 11 - height, 10)
    digit = text(str(number))
    return f.paste(digit, (FRAME_W - digit.w) // 2)


def ruler(label):
    """A scroll ruler: baseline, a tick every 10 px, a long tick every 50 px, the label at the start."""
    r = Canvas(RULER_W).hline(0, RULER_W - 1, 10)
    for x in range(20, RULER_W, 10):
        r.vline(x, 4 if x % 50 == 0 else 8, 9)
    return r.paste(text(label), LABEL_X)


def wide_strip():
    """88 px with the digits 1..8 every 11 px: which part a reveal effect shows."""
    s = Canvas(88).hline(0, 87, 10)
    for k in range(1, 9):
        s.paste(text(str(k)), 11 * (k - 1) + 3)
    return s


def empty_banks():
    return Calibration(
        [centred(text("ONE")), centred(text("TWO"))] + [Canvas(0)] * 6, [4] * 8, [4] * 8,
        look_for="With M1-8: does the badge skip banks 3 to 8 (length 0), show them blank, or stop?")


def blink_border():
    labels = ["BLINK", "BORDER", "BOTH", "NONE", "5", "6", "7", "8"]
    return Calibration(
        [centred(text(s)) for s in labels], [4] * 8, [4] * 8,
        blink=[True, False, True, False, False, False, False, False],
        border=[False, True, True, False, False, False, False, False],
        look_for="Select M1 to M4: does BLINK blink, does BORDER get a border, does BOTH do both? "
                 "If none of them reacts, check M5 to M8: with the bit order reversed, 8 and 6 blink "
                 "and 7 and 6 get a border.")


def hidden_columns():
    frames = [hstack([edge_frame(n) for n in range(10)]) for _ in range(8)]
    return Calibration(
        frames, [5] * 8, list(range(1, 9)),
        look_for="Select M1 to M8 (animation at speeds 1 to 8). Left and right edge: which staircase "
                 "steps (heights 11, 9, 7, 5 from the outside) are visible? At each speed, time from "
                 "frame 0 appearing to frame 9 appearing: frames per second = 9 / seconds.")


def scroll_speed():
    return Calibration(
        [ruler(f"S{s}") for s in range(1, 9)], [0] * 8, list(range(1, 9)),
        look_for=f"Select M1 to M8 (scroll at speeds 1 to 8). Time from the label S1..S8 appearing on "
                 f"the right until the end of the line under it has left on the left: columns per "
                 f"second = {SCROLL_PASS} / seconds.")


def wide_effects():
    return Calibration(
        [wide_strip()] * 4 + [Canvas(0)] * 4, [8, 7, 6, 4, 4, 4, 4, 4], [5] * 8,
        look_for="Select M1 (laser), M2 (curtain), M3 (drop), M4 (still), each 88 px wide with the "
                 "digits 1 to 8: which digits show, and does the content move?")


def modes():
    order = [0, 1, 2, 3, 4, 6, 7, 8]
    return Calibration(
        [text(f"M{m} ABCDEF") for m in order], order, [4] * 8,
        look_for="Select M1 to M8 (modes 0, 1, 2, 3, 4, 6, 7, 8 with the label M<mode>): the "
                 "direction of each scroll mode and what still, drop, curtain and laser do with "
                 "content just wider than the display.")


def loop_timing():
    canvases = [centred(text(str(i))) for i in range(1, 5)]
    canvases += [text("5 SHORT"), text("6 SHORT"), text("7 A MUCH LONGER SCROLLING LINE"),
                 text("8 A MUCH LONGER SCROLLING LINE")]
    return Calibration(
        canvases, [4, 4, 4, 4, 0, 0, 0, 0], [4] * 8,
        look_for="With M1-8: how long does each still bank (1 to 4) stay, and does the loop wait for "
                 "a scroll bank (5 to 8) to finish its line before switching?")


CALIBRATIONS = {"empty-banks": empty_banks, "blink-border": blink_border,
                "hidden-columns": hidden_columns, "scroll-speed": scroll_speed,
                "wide-effects": wide_effects, "modes": modes, "loop-timing": loop_timing}


def calibration(name):
    return CALIBRATIONS[name]()


def main():
    ap = argparse.ArgumentParser(description="Send a set or a calibration buffer to the badge.")
    ap.add_argument("set", nargs="?", choices=sorted(SETS))
    ap.add_argument("--calibrate", choices=sorted(CALIBRATIONS), help="send one calibration buffer")
    ap.add_argument("-B", "--brightness", type=int, default=50, choices=[25, 50, 75, 100])
    ap.add_argument("--dry-run", action="store_true")
    args = ap.parse_args()
    if (args.set is None) == (args.calibrate is None):
        ap.error("give a set (A or B) or --calibrate NAME")

    if args.calibrate:
        cal = calibration(args.calibrate)
        buf, lengths = device.build_buffer(cal.canvases, cal.modes, cal.speeds, args.brightness,
                                           cal.blink, cal.border)
        print(f"Calibration {args.calibrate}: {sum(lengths)} of {device.MAX_BYTECOLS} byte-columns, "
              f"{len(buf)} bytes")
        print(f"Watch for: {cal.look_for}")
    else:
        slots = SETS[args.set]()
        buf, lengths = device.build_buffer([slot_canvas(s) for s in slots], [MODE[s.mode] for s in slots],
                                           [s.speed for s in slots], args.brightness)
        print(f"Set {args.set}: {len(slots)} banks, {sum(lengths)} of {device.MAX_BYTECOLS} "
              f"byte-columns, {len(buf)} bytes, brightness {args.brightness} %")
    if args.dry_run:
        return
    blocks = device.write(buf)
    print(f"Written: {blocks} blocks of 64 bytes.")
    print("Unplug the badge, then press the small message button until 'M1-8' shows:"
          " all 8 banks play in a loop (or until M<n> shows to watch one bank).")


if __name__ == "__main__":
    main()
