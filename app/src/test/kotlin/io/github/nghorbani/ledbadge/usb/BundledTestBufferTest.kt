package io.github.nghorbani.ledbadge.usb

import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Test

class BundledTestBufferTest {
    @Test
    fun bundledSetAIsTheGoldenBuffer() {
        val bundled = File(System.getProperty("assets.dir"), "diag/setA.bin").readBytes()
        val golden = File(System.getProperty("fixtures.dir"), "golden/A/badge.bin").readBytes()
        assertArrayEquals(golden, bundled)
    }
}
