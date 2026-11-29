package io.github.nghorbani.ledbadge.ui

import io.github.nghorbani.ledbadge.core.TextLayout

private val SHORTCODE = Regex(TextLayout.SHORTCODE_PATTERN)
private val SPACES = Regex(" {2,}")

/** [text] as TalkBack should read it: each `:beer_mug:` becomes "beer mug". */
fun spoken(text: String): String =
    text.replace(SHORTCODE) { " " + it.groupValues[1].replace('_', ' ') + " " }.replace(SPACES, " ").trim()
