"""The contact sheet shows every glyph and every sprite for a review by eye."""

from badge import gfx, preview


def test_contact_sheet_shows_every_glyph_and_sprite():
    img, items = preview.contact_sheet()
    assert set(items) == set(gfx.big_glyphs()) | set(gfx.SPR) | set(gfx.EMOJI_ART)
    assert len(items) == len(set(items))
    width, height = img.size
    assert width == preview.SHEET_W * preview.P
    assert height % (gfx.H * preview.P) == 0 and height > 0
