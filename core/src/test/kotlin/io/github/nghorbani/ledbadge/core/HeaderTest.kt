package io.github.nghorbani.ledbadge.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File
import java.time.LocalDateTime

/** The Kotlin header equals the Python header for every vector export.py wrote. */
class HeaderTest {
    private val vectors = Json.parseToJsonElement(File(Fixtures.dir, "header_vectors.json").readText())
        .jsonObject["vectors"]!!.jsonArray.map { it.jsonObject }

    private fun JsonObject.ints(key: String) = this[key]!!.jsonArray.map { it.jsonPrimitive.int }
    private fun JsonObject.bools(key: String) = this[key]!!.jsonArray.map { it.jsonPrimitive.boolean }

    @Test
    fun everyVectorMatches() {
        assertEquals(28, vectors.size)
        for (v in vectors) {
            val head = Header.build(
                lengths = v.ints("lengths"),
                modes = v.ints("modes"),
                speeds = v.ints("speeds"),
                blink = v.bools("blink"),
                border = v.bools("border"),
                brightness = v["brightness"]!!.jsonPrimitive.int,
                now = LocalDateTime.parse(v["when"]!!.jsonPrimitive.content),
            )
            assertEquals(v["name"]!!.jsonPrimitive.content, v["hex"]!!.jsonPrimitive.content, head.toHex())
        }
    }

    @Test
    fun outOfRangeValuesAreRefused() {
        val eight = List(8) { 1 }
        val off = List(8) { false }
        val now = LocalDateTime.of(2026, 11, 28, 12, 0, 0)
        assertThrows(IllegalArgumentException::class.java) {
            Header.build(eight, List(8) { 9 }, eight, off, off, 100, now)
        }
        assertThrows(IllegalArgumentException::class.java) {
            Header.build(eight, List(8) { 0 }, List(8) { 0 }, off, off, 100, now)
        }
        assertThrows(IllegalArgumentException::class.java) {
            Header.build(eight, List(8) { 0 }, eight, off, off, 60, now)
        }
        assertThrows(IllegalArgumentException::class.java) {
            Header.build(List(8) { 65536 }, List(8) { 0 }, eight, off, off, 100, now)
        }
        assertThrows(IllegalArgumentException::class.java) {
            Header.build(List(7) { 1 }, List(7) { 0 }, List(7) { 1 }, List(7) { false }, List(7) { false }, 100, now)
        }
    }

    @Test
    fun aClockOutsideTheYearByteIsClamped() {
        val eight = List(8) { 1 }
        val off = List(8) { false }
        val early = Header.build(eight, List(8) { 0 }, eight, off, off, 100, LocalDateTime.of(1970, 1, 1, 0, 0, 0))
        val late = Header.build(eight, List(8) { 0 }, eight, off, off, 100, LocalDateTime.of(2300, 1, 1, 0, 0, 0))
        assertEquals(0, early[38].toInt() and 0xFF)
        assertEquals(255, late[38].toInt() and 0xFF)
    }

    private fun ByteArray.toHex() = joinToString("") { "%02x".format(it.toInt() and 0xFF) }
}
