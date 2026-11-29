package io.github.nghorbani.ledbadge.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Why a name cannot name a new own sprite. */
enum class SpriteNameProblem { EMPTY, CHARACTERS, TOO_LONG, TAKEN }

/** The rules every own sprite keeps: a shortcode name, 11 rows and 1 to [MAX_WIDTH] columns. */
object SpriteRules {
    const val MAX_NAME = 32
    const val MAX_WIDTH = 256

    /** The characters of a shortcode name, as a regex character class body; [TextLayout] reads shortcodes with it. */
    const val NAME_CHARS = "a-z0-9_"
    private val NAME = Regex("[$NAME_CHARS]+")

    /** Null when [name] can name a new sprite, else why not; [taken] holds the names in use, built-in and own. */
    fun nameProblem(name: String, taken: Set<String>): SpriteNameProblem? = when {
        name.isEmpty() -> SpriteNameProblem.EMPTY
        !NAME.matches(name) -> SpriteNameProblem.CHARACTERS
        name.length > MAX_NAME -> SpriteNameProblem.TOO_LONG
        name in taken -> SpriteNameProblem.TAKEN
        else -> null
    }

    fun fits(image: Bitmap1): Boolean = image.width in 1..MAX_WIDTH

    /**
     * [base] when no sprite has it, else the first of `base_2`, `base_3`, ... that is free, with
     * [base] cut so the name stays within [MAX_NAME] characters.
     */
    fun freeName(base: String, taken: Set<String>): String {
        if (base !in taken && base.length <= MAX_NAME) return base
        return generateSequence(2) { it + 1 }
            .map { n -> "_$n".let { suffix -> base.take(MAX_NAME - suffix.length) + suffix } }
            .first { it !in taken }
    }
}

/**
 * Whether a message of [project] shows the sprite [name] through its `:name:` shortcode, read the way
 * the badge's text is laid out (so `::name::` counts and `:name_2:` does not).
 */
fun TextLayout.showsSprite(project: Project, name: String): Boolean =
    project.banks.any { bank -> bank.messages.any { message -> layout(message).items.any { it is LaidItem.Sprite && it.name == name } } }

/** The own-sprite library file: `{"version": 1, "sprites": {"name": {"rows": ["#..", ...]}}}`. */
object SpriteLibraryJson {
    private const val VERSION = 1
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
        prettyPrintIndent = " "
    }

    /** A library file holding [entries] (name to rows) exactly as given. */
    fun encodeStored(entries: Map<String, List<String>>): String =
        json.encodeToString(LibraryFile.serializer(), LibraryFile(VERSION, entries.mapValues { (_, rows) -> LibrarySprite(rows) }))

    /**
     * Every entry in [text] as stored, usable or not, so a save can keep the ones this version leaves
     * out. Throws (an [IllegalArgumentException]) when [text] is not a library at all.
     */
    fun stored(text: String): Map<String, List<String>> =
        json.decodeFromString(LibraryFile.serializer(), text).sprites.mapValues { (_, sprite) -> sprite.rows }

    /**
     * The sprites among [entries]. An entry with a bad name, a [builtIn] name, a width outside the
     * rules or rows other than 11 rows of '#' and '.' is left out, so the rest still loads.
     */
    fun usable(entries: Map<String, List<String>>, builtIn: Set<String>): Map<String, Bitmap1> =
        entries.entries.mapNotNull { (name, rows) ->
            val width = rows.firstOrNull()?.length ?: 0
            // The width is checked before any image is made, so an overlong stored row costs nothing.
            val fine = SpriteRules.nameProblem(name, builtIn) == null && width in 1..SpriteRules.MAX_WIDTH &&
                rows.size == Bitmap1.HEIGHT && rows.all { row -> row.length == width && row.all { it == '#' || it == '.' } }
            if (fine) name to Bitmap1.fromRows(rows, width = width) else null
        }.toMap()
}

@Serializable
private class LibraryFile(val version: Int, val sprites: Map<String, LibrarySprite>)

@Serializable
private class LibrarySprite(val rows: List<String>)
