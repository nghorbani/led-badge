package io.github.nghorbani.ledbadge.ui

private val SHORTCODE = Regex(":([a-z0-9_]{1,32}):")
private val SPACES = Regex(" {2,}")

/** [text] as TalkBack should read it: each `:beer_mug:` becomes "beer mug". */
fun spoken(text: String): String =
    text.replace(SHORTCODE) { " " + it.groupValues[1].replace('_', ' ') + " " }.replace(SPACES, " ").trim()
