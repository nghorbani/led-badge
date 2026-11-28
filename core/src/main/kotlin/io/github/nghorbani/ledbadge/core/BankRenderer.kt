package io.github.nghorbani.ledbadge.core

/**
 * The bitmap a bank sends. Animation banks send their frames side by side; scrolling banks send
 * their messages as one strip with [BadgeLimits.SCROLL_GAP] blank columns between them; still,
 * drop, curtain and laser send only the first message, centred in one [BadgeLimits.FRAME_WIDTH]
 * frame (or as it is when it is wider than the frame).
 */
class BankRenderer(private val layout: TextLayout) {

    /** The bank's width in pixels, measured without drawing it. */
    fun measure(bank: Bank): Int = when {
        bank.mode == BankMode.ANIMATION -> bank.frames.sumOf { frameWidth(it) }
        bank.mode in BankMode.SCROLL -> {
            val widths = bank.messages.map { layout.layout(it).width }
            widths.sum() + BadgeLimits.SCROLL_GAP * (widths.size - 1).coerceAtLeast(0)
        }
        bank.messages.isEmpty() -> 0
        else -> layout.layout(bank.messages.first()).width.coerceAtLeast(BadgeLimits.FRAME_WIDTH)
    }

    /** The bank's bitmap, or null when it is wider than the badge's whole memory ([Budget.MAX_BANK_PX]). */
    fun render(bank: Bank): Bitmap1? {
        val width = measure(bank)
        if (width > Budget.MAX_BANK_PX) return null
        val out = Bitmap1(width)
        when {
            bank.mode == BankMode.ANIMATION -> {
                var x = 0
                for (frame in bank.frames) {
                    out.paste(Bitmap1.fromRows(frame.rows), x)
                    x += frameWidth(frame)
                }
            }
            bank.mode in BankMode.SCROLL -> {
                var x = 0
                for (message in bank.messages) {
                    val strip = layout.render(layout.layout(message))
                    out.paste(strip, x)
                    x += strip.width + BadgeLimits.SCROLL_GAP
                }
            }
            bank.messages.isNotEmpty() -> {
                val strip = layout.render(layout.layout(bank.messages.first()))
                out.paste(strip, (width - strip.width) / 2)
            }
        }
        return out
    }

    private fun frameWidth(frame: Frame) = frame.rows.maxOfOrNull { it.length } ?: 0
}
