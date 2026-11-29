package io.github.nghorbani.ledbadge.core

import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap
import java.util.regex.Pattern

/**
 * Draws a character the badge font and the emoji drawings lack, with the phone's own font. The
 * Android app supplies one; [NONE] draws nothing, and the layout then shows a box.
 */
fun interface GlyphRasterizer {
    /** [emoji] is true for emoji clusters (drawn 11 px tall) and false for letters (9 px). */
    fun rasterize(cluster: String, emoji: Boolean): Bitmap1?

    companion object {
        val NONE = GlyphRasterizer { _, _ -> null }
    }
}

/** One item of laid-out text, covering [start] until [end] (exclusive) of the normalised text. */
sealed class LaidItem(val start: Int, val end: Int, val bitmap: Bitmap1) {
    class Glyph(start: Int, end: Int, bitmap: Bitmap1, val text: String) : LaidItem(start, end, bitmap)

    /** A `:name:` shortcode of a known sprite. */
    class Sprite(start: Int, end: Int, bitmap: Bitmap1, val name: String) : LaidItem(start, end, bitmap)

    /** A phone emoji shown with a badge drawing. */
    class Emoji(start: Int, end: Int, bitmap: Bitmap1, val text: String, val sprite: String) : LaidItem(start, end, bitmap)

    /** A character drawn by the phone font (or a box without one); it may look rough on the badge. */
    class Fallback(start: Int, end: Int, bitmap: Bitmap1, val text: String) : LaidItem(start, end, bitmap)
}

/** A `:name:` that looks like a shortcode but names no sprite; it is shown as plain text. */
data class UnknownShortcode(val start: Int, val end: Int, val name: String)

/** Laid-out text: its items, its width in pixels and the shortcodes that matched no sprite. */
class LaidText(val text: String, val items: List<LaidItem>, val width: Int, val unknownShortcodes: List<UnknownShortcode>)

/**
 * Turns a message into badge pixels. The text is NFC-normalised first and split into clusters (a
 * base character with its combining marks, variation selectors, skin tones and zero-width-joined
 * parts; two regional indicators make one flag). Each cluster is, in this order: a known `:name:`
 * shortcode, a phone emoji with a badge drawing (looked up whole, then by its first character), a
 * font glyph, or a phone-font fallback. Items sit [BadgeAssets.spacing] pixels apart.
 */
class TextLayout(private val assets: BadgeAssets, private val rasterizer: GlyphRasterizer) {
    // Shared by every caller; the app lays out text on more than one thread.
    private val fallbacks = ConcurrentHashMap<String, Bitmap1>()

    fun layout(raw: String): LaidText {
        val text = normalise(raw)
        val items = ArrayList<LaidItem>()
        val unknown = ArrayList<UnknownShortcode>()
        val clusters = Clusters.split(text)
        val shortcode = SHORTCODE.matcher(text)
        var k = 0
        while (k < clusters.size) {
            val cluster = clusters[k]
            if (cluster.text == ":" && shortcode.region(cluster.start, text.length).lookingAt()) {
                val name = shortcode.group(1)
                val sprite = assets.sprites[name]
                if (sprite != null) {
                    items += LaidItem.Sprite(cluster.start, shortcode.end(), sprite, name)
                    while (k < clusters.size && clusters[k].start < shortcode.end()) k++
                    continue
                }
                unknown += UnknownShortcode(cluster.start, shortcode.end(), name)
            }
            items += item(cluster)
            k++
        }
        val width = items.sumOf { it.bitmap.width } + assets.spacing * (items.size - 1).coerceAtLeast(0)
        return LaidText(text, items, width, unknown)
    }

    fun render(laid: LaidText): Bitmap1 {
        val out = Bitmap1(laid.width)
        var x = 0
        for (item in laid.items) {
            out.paste(item.bitmap, x)
            x += item.bitmap.width + assets.spacing
        }
        return out
    }

    private fun item(cluster: Cluster): LaidItem {
        val points = cluster.text.codePoints().filter { !isSelector(it) && !isSkinTone(it) }.toArray()
        val key = String(points, 0, points.size)
        val sprite = assets.emoji[key] ?: points.firstOrNull()?.let { assets.emoji[String(Character.toChars(it))] }
        if (sprite != null) {
            val bitmap = assets.sprites[sprite]
            if (bitmap != null) return LaidItem.Emoji(cluster.start, cluster.end, bitmap, cluster.text, sprite)
        }
        assets.glyphs[cluster.text]?.let { return LaidItem.Glyph(cluster.start, cluster.end, it.bitmap, cluster.text) }
        val bitmap = fallbacks.getOrPut(cluster.text) {
            rasterizer.rasterize(cluster.text, Clusters.isEmoji(cluster.text)) ?: MISSING
        }
        return LaidItem.Fallback(cluster.start, cluster.end, bitmap, cluster.text)
    }

    companion object {
        /** A shortcode: a colon, a sprite name of 1 to 32 lowercase letters, digits or underscores, a colon. */
        const val SHORTCODE_PATTERN = ":([${SpriteRules.NAME_CHARS}]{1,${SpriteRules.MAX_NAME}}):"

        private val SHORTCODE: Pattern = Pattern.compile(SHORTCODE_PATTERN)

        /** What a character with no glyph and no phone font looks like: an empty box. */
        private val MISSING = Bitmap1.fromRows(listOf("#####") + List(7) { "#...#" } + listOf("#####"), top = 1)

        /** No-break space, figure space and narrow no-break space: not whitespace to Java. */
        private const val NO_BREAK_SPACES = "\u00A0\u2007\u202F"

        /** NFC, and every kind of space as a plain space. Positions refer to this text. */
        fun normalise(text: String): String {
            val nfc = Normalizer.normalize(text, Normalizer.Form.NFC)
            return String(CharArray(nfc.length) { i ->
                val c = nfc[i]
                if (Character.isWhitespace(c) || c in NO_BREAK_SPACES) ' ' else c
            })
        }

        private fun isSelector(cp: Int) = cp in 0xFE00..0xFE0F || cp in 0xE0100..0xE01EF

        private fun isSkinTone(cp: Int) = cp in 0x1F3FB..0x1F3FF
    }
}

/** A user-perceived character of the normalised text. */
data class Cluster(val text: String, val start: Int, val end: Int)

/** Splits text into the clusters [TextLayout] draws one by one. */
object Clusters {
    private const val ZWJ = 0x200D

    fun split(text: String): List<Cluster> {
        val out = ArrayList<Cluster>()
        var i = 0
        while (i < text.length) {
            val first = text.codePointAt(i)
            var j = i + Character.charCount(first)
            if (isRegional(first) && j < text.length && isRegional(text.codePointAt(j))) {
                j += Character.charCount(text.codePointAt(j))
            }
            while (j < text.length) {
                val cp = text.codePointAt(j)
                when {
                    isExtend(cp) -> j += Character.charCount(cp)
                    cp == ZWJ -> {
                        j += 1
                        if (j < text.length) j += Character.charCount(text.codePointAt(j))
                    }
                    else -> break
                }
            }
            out += Cluster(text.substring(i, j), i, j)
            i = j
        }
        return out
    }

    /** True for clusters the phone draws as emoji: pictographs, flags, keycaps and joined sequences. */
    fun isEmoji(cluster: String): Boolean = cluster.codePoints().anyMatch { cp ->
        cp in 0x1F000..0x1FAFF || cp in 0x2190..0x21FF || cp in 0x2300..0x23FF || cp in 0x2600..0x27BF ||
            cp in 0x2B00..0x2BFF || cp == 0xFE0F || cp == ZWJ || cp == 0x20E3
    }

    private fun isRegional(cp: Int) = cp in 0x1F1E6..0x1F1FF

    private fun isExtend(cp: Int): Boolean {
        val type = Character.getType(cp)
        return type == Character.NON_SPACING_MARK.toInt() || type == Character.ENCLOSING_MARK.toInt() ||
            type == Character.COMBINING_SPACING_MARK.toInt() || cp in 0xFE00..0xFE0F || cp in 0x1F3FB..0x1F3FF ||
            cp in 0xE0020..0xE007F || cp in 0xE0100..0xE01EF
    }
}
