package io.github.nghorbani.ledbadge.update

import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubReleaseSourceTest {
    private val from = URL("https://api.github.com/repos/nghorbani/led-badge/releases/latest")
    private val moved = URL("https://api.github.com/repositories/1/releases/latest")

    /** One canned reply; the error stream is used from status 400 on, as in the real connection. */
    private class FakeConnection(url: URL, private val status: Int, private val fields: Map<String, String> = emptyMap(), private val body: String = "") :
        HttpURLConnection(url) {
        var disconnected = false

        override fun connect() {}

        override fun disconnect() {
            disconnected = true
        }

        override fun usingProxy() = false

        override fun getResponseCode() = status

        override fun getHeaderFields(): Map<String?, List<String>> =
            HashMap<String?, List<String>>().apply {
                put(null, listOf("HTTP/1.1 $status"))
                fields.forEach { (name, value) -> put(name, listOf(value)) }
            }

        override fun getHeaderField(name: String): String? = fields[name]

        override fun getInputStream(): InputStream =
            if (status < 400) ByteArrayInputStream(body.toByteArray()) else throw IOException("status $status")

        override fun getErrorStream(): InputStream? = if (status >= 400) ByteArrayInputStream(body.toByteArray()) else null
    }

    /** Hands out the canned replies in order and keeps every connection it opened. */
    private class Server(vararg replies: (URL) -> FakeConnection) {
        private val queue = ArrayDeque(replies.toList())
        val opened = mutableListOf<FakeConnection>()

        fun open(url: URL): HttpURLConnection = queue.removeFirst()(url).also { opened += it }
    }

    private val redirect = { url: URL -> FakeConnection(url, 301, mapOf("Location" to "/repositories/1/releases/latest")) }

    @Test
    fun latestAsksTheApiOnceAndReadsTheReply() = runBlocking {
        val server = Server({ FakeConnection(it, 200, mapOf("ETag" to "abc"), "{\"tag_name\":\"v0.2.0\"}") })
        val reply = GitHubReleaseSource("0.1.5", server::open).latest()
        assertEquals(200, reply.status)
        assertEquals("{\"tag_name\":\"v0.2.0\"}", reply.body)
        assertEquals("abc", reply.headers["etag"])
        val request = server.opened.single()
        assertEquals(from, request.url)
        assertEquals("application/vnd.github+json", request.getRequestProperty("Accept"))
        assertEquals("BadgeStudio/0.1.5", request.getRequestProperty("User-Agent"))
        assertFalse(request.instanceFollowRedirects)
        assertFalse(request.useCaches)
        assertEquals(5000, request.connectTimeout)
        assertEquals(5000, request.readTimeout)
        assertTrue(request.disconnected)
    }

    @Test
    fun threeRedirectsWithinTheApiHostAreFollowed() = runBlocking {
        val server = Server(redirect, redirect, redirect, { FakeConnection(it, 200, body = "{}") })
        val reply = GitHubReleaseSource("0.1.5", server::open).latest()
        assertEquals(200, reply.status)
        assertEquals(listOf(from, moved, moved, moved), server.opened.map { it.url })
        assertTrue(server.opened.all { it.disconnected })
    }

    @Test
    fun aFourthRedirectIsRefused() {
        val server = Server(redirect, redirect, redirect, redirect)
        assertThrows(IOException::class.java) { runBlocking { GitHubReleaseSource("0.1.5", server::open).latest() } }
        assertEquals(4, server.opened.size)
        assertTrue(server.opened.all { it.disconnected })
    }

    @Test
    fun aRedirectOffTheApiHostIsRefused() {
        val server = Server({ FakeConnection(it, 302, mapOf("Location" to "https://example.com/latest")) })
        assertThrows(IOException::class.java) { runBlocking { GitHubReleaseSource("0.1.5", server::open).latest() } }
        assertTrue(server.opened.single().disconnected)
    }

    @Test
    fun anErrorReplyIsReadFromTheErrorStream() = runBlocking {
        val server = Server({ FakeConnection(it, 403, mapOf("Retry-After" to "60"), "rate limited") })
        val reply = GitHubReleaseSource("0.1.5", server::open).latest()
        assertEquals(403, reply.status)
        assertEquals("rate limited", reply.body)
        assertEquals("60", reply.headers["retry-after"])
    }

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
