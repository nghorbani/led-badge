package io.github.nghorbani.ledbadge.core

import java.security.MessageDigest
import java.time.LocalDateTime

/** Bitmap to bytes: per 8-px column block, 11 bytes (one per row), leftmost pixel in the high bit. */
object Encoder {
    fun byteColumns(width: Int) = (width + 7) / 8

    fun encode(bitmap: Bitmap1): ByteArray {
        val cols = byteColumns(bitmap.width)
        val out = ByteArray(cols * Bitmap1.HEIGHT)
        for (c in 0 until cols) {
            for (r in 0 until Bitmap1.HEIGHT) {
                var b = 0
                for (bit in 0 until 8) {
                    val x = 8 * c + bit
                    if (x < bitmap.width && bitmap[x, r]) b = b or (1 shl (7 - bit))
                }
                out[c * Bitmap1.HEIGHT + r] = b.toByte()
            }
        }
        return out
    }
}

/**
 * The 64-byte header: magic "wang", brightness (byte 5), blink and border bits (6, 7; bit 0 =
 * bank 1), 16 * (speed - 1) + mode per bank (8..15), big-endian lengths in byte-columns (16..31),
 * the date (38..43); every other byte is zero.
 */
object Header {
    fun build(
        lengths: List<Int>,
        modes: List<Int>,
        speeds: List<Int>,
        blink: List<Boolean>,
        border: List<Boolean>,
        brightness: Int,
        now: LocalDateTime,
    ): ByteArray {
        val banks = BadgeLimits.BANKS
        for ((name, values) in listOf("lengths" to lengths, "modes" to modes, "speeds" to speeds, "blink" to blink, "border" to border)) {
            require(values.size == banks) { "$name needs $banks banks, got ${values.size}" }
        }
        val level = requireNotNull(BadgeLimits.BRIGHTNESS_BYTE[brightness]) {
            "brightness must be one of ${BadgeLimits.BRIGHTNESS} %, got $brightness"
        }
        val head = ByteArray(BadgeLimits.HEADER_BYTES)
        BadgeProtocol.MAGIC.copyInto(head)
        head[5] = level.toByte()
        var blinkBits = 0
        var borderBits = 0
        for (i in 0 until banks) {
            require(modes[i] in BankMode.ALL) { "bank ${i + 1}: mode must be 0..8, got ${modes[i]}" }
            require(speeds[i] in BadgeLimits.SPEEDS) { "bank ${i + 1}: speed must be 1..8, got ${speeds[i]}" }
            require(lengths[i] in 0..0xFFFF) { "bank ${i + 1}: length ${lengths[i]} does not fit two bytes" }
            if (blink[i]) blinkBits = blinkBits or (1 shl i)
            if (border[i]) borderBits = borderBits or (1 shl i)
            head[8 + i] = (16 * (speeds[i] - 1) + modes[i]).toByte()
            head[16 + 2 * i] = (lengths[i] shr 8).toByte()
            head[17 + 2 * i] = lengths[i].toByte()
        }
        head[6] = blinkBits.toByte()
        head[7] = borderBits.toByte()
        // The badge keeps the year in one byte; a phone with a wrong clock still sends.
        val year = (now.year - 2000).coerceIn(0, 255)
        val date = intArrayOf(year, now.monthValue, now.dayOfMonth, now.hour, now.minute, now.second)
        date.forEachIndexed { i, v -> head[38 + i] = v.toByte() }
        return head
    }
}

/** How much of the badge's memory a project uses. */
data class Budget(val byteColumns: List<Int>, val frames: List<Int>) {
    val totalByteColumns = byteColumns.sum()
    val overBy = (totalByteColumns - MAX_BYTE_COLUMNS).coerceAtLeast(0)
    val banksOverFrames = frames.indices.filter { frames[it] > BadgeLimits.MAX_FRAMES }
    val fits = overBy == 0 && banksOverFrames.isEmpty()

    companion object {
        const val MAX_BYTE_COLUMNS = BadgeLimits.MAX_BYTE_COLUMNS

        /** No bank can be wider than the whole memory: 738 byte-columns of 8 px. */
        const val MAX_BANK_PX = MAX_BYTE_COLUMNS * 8
    }
}

/** A project turned into the badge's buffer, or the reason it does not fit. */
sealed interface Compiled {
    val budget: Budget

    class Ready(val buffer: ByteArray, override val budget: Budget) : Compiled {
        /**
         * SHA-256 of the buffer with the date bytes (38..43) zeroed: two sends of the same content
         * have the same key, whatever the time.
         */
        val contentKey: String by lazy {
            val undated = buffer.copyOf().also { it.fill(0, 38, 44) }
            MessageDigest.getInstance("SHA-256").digest(undated).joinToString("") { "%02x".format(it.toInt() and 0xFF) }
        }
    }

    class TooLarge(override val budget: Budget) : Compiled
}

/** Renders, measures and encodes a whole project into the buffer the badge takes. */
class ProjectCompiler(private val renderer: BankRenderer) {

    /** The memory budget alone, for a live meter: measures every bank without drawing it. */
    fun budget(project: Project): Budget = Budget(
        byteColumns = project.banks.map { Encoder.byteColumns(renderer.measure(it)) },
        frames = frameCounts(project),
    )

    private fun frameCounts(project: Project) = project.banks.map { if (it.mode == BankMode.ANIMATION) it.frames.size else 0 }

    fun compile(project: Project, now: LocalDateTime): Compiled {
        require(project.banks.size == BadgeLimits.BANKS) { "a project has ${BadgeLimits.BANKS} banks, got ${project.banks.size}" }
        // One layout per bank: a drawn bank gives its width; only a bank too wide to draw is measured.
        val bitmaps = project.banks.map { renderer.render(it) }
        val budget = Budget(
            byteColumns = project.banks.mapIndexed { i, bank -> Encoder.byteColumns(bitmaps[i]?.width ?: renderer.measure(bank)) },
            frames = frameCounts(project),
        )
        if (!budget.fits) return Compiled.TooLarge(budget)
        val data = bitmaps.map { Encoder.encode(checkNotNull(it)) }
        val head = Header.build(
            lengths = budget.byteColumns,
            modes = project.banks.map { it.mode },
            speeds = project.banks.map { it.speed },
            blink = project.banks.map { it.blink },
            border = project.banks.map { it.border },
            brightness = project.brightness,
            now = now,
        )
        val size = BadgeLimits.HEADER_BYTES + data.sumOf { it.size }
        val padded = (size + BadgeProtocol.BLOCK_SIZE - 1) / BadgeProtocol.BLOCK_SIZE * BadgeProtocol.BLOCK_SIZE
        val buffer = ByteArray(padded)
        head.copyInto(buffer)
        var at = BadgeLimits.HEADER_BYTES
        for (bytes in data) {
            bytes.copyInto(buffer, at)
            at += bytes.size
        }
        return Compiled.Ready(buffer, budget)
    }
}
