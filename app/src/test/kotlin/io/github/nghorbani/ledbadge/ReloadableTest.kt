package io.github.nghorbani.ledbadge

import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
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
    fun aReloadBeforeTheFirstReadSkipsTheFirstValue() = runBlocking {
        var made = 0
        val value = Reloadable {
            made++
            "built-ins"
        }
        value.reload { "own sprites" }
        assertEquals("own sprites", value.current)
        assertEquals(0, made)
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
        val reloader = AtomicReference<Thread?>()
        val reload = launch(Dispatchers.Default) {
            value.reload {
                reloader.set(Thread.currentThread())
                "own sprites"
            }
        }
        // The first read finishes only once the reload has its value and has written it or waits to.
        val deadline = System.currentTimeMillis() + 10_000
        while (!reload.isCompleted && reloader.get()?.state != Thread.State.BLOCKED) {
            check(System.currentTimeMillis() < deadline) { "the reload never reached its write" }
            Thread.sleep(5)
        }
        release.countDown()
        firstRead.join()
        reload.join()
        assertEquals("own sprites", value.current)
    }

    @Test
    fun theLaterOfTwoReloadsWins() = runBlocking {
        // A reload started first but slower must not replace one that loaded newer content.
        val value = Reloadable { "start" }
        val olderEntered = CompletableDeferred<Unit>()
        val slow = CompletableDeferred<Unit>()
        val older = launch(Dispatchers.Default) {
            value.reload {
                olderEntered.complete(Unit)
                slow.await()
                "older"
            }
        }
        olderEntered.await()
        // Started here and now: it runs until it has to wait for the older reload, or to its end.
        val newer = launch(start = CoroutineStart.UNDISPATCHED) { value.reload { "newer" } }
        slow.complete(Unit)
        older.join()
        newer.join()
        assertEquals("newer", value.current)
    }
}
