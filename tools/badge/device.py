"""Encode bank bitmaps into the badge's USB protocol and write them over HID.

The badge takes one buffer: a 64-byte header, then the bitmaps of the eight banks, padded with
zeros to a whole number of 64-byte blocks, at most 8192 bytes. Header layout:

    0..3    magic "wang"
    5       brightness: 0x00 = 100 %, 0x10 = 75 %, 0x20 = 50 %, 0x40 = 25 %
    6       blink, one bit per bank (bit 0 = bank 1)
    7       border, one bit per bank
    8..15   per bank: 16 * (speed - 1) + mode
    16..31  per bank: length in byte-columns, big-endian
    38..43  date: year - 2000, month, day, hour, minute, second
            all other bytes zero
"""

from datetime import datetime

VID, PID = 0x0416, 0x5020
BANKS = 8
MAX_BYTES = 8192
HEADER_BYTES = 64
BLOCK = 64
MAX_BYTECOLS = (MAX_BYTES - HEADER_BYTES) // 11  # 738
MAX_FRAMES = MAX_BYTECOLS // 6  # 123 frames of 48 px
MODES = range(9)  # scroll left, right, up, down, still, animation, drop, curtain, laser
SPEEDS = range(1, 9)
BRIGHTNESS = {100: 0x00, 75: 0x10, 50: 0x20, 25: 0x40}


def header(lengths, modes, speeds, blink, border, brightness, when):
    """The 64-byte header for eight banks."""
    for name, values in (("lengths", lengths), ("modes", modes), ("speeds", speeds),
                         ("blink", blink), ("border", border)):
        if len(values) != BANKS:
            raise ValueError(f"{name} needs {BANKS} banks, got {len(values)}")
    if brightness not in BRIGHTNESS:
        raise ValueError(f"brightness must be one of {sorted(BRIGHTNESS)} %, got {brightness}")
    head = bytearray(HEADER_BYTES)
    head[0:4] = b"wang"
    head[5] = BRIGHTNESS[brightness]
    for i in range(BANKS):
        if modes[i] not in MODES:
            raise ValueError(f"bank {i + 1}: mode must be 0..8, got {modes[i]}")
        if speeds[i] not in SPEEDS:
            raise ValueError(f"bank {i + 1}: speed must be 1..8, got {speeds[i]}")
        if not 0 <= lengths[i] <= 0xFFFF:
            raise ValueError(f"bank {i + 1}: length {lengths[i]} does not fit two bytes")
        head[6] |= bool(blink[i]) << i
        head[7] |= bool(border[i]) << i
        head[8 + i] = 16 * (speeds[i] - 1) + modes[i]
        head[16 + 2 * i:18 + 2 * i] = lengths[i].to_bytes(2, "big")
    head[38:44] = bytes([when.year - 2000, when.month, when.day, when.hour, when.minute, when.second])
    return bytes(head)


def encode(canvas):
    """Bitmap to bytes: per 8-px column block, 11 bytes (one per row, MSB = leftmost pixel).
    Returns (bytes, byte_columns)."""
    cols = (canvas.w + 7) // 8
    out = bytearray()
    for c in range(cols):
        for r in range(11):
            b = 0
            for bit in range(8):
                x = 8 * c + bit
                if x < canvas.w and canvas.px[r][x]:
                    b |= 1 << (7 - bit)
            out.append(b)
    return bytes(out), cols


def build_buffer(bank_canvases, modes, speeds, brightness, blink=None, border=None, when=None):
    """The whole buffer for eight banks. Returns (bytes, byte-columns per bank)."""
    datas, lengths = zip(*(encode(c) for c in bank_canvases), strict=True)
    blink = blink or [False] * BANKS
    border = border or [False] * BANKS
    head = header(list(lengths), modes, speeds, blink, border, brightness, when or datetime.now())
    buf = bytearray(head) + b"".join(datas)
    if len(buf) % BLOCK:
        buf += bytes(BLOCK - len(buf) % BLOCK)
    if len(buf) > MAX_BYTES:
        raise ValueError(f"{len(buf)} bytes is over the badge limit of {MAX_BYTES}")
    return bytes(buf), list(lengths)


def write(buf):
    """Send a buffer to the badge from the laptop (hidapi; Windows needs the leading report ID 0)."""
    import hid

    found = hid.enumerate(VID, PID)
    if not found:
        raise SystemExit("No LED badge found (USB 0416:5020). Plug it in and switch it on.")
    dev = hid.device()
    dev.open_path(found[0]["path"])
    try:
        for i in range(0, len(buf), BLOCK):
            n = dev.write(b"\x00" + buf[i:i + BLOCK])
            if n <= 0:
                raise SystemExit(f"HID write failed at block {i // BLOCK}: {dev.error()}")
    finally:
        dev.close()
    return len(buf) // BLOCK
