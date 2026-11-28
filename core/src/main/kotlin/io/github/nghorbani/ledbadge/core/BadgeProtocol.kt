package io.github.nghorbani.ledbadge.core

/** Fixed facts of the 11x44 USB badge protocol (USB 0416:5020). */
object BadgeProtocol {
    const val VENDOR_ID = 0x0416
    const val PRODUCT_ID = 0x5020

    /** Every transfer is a sequence of 64-byte HID output reports. */
    const val BLOCK_SIZE = 64

    /** Header plus all bank bitmaps must fit into the badge's 8192 bytes. */
    const val MAX_BYTES = 8192

    /** The header starts with the ASCII bytes "wang". */
    val MAGIC = byteArrayOf(0x77, 0x61, 0x6E, 0x67)
}

/** Splits a complete protocol buffer into the 64-byte blocks that go over USB. */
object BadgeBlocks {
    fun split(buffer: ByteArray): List<ByteArray> {
        require(buffer.size >= BadgeProtocol.BLOCK_SIZE && buffer.copyOfRange(0, 4).contentEquals(BadgeProtocol.MAGIC)) {
            "not a badge buffer: missing header"
        }
        require(buffer.size % BadgeProtocol.BLOCK_SIZE == 0) {
            "buffer of ${buffer.size} bytes is not made of ${BadgeProtocol.BLOCK_SIZE}-byte blocks"
        }
        require(buffer.size <= BadgeProtocol.MAX_BYTES) {
            "buffer of ${buffer.size} bytes is over the badge limit of ${BadgeProtocol.MAX_BYTES}"
        }
        return (0 until buffer.size / BadgeProtocol.BLOCK_SIZE).map { i ->
            buffer.copyOfRange(i * BadgeProtocol.BLOCK_SIZE, (i + 1) * BadgeProtocol.BLOCK_SIZE)
        }
    }
}
