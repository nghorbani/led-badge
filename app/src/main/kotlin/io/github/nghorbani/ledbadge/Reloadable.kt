package io.github.nghorbani.ledbadge

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * A value made by [first] when first read, replaced by each [reload]. Every write happens under one
 * lock, so a slow first read never replaces a value a reload set meanwhile, and reloads run one at a
 * time, so the last one started is the one that stays.
 */
class Reloadable<T : Any>(private val first: () -> T) {
    @Volatile private var value: T? = null
    private val reloads = Mutex()

    val current: T get() = value ?: synchronized(this) { value ?: first().also { value = it } }

    suspend fun reload(next: suspend () -> T) = reloads.withLock {
        val made = next()
        synchronized(this) { value = made }
    }
}
