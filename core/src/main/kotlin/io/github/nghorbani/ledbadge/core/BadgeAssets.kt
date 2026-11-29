package io.github.nghorbani.ledbadge.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A font glyph: '#'/'.' rows drawn from display row [top] down. */
class Glyph(val top: Int, val rows: List<String>) {
    val width: Int = rows.maxOf { it.length }
    val bitmap: Bitmap1 by lazy { Bitmap1.fromRows(rows, top, width) }
}

/**
 * The 5x9 font, the sprites and the map from phone emoji to sprite names, as exported by the
 * Python tools into `core/src/main/resources/badge/`.
 */
class BadgeAssets(
    val glyphs: Map<String, Glyph>,
    val spacing: Int,
    val sprites: Map<String, Bitmap1>,
    val emoji: Map<String, String>,
) {
    /** These assets with [own] sprites after the built-ins; a built-in keeps its name. */
    fun withOwnSprites(own: Map<String, Bitmap1>): BadgeAssets =
        BadgeAssets(glyphs, spacing, sprites + own.filterKeys { it !in sprites }, emoji)

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun load(): BadgeAssets {
            val font = json.decodeFromString(FontFile.serializer(), resource("font5x9.json"))
            val sprites = json.decodeFromString(SpritesFile.serializer(), resource("sprites.json"))
            val emoji = json.decodeFromString(EmojiFile.serializer(), resource("emoji.json"))
            return BadgeAssets(
                glyphs = font.glyphs.mapValues { (_, g) -> Glyph(g.top, g.rows) },
                spacing = font.spacing,
                sprites = sprites.sprites.mapValues { (_, s) -> Bitmap1.fromRows(s.rows) },
                emoji = emoji.emoji,
            )
        }

        /** A bundled preset project: "A" (Party A) or "B" (Party B). */
        fun preset(name: String): Project = ProjectJson.decode(resource("presets/$name.json"))

        private fun resource(path: String): String {
            val stream = requireNotNull(BadgeAssets::class.java.getResourceAsStream("/badge/$path")) {
                "missing resource badge/$path"
            }
            return stream.use { it.readBytes().toString(Charsets.UTF_8) }
        }
    }
}

@Serializable
private class FontFile(val spacing: Int, val glyphs: Map<String, GlyphJson>)

@Serializable
private class GlyphJson(val top: Int, val rows: List<String>)

@Serializable
private class SpritesFile(val sprites: Map<String, SpriteJson>)

@Serializable
private class SpriteJson(val rows: List<String>)

@Serializable
private class EmojiFile(val emoji: Map<String, String>)
