package io.github.nghorbani.ledbadge.update

import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** A release version; only plain `major.minor.patch` exists for Badge Studio. */
data class Version(val major: Int, val minor: Int, val patch: Int) : Comparable<Version> {
    override fun compareTo(other: Version) = compareValuesBy(this, other, { it.major }, { it.minor }, { it.patch })

    override fun toString() = "$major.$minor.$patch"

    companion object {
        /** No leading zeros, as `tools/release.py` publishes, so a parsed version prints back as its tag. */
        private val PLAIN = Regex("""(0|[1-9]\d{0,5})\.(0|[1-9]\d{0,5})\.(0|[1-9]\d{0,5})""")

        /** The installed versionName, with or without a leading `v`. */
        fun parse(text: String): Version? = PLAIN.matchEntire(text.removePrefix("v"))?.let(::of)

        /** A release tag: exactly `v<major>.<minor>.<patch>`, nothing before or after. */
        fun parseTag(tag: String): Version? = if (tag.startsWith("v")) parse(tag) else null

        private fun of(m: MatchResult) = m.groupValues.let { Version(it[1].toInt(), it[2].toInt(), it[3].toInt()) }
    }
}

/** What the update row offers: the version and the release page to open. */
data class Offer(val version: String, val url: String)

/** One HTTP reply; header names are matched without regard to case. */
class HttpReply(val status: Int, headers: Map<String, String>, val body: String) {
    val headers: Map<String, String> = headers.mapKeys { it.key.lowercase() }
}

/** The latest-release request; [GitHubReleaseSource] in the app, a fake in tests. */
fun interface ReleaseSource {
    suspend fun latest(): HttpReply
}

/**
 * When the next check may run: one day after the last attempt (success or not), never before a
 * retry time the server asked for. A last attempt in the future means the clock moved back, so a
 * check is due; a retry time more than a day ahead is ignored for the same reason.
 */
data class UpdateSchedule(val lastAttempt: Long?, val notBefore: Long? = null) {
    fun isDue(now: Long): Boolean {
        if (notBefore != null && now < notBefore && notBefore - now <= DAY) return false
        return lastAttempt == null || lastAttempt > now || now - lastAttempt >= DAY
    }

    companion object {
        const val DAY = 24 * 60 * 60 * 1000L
    }
}

interface UpdateStateStore {
    fun read(): UpdateSchedule

    fun write(schedule: UpdateSchedule)
}

/** Reading GitHub's latest-release reply. */
object Releases {
    const val PAGE = "https://github.com/nghorbani/led-badge/releases/tag/"

    private val json = Json { ignoreUnknownKeys = true }

    /**
     * The offer for the update row, or null: only a `vX.Y.Z` tag newer than [installed] whose
     * release carries `BadgeStudio-X.Y.Z.apk`. The page is always built from the tag, so the row
     * can only ever open this repository's release page.
     */
    fun offer(body: String, installed: String): Offer? {
        val release = try {
            json.parseToJsonElement(body) as? JsonObject
        } catch (e: SerializationException) {
            null
        } ?: return null
        val tag = (release["tag_name"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
        val version = Version.parseTag(tag) ?: return null
        val current = Version.parse(installed) ?: return null
        if (version <= current) return null
        val apk = "BadgeStudio-$version.apk"
        val assets = release["assets"] as? JsonArray ?: return null
        val hasApk = assets.any { ((it as? JsonObject)?.get("name") as? JsonPrimitive)?.content == apk }
        return if (hasApk) Offer(version.toString(), PAGE + "v$version") else null
    }

    /**
     * For a 403 or 429: the time the server allows the next request, from its headers. A negative
     * value, or one so large the time would overflow, is ignored; so is a Retry-After over a day,
     * like any retry time more than a day ahead ([UpdateSchedule.isDue]).
     */
    fun retryAt(status: Int, headers: Map<String, String>, now: Long): Long? {
        if (status != 403 && status != 429) return null
        val h = headers.mapKeys { it.key.lowercase() }
        h["retry-after"]?.trim()?.toLongOrNull()?.takeIf { it in 0..UpdateSchedule.DAY / 1000 }?.let { return now + it * 1000 }
        if (h["x-ratelimit-remaining"]?.trim() == "0") {
            h["x-ratelimit-reset"]?.trim()?.toLongOrNull()?.takeIf { it in 0..Long.MAX_VALUE / 1000 }?.let { return it * 1000 }
        }
        return null
    }
}

/**
 * The once-a-day update check. Triggers that arrive while a check runs wait for that check and
 * get its result, so at most one request is in flight. The attempt is recorded before the request
 * goes out, so a check that is cancelled (the screen that started it went away) still counts as
 * the day's attempt; the triggers that were waiting on it share one replacement check, and later
 * triggers wait for the next day. Any failure shows nothing and is retried when the next check is
 * due.
 */
class UpdateChecker(
    private val source: ReleaseSource,
    private val state: UpdateStateStore,
    private val installed: String,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** What a running check hands to the triggers waiting on it. */
    private sealed interface Outcome {
        class Done(val offer: Offer?) : Outcome

        object Abandoned : Outcome
    }

    private val lock = Mutex()
    private var inFlight: CompletableDeferred<Outcome>? = null

    /** The last abandoned check and the one that replaced it; every trigger that waited on the first joins the second. */
    private var replacement: Pair<CompletableDeferred<Outcome>, CompletableDeferred<Outcome>>? = null

    suspend fun checkIfDue(): Offer? {
        var abandoned: CompletableDeferred<Outcome>? = null // the check this trigger waited on, once it was given up
        while (true) {
            val (shared, leads) = lock.withLock {
                val replaced = abandoned?.let { a -> replacement?.takeIf { it.first === a }?.second }
                val running = replaced ?: inFlight
                when {
                    running != null -> running to false
                    abandoned == null && !state.read().isDue(clock()) -> return null
                    else -> CompletableDeferred<Outcome>().also { next ->
                        abandoned?.let { replacement = it to next }
                        inFlight = next
                    } to true
                }
            }
            if (!leads) {
                when (val outcome = shared.await()) {
                    is Outcome.Done -> return outcome.offer
                    Outcome.Abandoned -> {
                        abandoned = shared
                        continue
                    }
                }
            }
            var outcome: Outcome = Outcome.Abandoned
            try {
                val offer = fetch()
                outcome = Outcome.Done(offer)
                return offer
            } finally {
                withContext(NonCancellable) { lock.withLock { inFlight = null } }
                shared.complete(outcome)
            }
        }
    }

    private suspend fun fetch(): Offer? {
        val now = clock()
        state.write(UpdateSchedule(lastAttempt = now))
        val reply = try {
            source.latest()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return null
        }
        state.write(UpdateSchedule(lastAttempt = now, notBefore = Releases.retryAt(reply.status, reply.headers, now)))
        return if (reply.status == 200) Releases.offer(reply.body, installed) else null
    }
}
