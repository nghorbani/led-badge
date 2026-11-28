package io.github.nghorbani.ledbadge.core

import java.io.File
import java.time.LocalDateTime
import javax.imageio.ImageIO

/** Paths and readers for the shared fixtures in the repo's `fixtures/` folder. */
object Fixtures {
    val dir: File = File(requireNotNull(System.getProperty("fixtures.dir")) { "fixtures.dir is not set" })

    fun goldenBuffer(set: String): ByteArray = File(dir, "golden/$set/badge.bin").readBytes()

    /** The date a golden buffer was built with (header bytes 38..43). */
    fun goldenDate(set: String): LocalDateTime {
        val b = goldenBuffer(set)
        return LocalDateTime.of(2000 + b[38], b[39].toInt(), b[40].toInt(), b[41].toInt(), b[42].toInt(), b[43].toInt())
    }

    /** A golden bank image as '#'/'.' rows: one image pixel per LED, lit when brighter than half. */
    fun goldenRows(set: String, bank: Int): List<String> {
        val img = ImageIO.read(File(dir, "golden/$set/slot$bank.png"))
        return (0 until img.height).map { y ->
            buildString {
                for (x in 0 until img.width) {
                    val rgb = img.getRGB(x, y)
                    val luma = 0.299 * (rgb shr 16 and 0xFF) + 0.587 * (rgb shr 8 and 0xFF) + 0.114 * (rgb and 0xFF)
                    append(if (luma > 127) '#' else '.')
                }
            }
        }
    }
}
