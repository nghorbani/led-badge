package io.github.nghorbani.ledbadge.data

import io.github.nghorbani.ledbadge.core.Project
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Where the autosaver writes; [ProjectStore] in the app, a fake in tests. */
fun interface ProjectSink {
    suspend fun save(id: String, project: Project, revision: Long): Boolean
}

/**
 * Saves edits [delayMs] after the last one, so typing writes once per pause instead of once per
 * key. Every edit gets the next revision from one counter for the whole process, so an autosaver
 * created later (a new screen, a new ViewModel) still saves over what an earlier one wrote.
 * Editing another project saves the pending one at once; [flush] saves everything pending.
 *
 * The screen calls [flush] when the app goes to the background and awaits it before switching
 * projects; the save that editing another project starts runs on its own and is not awaited.
 * A failed save goes to [onError] and stays pending for the next try; a save the sink refuses
 * (the project was deleted, or a newer revision is on disk) is dropped. [onSaved] hears of every
 * save that went through without an error, so a shown error can go away again.
 */
class Autosaver(
    private val scope: CoroutineScope,
    private val sink: ProjectSink,
    private val delayMs: Long = 500,
    private val onError: (Throwable) -> Unit = {},
    private val onSaved: (String) -> Unit = {},
) {
    private class Pending(val project: Project, val revision: Long)

    private val lock = Mutex()

    /** Edited from any thread and read by the flushes, so every access holds its monitor. */
    private val pending = LinkedHashMap<String, Pending>()
    private var timer: Job? = null

    fun edit(id: String, project: Project) {
        val others = synchronized(pending) {
            val others = pending.keys.any { it != id }
            pending[id] = Pending(project, nextRevision())
            timer?.cancel()
            timer = scope.launch {
                delay(delayMs)
                flush()
            }
            others
        }
        if (others) scope.launch { flush(except = id) }
    }

    suspend fun flush() = flush(except = null)

    private suspend fun flush(except: String?) = withContext(NonCancellable) {
        lock.withLock {
            val due = synchronized(pending) { pending.entries.filter { it.key != except }.map { it.key to it.value } }
            for ((id, edit) in due) {
                try {
                    sink.save(id, edit.project, edit.revision)
                    // Saved or refused, this edit is done; one that arrived during the save stays pending.
                    synchronized(pending) { if (pending[id] === edit) pending.remove(id) }
                    onSaved(id)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    onError(e)
                }
            }
        }
    }

    companion object {
        private val revisions = AtomicLong()

        /** The next save revision; every save to a [ProjectStore] takes its revision from here. */
        fun nextRevision(): Long = revisions.incrementAndGet()
    }
}
