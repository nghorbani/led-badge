package io.github.nghorbani.ledbadge.data

import android.content.SharedPreferences
import androidx.core.content.edit
import io.github.nghorbani.ledbadge.send.LastSent
import io.github.nghorbani.ledbadge.send.LastSentStore
import io.github.nghorbani.ledbadge.update.Offer
import io.github.nghorbani.ledbadge.update.Releases
import io.github.nghorbani.ledbadge.update.UpdateSchedule
import io.github.nghorbani.ledbadge.update.UpdateStateStore
import io.github.nghorbani.ledbadge.update.Version
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * The update schedule and the last send as one line of JSON each. Text that does not parse
 * reads as nothing stored. A stored offer keeps only its version; its page is built from it
 * again, so a stored value can only ever open this repository's release page.
 */
object StoredText {
    fun encodeSchedule(schedule: UpdateSchedule): String = buildJsonObject {
        schedule.lastAttempt?.let { put("lastAttempt", it) }
        schedule.notBefore?.let { put("notBefore", it) }
        schedule.offer?.let { put("offer", it.version) }
    }.toString()

    fun decodeSchedule(text: String?): UpdateSchedule {
        val stored = parse(text) ?: return UpdateSchedule(null)
        val version = stored.text("offer")?.let(Version::parse)
        return UpdateSchedule(
            lastAttempt = stored.number("lastAttempt"),
            notBefore = stored.number("notBefore"),
            offer = version?.let { Offer(it.toString(), Releases.PAGE + "v$it") },
        )
    }

    fun encodeLastSent(value: LastSent?): String? = value?.let {
        buildJsonObject {
            put("key", it.contentKey)
            put("at", it.at)
        }.toString()
    }

    fun decodeLastSent(text: String?): LastSent? {
        val stored = parse(text) ?: return null
        return LastSent(stored.text("key") ?: return null, stored.number("at") ?: return null)
    }

    private fun parse(text: String?): JsonObject? = try {
        text?.let { Json.parseToJsonElement(it) as? JsonObject }
    } catch (e: SerializationException) {
        null
    }

    private fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun JsonObject.number(key: String) = (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull
}

/** The update schedule in SharedPreferences; `edit` applies in the background and never throws. */
class PrefsUpdateStateStore(private val prefs: SharedPreferences) : UpdateStateStore {
    override fun read(): UpdateSchedule = StoredText.decodeSchedule(prefs.getString(KEY, null))

    override fun write(schedule: UpdateSchedule) {
        prefs.edit { putString(KEY, StoredText.encodeSchedule(schedule)) }
    }

    private companion object {
        const val KEY = "update.schedule"
    }
}

/** The app's one "last sent" record in SharedPreferences. */
class PrefsLastSentStore(private val prefs: SharedPreferences) : LastSentStore {
    override fun read(): LastSent? = StoredText.decodeLastSent(prefs.getString(KEY, null))

    override fun write(value: LastSent?) {
        val text = StoredText.encodeLastSent(value)
        prefs.edit { if (text == null) remove(KEY) else putString(KEY, text) }
    }

    private companion object {
        const val KEY = "send.last"
    }
}
