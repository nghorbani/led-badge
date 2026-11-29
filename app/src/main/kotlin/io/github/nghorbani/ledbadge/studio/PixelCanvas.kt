package io.github.nghorbani.ledbadge.studio

import io.github.nghorbani.ledbadge.core.Bitmap1
import io.github.nghorbani.ledbadge.core.SpriteRules
import kotlin.math.abs

/**
 * A drawing in the pixel editor with its undo and redo history. Every edit returns a new canvas; a
 * stroke ([begin], then [paint] for each cell the finger crosses) undoes as one step.
 */
class PixelCanvas private constructor(
    private val current: Bitmap1,
    private val undos: List<Bitmap1>,
    private val redos: List<Bitmap1>,
) {
    constructor(image: Bitmap1 = Bitmap1(NEW_WIDTH)) : this(copy(image), emptyList(), emptyList())

    /** The drawing; a copy, so changing it changes nothing here. */
    val image: Bitmap1 get() = copy(current)

    val canUndo: Boolean get() = undos.isNotEmpty()
    val canRedo: Boolean get() = redos.isNotEmpty()

    /** Starts a stroke: the drawing as it is now becomes one undo step. */
    fun begin(): PixelCanvas = PixelCanvas(current, (undos + current).takeLast(HISTORY), emptyList())

    /** Lights ([on]) or darkens the cell at [x], [y] without a new undo step; outside the grid, nothing. */
    fun paint(x: Int, y: Int, on: Boolean): PixelCanvas {
        if (x !in 0 until current.width || y !in 0 until Bitmap1.HEIGHT || current[x, y] == on) return this
        val next = copy(current).also { it[x, y] = on }
        return PixelCanvas(next, undos, redos)
    }

    /** Paints every cell on the straight line from [x0], [y0] to [x1], [y1], as a finger moving fast between two touches does. */
    fun line(x0: Int, y0: Int, x1: Int, y1: Int, on: Boolean): PixelCanvas {
        // Bresenham: every step moves one cell across, down or both, so the line has no gaps.
        val dx = abs(x1 - x0)
        val dy = -abs(y1 - y0)
        val sx = if (x0 < x1) 1 else -1
        val sy = if (y0 < y1) 1 else -1
        var err = dx + dy
        var x = x0
        var y = y0
        var out = this
        while (true) {
            out = out.paint(x, y, on)
            if (x == x1 && y == y1) return out
            val e2 = 2 * err
            if (e2 >= dy) {
                err += dy
                x += sx
            }
            if (e2 <= dx) {
                err += dx
                y += sy
            }
        }
    }

    /** Moves every light [dx] columns right and [dy] rows down; lights that leave the grid are lost. */
    fun shift(dx: Int, dy: Int): PixelCanvas = edit(current.width) { x, y -> lit(x - dx, y - dy) }

    /** Flips the drawing left to right. */
    fun mirror(): PixelCanvas = edit(current.width) { x, y -> lit(current.width - 1 - x, y) }

    fun invert(): PixelCanvas = edit(current.width) { x, y -> !lit(x, y) }

    /** One column more on the right, up to [SpriteRules.MAX_WIDTH]. */
    fun widen(): PixelCanvas = if (current.width >= SpriteRules.MAX_WIDTH) this else edit(current.width + 1) { x, y -> lit(x, y) }

    /** One column less on the right, down to one. */
    fun narrow(): PixelCanvas = if (current.width <= 1) this else edit(current.width - 1) { x, y -> lit(x, y) }

    fun clear(): PixelCanvas = edit(current.width) { _, _ -> false }

    fun undo(): PixelCanvas =
        if (undos.isEmpty()) this else PixelCanvas(undos.last(), undos.dropLast(1), redos + current)

    fun redo(): PixelCanvas =
        if (redos.isEmpty()) this else PixelCanvas(redos.last(), (undos + current).takeLast(HISTORY), redos.dropLast(1))

    private fun lit(x: Int, y: Int) = x in 0 until current.width && y in 0 until Bitmap1.HEIGHT && current[x, y]

    /**
     * One undo step: a new drawing [width] wide whose cell x, y is lit when [cell] says so. A tool that
     * changes nothing (Clear on a dark drawing) keeps the canvas and its history as they are.
     */
    private fun edit(width: Int, cell: (Int, Int) -> Boolean): PixelCanvas {
        val next = Bitmap1(width)
        for (y in 0 until Bitmap1.HEIGHT) for (x in 0 until width) next[x, y] = cell(x, y)
        if (next == current) return this
        return PixelCanvas(next, (undos + current).takeLast(HISTORY), emptyList())
    }

    companion object {
        /** A new drawing starts square, as wide as the badge is tall. */
        const val NEW_WIDTH = Bitmap1.HEIGHT

        /** Undo steps kept. */
        const val HISTORY = 100

        private fun copy(image: Bitmap1, width: Int = image.width) = Bitmap1.fromRows(image.rows(), width = width)
    }
}
