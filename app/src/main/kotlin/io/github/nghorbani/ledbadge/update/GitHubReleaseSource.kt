package io.github.nghorbani.ledbadge.update

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The one network request the app makes: GitHub's latest release of this repository. It sends
 * the app version in the User-Agent (GitHub refuses requests without one) and nothing else: no
 * token, no cookies, no identifiers. HTTPS only, 5 s timeouts, redirects followed only within
 * api.github.com, and at most 256 KB of the reply read.
 */
class GitHubReleaseSource(
    private val versionName: String,
    private val open: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
) : ReleaseSource {
    override suspend fun latest(): HttpReply = withContext(Dispatchers.IO) {
        var url = URL(LATEST)
        repeat(MAX_REDIRECTS + 1) {
            val connection = open(url)
            try {
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                connection.connectTimeout = TIMEOUT_MS
                connection.readTimeout = TIMEOUT_MS
                connection.setRequestProperty("Accept", "application/vnd.github+json")
                connection.setRequestProperty("User-Agent", "BadgeStudio/$versionName")
                val status = connection.responseCode
                val headers = connection.headerFields.entries
                    .filter { it.key != null && !it.value.isNullOrEmpty() }
                    .associate { it.key to it.value.first() }
                if (status in 300..399) {
                    url = allowedRedirect(url, connection.getHeaderField("Location"))
                    return@repeat
                }
                val stream = if (status < 400) connection.inputStream else connection.errorStream
                val body = stream?.use { readLimited(it) } ?: ""
                return@withContext HttpReply(status, headers, body)
            } finally {
                connection.disconnect()
            }
        }
        throw IOException("too many redirects")
    }

    companion object {
        private const val API_HOST = "api.github.com"
        private const val LATEST = "https://$API_HOST/repos/nghorbani/led-badge/releases/latest"
        private const val TIMEOUT_MS = 5000
        private const val MAX_REDIRECTS = 3
        private const val MAX_BYTES = 256 * 1024

        /** The next URL of a redirect; only https on [API_HOST] is followed. */
        internal fun allowedRedirect(from: URL, location: String?): URL {
            val next = URL(from, location ?: throw IOException("redirect without a location"))
            if (next.protocol != "https" || next.host != API_HOST) throw IOException("redirect outside $API_HOST")
            return next
        }

        /** The reply as text, refused when it is longer than [MAX_BYTES]. */
        internal fun readLimited(stream: InputStream): String {
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val n = stream.read(buffer)
                if (n < 0) break
                out.write(buffer, 0, n)
                if (out.size() > MAX_BYTES) throw IOException("reply larger than $MAX_BYTES bytes")
            }
            return out.toString(Charsets.UTF_8.name())
        }
    }
}
