package io.github.nghorbani.ledbadge.core

/** A rate the previews use, and whether it was measured on the badge or is an estimate. */
data class Rate(val value: Double, val measured: Boolean)

/**
 * What the badge does that its protocol does not say, from the laptop calibration runs of
 * 2026-11-28 (see "Device facts" in the README). Previews built on an estimate say so.
 */
object DeviceFacts {
    /** Columns the display shows; a 48-px frame is wider. */
    const val VISIBLE_COLUMNS = 44

    /**
     * Columns of a 48-px animation frame that are surely visible. Which four columns the display
     * hides is not settled yet, so the editors shade 0..3 and 44..47.
     */
    val SAFE_FRAME_COLUMNS = 4..43

    // 241 columns timed at speeds 1, 3, 5 and 7; speed 8 was too fast to time well; 2, 4 and 6 are
    // the geometric means of their neighbours.
    private val SCROLL = listOf(
        Rate(5.2, true), Rate(7.5, false), Rate(10.6, true), Rate(14.3, false),
        Rate(19.3, true), Rate(29.7, false), Rate(45.7, true), Rate(95.0, false),
    )

    // Not timed yet (slow at speed 1, fast at 8): the rates the reference driver documents.
    private val FRAMES = listOf(1.2, 1.3, 2.0, 2.4, 2.8, 4.5, 7.5, 15.0).map { Rate(it, false) }

    fun scrollColumnsPerSecond(speed: Int): Rate = SCROLL[checkSpeed(speed) - 1]

    fun framesPerSecond(speed: Int): Rate = FRAMES[checkSpeed(speed) - 1]

    private fun checkSpeed(speed: Int): Int {
        require(speed in BadgeLimits.SPEEDS) { "speed must be 1..8, got $speed" }
        return speed
    }
}
