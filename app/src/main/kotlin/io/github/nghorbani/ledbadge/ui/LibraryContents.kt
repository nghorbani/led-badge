package io.github.nghorbani.ledbadge.ui

import io.github.nghorbani.ledbadge.core.BadgeAssets

/**
 * What the library screen lists: the built-in drawings a phone emoji turns into ([badgeEmojis]), the
 * other built-ins, and the own sprites in the order they were made.
 */
data class LibraryContents(val badgeEmojis: List<EmojiChoice>, val builtIns: List<EmojiChoice>, val own: List<EmojiChoice>) {
    companion object {
        val EMPTY = LibraryContents(emptyList(), emptyList(), emptyList())

        /** The drawings of [assets], sorted by whether [builtIn] names them and whether an emoji draws them. */
        fun of(assets: BadgeAssets, builtIn: Set<String>): LibraryContents {
            val (theirs, own) = EmojiChoice.all(assets).partition { it.name in builtIn }
            val (emoji, plain) = theirs.partition { it.emoji != null }
            return LibraryContents(emoji, plain, own)
        }
    }
}
