package io.github.nghorbani.ledbadge

import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class ReloadableTest {
    @Test
    fun theFirstReadMakesTheValueOnce() {
        var made = 0
        val value = Reloadable { ++made }
        assertEquals(1, value.current)
        assertEquals(1, value.current)
        assertEquals(1, made)
    }

    @Test
    fun aReloadDuringTheFirstReadIsNotOverwrittenByIt() = runBlocking {
        // The built-ins take a moment to load; own sprites loaded meanwhile must win.
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val value = Reloadable {
            entered.countDown()
            release.await()
            "built-ins"
        }
        val firstRead = thread { value.current }
        entered.await()
        val reload = launch(Dispatchers.Default) { value.reload { "own sprites" } }
        delay(200)
        release.countDown()
        firstRead.join()
        reload.join()
        assertEquals("own sprites", value.current)
    }

    @Test
    fun theLaterOfTwoReloadsWins() = runBlocking {
        // A reload started first but slower must not replace one that loaded newer content.
        val value = Reloadable { "start" }
        val slow = CompletableDeferred<Unit>()
        val older = launch(Dispatchers.Default) {
            value.reload {
                slow.await()
                "older"
            }
        }
        delay(100)
        val newer = launch(Dispatchers.Default) { value.reload { "newer" } }
        delay(100)
        slow.complete(Unit)
        older.join()
        newer.join()
        assertEquals("newer", value.current)
    }
}
