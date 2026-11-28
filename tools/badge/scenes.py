"""All content: jokes, scroll reels, animated skits and the two 8-slot sets."""

from dataclasses import dataclass, field

from badge.gfx import SPR, Canvas, gap, hstack, mirror, sprite, text

FRAME_W = 48  # animation frame width on the wire (44 visible)
SAFE_X = 4  # content lives in columns 4..43, visible whichever 4 columns the badge drops
SAFE_W = 40

MODE = {"scroll": 0, "still": 4, "anim": 5, "drop": 6, "curtain": 7, "laser": 8}


@dataclass
class Piece:
    """One joke or skit. Scroll pieces have a strip; frame pieces have 40-wide frames.
    `message` is the editable text the app's presets store: words plus `:sprite:` shortcodes."""

    pid: str
    title: str
    strip: Canvas | None = None
    frames: list = field(default_factory=list)
    message: str | None = None


@dataclass
class Slot:
    mode: str
    speed: int
    pieces: list


# ---------------------------------------------------------------- helpers


def safe():
    return Canvas(SAFE_W)


def centered(*items, spacing=3, y=None):
    """A 40-wide frame with the items (canvases or sprite row-lists) laid out centred."""
    parts = [sprite(i, y=y) if isinstance(i, list) else i for i in items]
    total = sum(p.w for p in parts) + spacing * (len(parts) - 1)
    f = safe()
    x = (SAFE_W - total) // 2
    for p in parts:
        f.paste(p, x)
        x += p.w + spacing
    return f


def word(s, n=2):
    """A big word shown for n frames."""
    return [centered(text(s))] * n


def joke(pid, s, spr=None):
    parts = [text(s)]
    if spr:
        parts += [gap(5), sprite(SPR[spr])]
    return Piece(pid, s + (f"  [{spr}]" if spr else ""), strip=hstack(parts),
                 message=s + (f" :{spr}:" if spr else ""))


def gag(pid, title, parts, sprite_name):
    """A scroll gag; the app knows it as one sprite, so a preset holds it as `:sprite_name:`."""
    return Piece(pid, title, strip=hstack(parts), message=f":{sprite_name}:")


def to_wire(frame40):
    f = Canvas(FRAME_W)
    f.paste(frame40, SAFE_X)
    return f


# ---------------------------------------------------------------- scroll gags

def chase():
    return gag("chase", "mouse runs, cat chases (scroll)",
               [sprite(mirror(SPR["mouse"])), gap(14), sprite(mirror(SPR["cat"]))], "chase")


def duck_gag():
    return gag("duck", "duck waddles past: QUACK (scroll)",
               [sprite(mirror(SPR["duck"])), gap(4), text("QUACK")], "duck_quack")


def snail_gag():
    return gag("snail", "snail race: SCHNELLER! (scroll)",
               [sprite(mirror(SPR["snail"])), gap(8), text("SCHNELLER!")], "snail_race")


# ---------------------------------------------------------------- animated skits

def loading():
    frames = word("LOADING") + word("DANCE") + word("MOVES")
    for pct in (7, 23, 48, 71, 92, 99, 99, 99):
        num = text(f"{pct}%", small=True)
        f = safe().paste(num, (SAFE_W - num.w) // 2)
        f.hline(0, SAFE_W - 1, 5).hline(0, SAFE_W - 1, 10).vline(0, 5, 10).vline(SAFE_W - 1, 5, 10)
        fill = round((SAFE_W - 4) * pct / 100)
        for x in range(2, 2 + fill):
            f.set(x, 7).set(x, 8)
        frames.append(f)
    frames += word("ERROR") + word("TOO") + word("MUCH") + word("FUN!")
    return Piece("loading", "LOADING DANCE MOVES ... ERROR: TOO MUCH FUN", frames=frames)


def ghost():
    g, sad = SPR["ghost"], SPR["ghost_sad"]
    frames = [safe().blit(g, 33, 1), safe().blit(g, 24, 2), safe().blit(g, 16, 1)]
    boo = safe().blit(g, 1, 1).paste(text("BOO!"), 14)
    sorry = safe().blit(sad, 0, 1).paste(text("SORRY"), 11)
    frames += [boo, boo, sorry, sorry, safe().blit(sad, -4, 2)]
    return Piece("ghost", "ghost floats in: BOO! ... SORRY", frames=frames)


def mugs():
    left, right = mirror(SPR["mug"]), SPR["mug"]
    frames = []
    for xl, xr in ((0, 32), (6, 26), (10, 22)):
        frames.append(safe().blit(left, xl).blit(right, xr))
    clink = safe().blit(left, 12).blit(right, 20)
    for x in (17, 19, 20, 22):
        clink.set(x, 0)
    splash = safe().blit(left, 12).blit(right, 20)
    for x, y in ((15, 0), (17, 1), (19, 0), (20, 0), (22, 1), (24, 0)):
        splash.set(x, y)
    frames += [clink, splash] + word("PROST!")
    return Piece("mugs", "two beer mugs clink: PROST!", frames=frames)


def disco():
    poses = ["dance_out", "dance_up", "dance_kick", "dance_up", "dance_kick_m", "dance_up",
             "dance_out", "dance_up"]
    frames = []
    for i, p in enumerate(poses):
        rows = mirror(SPR["dance_kick"]) if p == "dance_kick_m" else SPR[p]
        even = i % 2 == 0
        left, right = (SPR["disco"], SPR["disco2"]) if even else (SPR["disco2"], SPR["disco"])
        f = safe().blit(left, 4, 0).blit(rows, 17).blit(right, 29, 0)
        f.set(*((13, 2) if even else (26, 2)))
        frames.append(f)
    frames += word("DISCO!")
    return Piece("disco", "dancer between two disco balls: DISCO!", frames=frames)


def ufo():
    u, m = SPR["ufo"], SPR["mug_small"]
    frames = []

    def beam(f, parity):
        for y in range(4, 11):
            hw = 1 + (y - 4) // 2
            for x in range(19 - hw, 20 + hw + 1):
                if (x + y + parity) % 2 == 0:
                    f.set(x, y)
        return f

    def with_mug(f, y):
        for yy in range(y, y + 4):
            for xx in range(17, 22):
                f.set(xx, yy, 0)
        return f.blit(m, 17, y)

    frames.append(with_mug(safe().blit(u, 15, 0), 7))
    for i, y in enumerate((7, 5, 3)):
        frames.append(with_mug(beam(safe().blit(u, 15, 0), i), y))
    frames.append(beam(safe().blit(u, 15, 0), 1))
    frames += [safe().blit(u, 15, 0), safe().blit(u, 24, 0), safe().blit(u, 34, 0)]
    frames += word("NEIN!")
    return Piece("ufo", "UFO beams up a beer: NEIN!", frames=frames)


def eye(pupil):
    rows = ["..#####..", ".#.....#.", "#.......#", "#.......#", "#.......#", "#.......#",
            "#.......#", ".#.....#.", "..#####.."]
    if pupil == "blink":
        return [".........", ".........", ".........", ".........", "#########", ".#######.",
                ".........", ".........", "........."]
    x = {"left": 1, "center": 3, "right": 5}[pupil]
    out = [list(r) for r in rows]
    for yy in (3, 4, 5):
        for xx in range(x, x + 3):
            out[yy][xx] = "#"
    return ["".join(r) for r in out]


def eyes():
    frames = []
    for p in ("center", "left", "left", "right", "right", "center", "blink", "center"):
        e = eye(p)
        frames.append(safe().blit(e, 9, 1).blit(e, 22, 1))
    frames += word("I SEE") + word("YOU") + word("DANCING")
    return Piece("eyes", "eyes look around: I SEE YOU DANCING", frames=frames)


def heartbeat():
    small, big = SPR["heart_small"], SPR["heart"]
    frames = [centered(small, y=4), centered(big, y=3), centered(small, y=4), centered(big, y=3)]
    frames += word("BA-DUM")
    return Piece("heart", "heart beats: BA-DUM", frames=frames)


def battle():
    frames = word("BATTLE!")
    moves = ["dance_up", "dance_kick", "dance_up", "dance_out"]
    for m in moves:
        frames.append(safe().blit(SPR[m], 8).blit(SPR["dance_out"], 25))
    for m in moves:
        rows = mirror(SPR[m])
        frames.append(safe().blit(SPR["dance_out"], 8).blit(rows, 25))
    frames += word("WINNER?")
    return Piece("battle", "dance-off: BATTLE! ... WINNER?", frames=frames)


def cat_walk():
    frames = []
    for i, x in enumerate((-8, -2, 4, 10)):
        frames.append(safe().blit(SPR["cat" if i % 2 else "cat2"], x))
    meow = safe().blit(SPR["cat"], 2).paste(text("MIAU"), 16)
    frames += [meow, meow]
    for i, x in enumerate((16, 24, 32)):
        frames.append(safe().blit(SPR["cat2" if i % 2 else "cat"], x))
    return Piece("cat", "cat walks in, says MIAU, walks off", frames=frames)


def sleepy():
    z = text("Z", small=True)
    frames = [centered(SPR["smiley"], y=1), centered(SPR["yawn"], y=1), centered(SPR["yawn"], y=1)]
    for k in range(4):
        f = safe().blit(SPR["sleepy"], 15, 1)
        for j in range(k):
            f.paste_at(z, 26 + 4 * j, 6 - 3 * j)
        frames.append(f)
    awake = safe().blit(SPR["smiley"], 2, 1).paste(text("WACH!"), 13)
    frames += [awake, awake]
    return Piece("sleepy", "face yawns, dozes off (Zzz), WACH!", frames=frames)


def duck_walk():
    frames = []
    for i, x in enumerate((-6, 0, 6, 12)):
        frames.append(safe().blit(SPR["duck2" if i % 2 else "duck"], x))
    quak = safe().blit(SPR["duck"], 1).paste(text("QUAK"), 15)
    frames += [quak, quak]
    for i, x in enumerate((20, 28, 36)):
        frames.append(safe().blit(SPR["duck" if i % 2 else "duck2"], x))
    return Piece("duckwalk", "duck waddles in: QUAK", frames=frames)


def still(pid, s):
    return Piece(pid, s, frames=[centered(text(s))], message=s)


# ---------------------------------------------------------------- the two sets

def set_a():
    return [
        Slot("scroll", 4, [
            joke("a1-filming", "DANCE LIKE NOBODY'S FILMING", "dance_up"),
            joke("a1-snacks", "I'M ONLY HERE FOR SNACKS", "pretzel"),
            joke("a1-shirt", "STOP READING MY SHIRT", "eyes"),
            joke("a1-pixelated", "NOT DRUNK, JUST PIXELATED", "mug"),
            joke("a1-404", "404: SLEEP NOT FOUND", "moon"),
            chase(),
        ]),
        Slot("anim", 3, [loading()]),
        Slot("scroll", 4, [
            joke("a3-laeuft", "LÄUFT BEI MIR", "runner"),
            joke("a3-innerlich", "ICH TANZE NUR INNERLICH", "dance_kick"),
            joke("a3-lied", "NUR NOCH EIN LIED", "note"),
            joke("a3-akku", "AKKU LEER, PARTY VOLL", "battery"),
            joke("a3-doof", "WER DAS LIEST IST DOOF", "smiley"),
        ]),
        Slot("anim", 3, [ghost(), cat_walk()]),
        Slot("laser", 5, [still("a5-prost", "PROST!")]),
        Slot("scroll", 4, [
            joke("a6-werbung", "HIER KÖNNTE IHRE WERBUNG STEHEN"),
            joke("a6-nerdy", "TALK NERDY TO ME", "heart"),
            joke("a6-vier", "KEIN BIER VOR VIER ... ES IST NACH VIER", "mug"),
            joke("a6-crashed", "HUMAN.EXE HAS CRASHED", "deadface"),
            duck_gag(),
        ]),
        Slot("anim", 4, [mugs(), disco()]),
        Slot("curtain", 5, [still("a8-party", "PARTY!")]),
    ]


def set_b():
    return [
        Slot("scroll", 4, [
            joke("b1-hazard", "CERTIFIED PARTY HAZARD", "warning"),
            joke("b1-brb", "BRB, GETTING SNACKS", "pretzel"),
            joke("b1-dj", "DJ, PLAY SOMETHING ELSE", "note"),
            joke("b1-dadjokes", "WARNING: DAD JOKES INSIDE", "smiley"),
            joke("b1-hugs", "FREE HUGS (TERMS APPLY)", "heart"),
        ]),
        Slot("anim", 3, [ufo(), sleepy()]),
        Slot("scroll", 4, [
            joke("b3-feiernacht", "FEIERABEND? NEIN: FEIERNACHT", "moon"),
            joke("b3-muede", "ICH BIN NICHT MÜDE", "yawn"),
            joke("b3-brezel", "BREZEL HILFT IMMER", "pretzel"),
            joke("b3-anfaenger", "DEUTSCH FÜR ANFÄNGER: PROST", "mug"),
            joke("b3-schlaf", "SCHLAF IST ÜBERBEWERTET", "dance_out"),
        ]),
        Slot("anim", 3, [eyes(), heartbeat()]),
        Slot("drop", 5, [still("b5-hello", "HELLO!")]),
        Slot("scroll", 4, [
            joke("b6-game", "PAUSED MY GAME FOR THIS", "gamepad"),
            joke("b6-ad", "YOUR AD HERE"),
            joke("b6-smalltalk", "SMALL TALK? NEIN DANKE"),
            joke("b6-social", "SOCIAL BATTERY: 3%", "battery"),
            snail_gag(),
        ]),
        Slot("anim", 4, [battle(), duck_walk()]),
        Slot("laser", 5, [still("b8-tanzen", "TANZEN!")]),
    ]


SETS = {"A": set_a, "B": set_b}

# The scroll gags as the app's sprites (name: piece builder).
GAGS = {"chase": chase, "duck_quack": duck_gag, "snail_race": snail_gag}

SCROLL_GAP = 18  # blank columns between two scroll pieces


def slot_canvas(slot):
    """The full bitmap of a slot as sent to the badge (scroll strip or tiled 48-px frames)."""
    if slot.mode == "scroll":
        parts = []
        for i, p in enumerate(slot.pieces):
            if i:
                parts.append(gap(SCROLL_GAP))
            parts.append(p.strip)
        return hstack(parts)
    frames = [f for p in slot.pieces for f in p.frames]
    return hstack([to_wire(f) for f in frames])
