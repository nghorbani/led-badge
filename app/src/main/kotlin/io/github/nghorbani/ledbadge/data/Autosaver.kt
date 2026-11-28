package io.github.nghorbani.ledbadge.data

import io.github.nghorbani.ledbadge.core.Project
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
 * key. Each edit of a project gets the next revision number. Editing another project saves the
 * pending one at once; [flush] saves everything pending (project switch, app to the background).
 * A failed save goes to [onError] and stays pending for the next try.
 */
class Autosaver(
    private val scope: CoroutineScope,
    private val sink: ProjectSink,
    private val delayMs: Long = 500,
    private val onError: (Throwable) -> Unit = {},
) {
    private class Pending(val project: Project, val revision: Long)

    private val lock = Mutex()
    private val pending = LinkedHashMap<String, Pending>()
    private val revisions = HashMap<String, Long>()
    private var timer: Job? = null

    fun edit(id: String, project: Project) {
        val revision = (revisions[id] ?: 0L) + 1
        revisions[id] = revision
        val others = pending.keys.any { it != id }
        pending[id] = Pending(project, revision)
        timer?.cancel()
        if (others) scope.launch { flush(except = id) }
        timer = scope.launch {
            delay(delayMs)
            flush()
        }
    }

    suspend fun flush() = flush(except = null)

    private suspend fun flush(except: String?) = withContext(NonCancellable) {
        lock.withLock {
            for ((id, edit) in pending.entries.filter { it.key != except }) {
                try {
                    sink.save(id, edit.project, edit.revision)
                    // An edit that arrived during the save stays pending.
                    if (pending[id] === edit) pending.remove(id)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    onError(e)
                }
            }
        }
    }
}
