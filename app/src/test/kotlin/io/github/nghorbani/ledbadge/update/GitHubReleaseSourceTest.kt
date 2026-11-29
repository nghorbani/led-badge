package io.github.nghorbani.ledbadge.update

import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.URL
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class GitHubReleaseSourceTest {
    private val from = URL("https://api.github.com/repos/nghorbani/led-badge/releases/latest")

    @Test
    fun redirectsStayOnTheApiHostOverHttps() {
        assertEquals(
            URL("https://api.github.com/repositories/1/releases/latest"),
            GitHubReleaseSource.allowedRedirect(from, "https://api.github.com/repositories/1/releases/latest"),
        )
        assertEquals(URL("https://api.github.com/repositories/1"), GitHubReleaseSource.allowedRedirect(from, "/repositories/1"))
        for (bad in listOf("https://example.com/x", "http://api.github.com/x", "https://api.github.com.example.com/x", "//example.com/x")) {
            assertThrows(bad, IOException::class.java) { GitHubReleaseSource.allowedRedirect(from, bad) }
        }
        assertThrows(IOException::class.java) { GitHubReleaseSource.allowedRedirect(from, null) }
    }

    @Test
    fun atMost256KbOfTheReplyIsRead() {
        val limit = 256 * 1024
        assertEquals(limit, GitHubReleaseSource.readLimited(ByteArrayInputStream(ByteArray(limit) { 'a'.code.toByte() })).length)
        assertThrows(IOException::class.java) { GitHubReleaseSource.readLimited(ByteArrayInputStream(ByteArray(limit + 1))) }
    }
}
