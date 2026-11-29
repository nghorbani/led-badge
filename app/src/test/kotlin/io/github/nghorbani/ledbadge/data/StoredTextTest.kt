package io.github.nghorbani.ledbadge.data

import io.github.nghorbani.ledbadge.send.LastSent
import io.github.nghorbani.ledbadge.update.Offer
import io.github.nghorbani.ledbadge.update.Releases
import io.github.nghorbani.ledbadge.update.UpdateSchedule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StoredTextTest {
    @Test
    fun aScheduleWithItsOfferRoundTrips() {
        val full = UpdateSchedule(lastAttempt = 5, notBefore = 9, offer = Offer("0.2.0", Releases.PAGE + "v0.2.0"))
        assertEquals(full, StoredText.decodeSchedule(StoredText.encodeSchedule(full)))
        val bare = UpdateSchedule(lastAttempt = 5)
        assertEquals(bare, StoredText.decodeSchedule(StoredText.encodeSchedule(bare)))
    }

    @Test
    fun nothingStoredOrDamagedTextMeansNoSchedule() {
        for (bad in listOf(null, "", "{", "[]", "42", """{"lastAttempt":"x"}""")) {
            assertEquals(bad, UpdateSchedule(null), StoredText.decodeSchedule(bad))
        }
    }

    @Test
    fun aStoredOfferAlwaysOpensThisRepositorysReleasePage() {
        val tampered = """{"lastAttempt":1,"offer":"0.2.0","url":"https://example.com/evil"}"""
        assertEquals(Releases.PAGE + "v0.2.0", StoredText.decodeSchedule(tampered).offer?.url)
        assertNull(StoredText.decodeSchedule("""{"lastAttempt":1,"offer":"0.02.0"}""").offer)
        assertNull(StoredText.decodeSchedule("""{"lastAttempt":1,"offer":7}""").offer)
    }

    @Test
    fun theLastSendRoundTripsAndDamagedTextIsNoRecord() {
        val sent = LastSent(contentKey = "abc123", at = 42)
        assertEquals(sent, StoredText.decodeLastSent(StoredText.encodeLastSent(sent)))
        assertNull(StoredText.encodeLastSent(null))
        for (bad in listOf(null, "", "garbage", """{"key":"abc"}""", """{"at":3}""")) {
            assertNull(bad, StoredText.decodeLastSent(bad))
        }
    }
}
