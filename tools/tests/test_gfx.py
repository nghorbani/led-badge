"""The 5x9 font covers what people type on a phone, and the emoji art fits the badge."""

import string

import pytest

from badge import gfx

# Characters a phone keyboard gives for quotes, plus the German letters and the euro sign.
EXTRA = "äöüßÄÖÜ€°‘’“”"
DESCENDERS = set("gjpqy")


def test_every_printable_ascii_character_has_a_glyph():
    glyphs = gfx.big_glyphs()
    missing = [ch for ch in string.printable if ch not in glyphs and ch not in "\t\n\r\x0b\x0c"]
    assert not missing


@pytest.mark.parametrize("ch", list(EXTRA))
def test_phone_extras_have_a_glyph(ch):
    assert ch in gfx.big_glyphs()


def test_every_glyph_is_rectangular_and_inside_the_display():
    for ch, (top, rows) in gfx.big_glyphs().items():
        assert len({len(r) for r in rows}) == 1, repr(ch)
        assert set("".join(rows)) <= {"#", "."}, repr(ch)
        assert 0 <= top and top + len(rows) <= gfx.H, repr(ch)


def test_capitals_and_digits_stay_on_rows_1_to_9():
    for ch in string.ascii_uppercase + string.digits:
        top, rows = gfx.big_glyphs()[ch]
        assert (top, len(rows)) == (1, 9), ch


def test_only_descenders_and_low_punctuation_reach_row_10():
    reach = {ch for ch, (top, rows) in gfx.big_glyphs().items()
             if top + len(rows) == gfx.H and "#" in rows[-1]}
    assert DESCENDERS <= reach
    assert reach <= DESCENDERS | set(",;_")


def test_lowercase_letters_sit_below_the_cap_line():
    for ch in "acemnorsuvwxz":
        top, rows = gfx.big_glyphs()[ch]
        lit = [top + i for i, r in enumerate(rows) if "#" in r]
        assert min(lit) >= 4 and max(lit) == 9, ch


def test_lowercase_differs_from_capitals():
    for lower in string.ascii_lowercase:
        assert gfx.big_glyphs()[lower] != gfx.big_glyphs()[lower.upper()], lower


def test_text_keeps_the_case_it_is_given():
    assert gfx.text("Party").px != gfx.text("PARTY").px
    assert gfx.text("ab").w == len(gfx.big_glyphs()["a"][1][0]) + 1 + len(gfx.big_glyphs()["b"][1][0])


def test_small_font_still_upper_cases():
    assert gfx.text("z", small=True).px == gfx.text("Z", small=True).px


def test_emoji_art_fits_the_badge_and_has_its_own_names():
    assert len(gfx.EMOJI_ART) >= 15
    assert not set(gfx.EMOJI_ART) & set(gfx.SPR)
    for name, rows in gfx.EMOJI_ART.items():
        assert 4 <= len(rows) <= gfx.H, name
        assert len({len(r) for r in rows}) == 1, name
        assert len(rows[0]) <= 11, name
        assert "#" in rows[0] and "#" in rows[-1], name
