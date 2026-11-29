package io.github.nghorbani.ledbadge.core

/**
 * The bitmap a bank sends. Animation banks send their frames side by side, each exactly
 * [BadgeLimits.FRAME_WIDTH] columns (shorter rows are padded, longer ones cut); scrolling banks
 * send their messages as one strip with [BadgeLimits.SCROLL_GAP] blank columns between them;
 * still, drop, curtain and laser send only the first message, centred in one frame (or as it is
 * when it is wider than the frame). A mode outside 0..8 is refused.
 */
class BankRenderer(private val layout: TextLayout) {

    /** [text] laid out as the badge draws it, with its phone-font characters and unknown shortcodes. */
    fun laid(text: String): LaidText = layout.layout(text)

    /** The bank's width in pixels, measured without drawing it. */
    fun measure(bank: Bank): Int = width(bank, laidMessages(bank))

    /** The bank's bitmap, or null when it is wider than the badge's whole memory ([Budget.MAX_BANK_PX]). */
    fun render(bank: Bank): Bitmap1? {
        val laid = laidMessages(bank)
        val width = width(bank, laid)
        if (width > Budget.MAX_BANK_PX) return null
        val out = Bitmap1(width)
        if (bank.mode == BankMode.ANIMATION) {
            bank.frames.forEachIndexed { i, frame ->
                out.paste(Bitmap1.fromRows(frame.rows, width = BadgeLimits.FRAME_WIDTH), i * BadgeLimits.FRAME_WIDTH)
            }
            return out
        }
        var x = 0
        for (message in laid) {
            val strip = layout.render(message)
            // A single-message effect centres its one message; a scroll strip runs left to right.
            out.paste(strip, if (bank.mode in BankMode.SCROLL) x else (width - strip.width) / 2)
            x += strip.width + BadgeLimits.SCROLL_GAP
        }
        return out
    }

    /** The messages the bank's mode sends, laid out once: all for scroll, the first for single-message effects. */
    private fun laidMessages(bank: Bank): List<LaidText> = when {
        bank.mode == BankMode.ANIMATION -> emptyList()
        bank.mode in BankMode.SCROLL -> bank.messages.map(layout::layout)
        BankMode.isSingleMessage(bank.mode) -> bank.messages.take(1).map(layout::layout)
        else -> throw IllegalArgumentException("bank mode must be 0..8, got ${bank.mode}")
    }

    /** Counted in Long and capped at [MAX_MEASURED_PX], so a huge bank from a bad file cannot overflow. */
    private fun width(bank: Bank, laid: List<LaidText>): Int {
        val wide: Long = when {
            bank.mode == BankMode.ANIMATION -> bank.frames.size.toLong() * BadgeLimits.FRAME_WIDTH
            bank.mode in BankMode.SCROLL ->
                laid.sumOf { it.width.toLong() } + BadgeLimits.SCROLL_GAP.toLong() * (laid.size - 1).coerceAtLeast(0)
            laid.isEmpty() -> 0
            else -> laid.first().width.coerceAtLeast(BadgeLimits.FRAME_WIDTH).toLong()
        }
        return wide.coerceAtMost(MAX_MEASURED_PX.toLong()).toInt()
    }

    companion object {
        /** Any width above this is reported as this; eight such banks still sum within an Int. */
        const val MAX_MEASURED_PX = Int.MAX_VALUE / BadgeLimits.BANKS / 8 * 8
    }
}
