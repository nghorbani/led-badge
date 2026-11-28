package io.github.nghorbani.ledbadge.core

/** A one-bit image as tall as the badge (11 rows) and [width] columns wide. */
class Bitmap1(val width: Int) {
    init {
        require(width >= 0) { "width must not be negative, got $width" }
    }

    private val bits = BooleanArray(width * HEIGHT)

    operator fun get(x: Int, y: Int): Boolean = bits[y * width + x]

    operator fun set(x: Int, y: Int, on: Boolean) {
        bits[y * width + x] = on
    }

    /** Lights every pixel that is lit in [other], with [other]'s left edge at column [x]. */
    fun paste(other: Bitmap1, x: Int): Bitmap1 {
        for (y in 0 until HEIGHT) {
            for (c in 0 until other.width) {
                val xx = x + c
                if (xx in 0 until width && other[c, y]) this[xx, y] = true
            }
        }
        return this
    }

    /** The image as '#' (lit) and '.' (dark) rows, top to bottom. */
    fun rows(): List<String> = (0 until HEIGHT).map { y ->
        String(CharArray(width) { x -> if (this[x, y]) '#' else '.' })
    }

    override fun equals(other: Any?) = other is Bitmap1 && other.width == width && other.bits.contentEquals(bits)

    override fun hashCode() = 31 * width + bits.contentHashCode()

    override fun toString() = "Bitmap1($width)\n" + rows().joinToString("\n")

    companion object {
        const val HEIGHT = BadgeLimits.ROWS

        /** Draws '#'/'.' rows with their top row on display row [top]; rows outside the display are dropped. */
        fun fromRows(rows: List<String>, top: Int = 0, width: Int = rows.maxOfOrNull { it.length } ?: 0): Bitmap1 {
            val out = Bitmap1(width)
            rows.forEachIndexed { r, line ->
                val y = top + r
                if (y in 0 until HEIGHT) {
                    line.forEachIndexed { x, ch -> if (ch == '#' && x < width) out[x, y] = true }
                }
            }
            return out
        }
    }
}
