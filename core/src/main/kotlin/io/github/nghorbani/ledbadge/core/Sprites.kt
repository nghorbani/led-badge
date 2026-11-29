package io.github.nghorbani.ledbadge.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Why a name cannot name a new own sprite. */
enum class SpriteNameProblem { EMPTY, CHARACTERS, TOO_LONG, TAKEN }

/** The rules every own sprite keeps: a shortcode name, 11 rows and 1 to [MAX_WIDTH] columns. */
object SpriteRules {
    const val MAX_NAME = 32
    const val MAX_WIDTH = 256
    private val NAME = Regex("[a-z0-9_]+")

    /** Null when [name] can name a new sprite, else why not; [taken] holds the names in use, built-in and own. */
    fun nameProblem(name: String, taken: Set<String>): SpriteNameProblem? = when {
        name.isEmpty() -> SpriteNameProblem.EMPTY
        !NAME.matches(name) -> SpriteNameProblem.CHARACTERS
        name.length > MAX_NAME -> SpriteNameProblem.TOO_LONG
        name in taken -> SpriteNameProblem.TAKEN
        else -> null
    }

    fun fits(image: Bitmap1): Boolean = image.width in 1..MAX_WIDTH
}

/** The own-sprite library file: `{"version": 1, "sprites": {"name": {"rows": ["#..", ...]}}}`. */
object SpriteLibraryJson {
    private const val VERSION = 1
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
        prettyPrintIndent = " "
    }

    fun encode(sprites: Map<String, Bitmap1>): String = encodeStored(sprites.mapValues { (_, image) -> image.rows() })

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
            val fine = SpriteRules.nameProblem(name, builtIn) == null && rows.size == Bitmap1.HEIGHT &&
                rows.all { row -> row.length == width && row.all { it == '#' || it == '.' } }
            val image = if (fine) Bitmap1.fromRows(rows, width = width) else null
            image?.takeIf(SpriteRules::fits)?.let { name to it }
        }.toMap()

    /** The usable sprites in [text]; throws when [text] is not a library at all. */
    fun decode(text: String, builtIn: Set<String>): Map<String, Bitmap1> = usable(stored(text), builtIn)
}

@Serializable
private class LibraryFile(val version: Int, val sprites: Map<String, LibrarySprite>)

@Serializable
private class LibrarySprite(val rows: List<String>)
