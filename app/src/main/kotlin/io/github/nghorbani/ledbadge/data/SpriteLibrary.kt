package io.github.nghorbani.ledbadge.data

import io.github.nghorbani.ledbadge.core.Bitmap1
import io.github.nghorbani.ledbadge.core.SpriteLibraryJson
import io.github.nghorbani.ledbadge.core.SpriteNameProblem
import io.github.nghorbani.ledbadge.core.SpriteRules
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The one owner of own sprites: `library.json` in the app's files ([SpriteLibraryJson]). Every
 * write goes through one lock and [AtomicFiles], and keeps every entry it found, also those this
 * version cannot use (a name a later built-in took, rows it cannot read). A file that is not a
 * library at all loads as an empty library, and the next save moves it aside first, to
 * `library.broken.json` or the next free `library.broken-N.json`, so nothing in it is lost.
 * Like [ProjectStore], a file has one SpriteLibrary for the life of the process.
 */
class SpriteLibrary(private val file: File, private val builtIn: Set<String>) {
    private val lock = Mutex()

    /** The own sprites in the order they were added; none when the file cannot be read now. */
    suspend fun load(): Map<String, Bitmap1> = io {
        try {
            SpriteLibraryJson.usable(stored().orEmpty(), builtIn)
        } catch (e: IOException) {
            emptyMap()
        }
    }

    /**
     * Adds [image] as the new sprite [name]: null when saved (also when this very sprite is saved
     * already), else why the name cannot be used (a built-in or another own sprite has it, or it
     * breaks the rule). Throws for an image outside the width rule and when reading or writing the
     * file fails.
     */
    suspend fun add(name: String, image: Bitmap1): SpriteNameProblem? {
        require(SpriteRules.fits(image)) { "a sprite is 1 to ${SpriteRules.MAX_WIDTH} columns wide, got ${image.width}" }
        return io {
            val stored = stored()
            if (stored == null) moveAside()
            val entries = stored.orEmpty()
            // The same lights under the same name are saved already (a save whose answer a rotation hid).
            if (name !in builtIn && entries[name] == image.rows()) return@io null
            // A stored name stays taken even when this version cannot use its entry: the save keeps it.
            SpriteRules.nameProblem(name, builtIn + entries.keys)?.let { return@io it }
            AtomicFiles.write(file, SpriteLibraryJson.encodeStored(entries + (name to image.rows())).toByteArray())
            null
        }
    }

    /**
     * Gives the own sprite [name] the lights of [image]; it keeps its name and its place. False when no
     * own sprite has the name (a built-in, or none at all) and when the file is not a library: then
     * nothing is written. Throws like [add].
     */
    suspend fun replace(name: String, image: Bitmap1): Boolean {
        require(SpriteRules.fits(image)) { "a sprite is 1 to ${SpriteRules.MAX_WIDTH} columns wide, got ${image.width}" }
        return edit(name) { entries -> entries + (name to image.rows()) }
    }

    /** Removes the own sprite [name]: false when there is none (and when the file is not a library). */
    suspend fun delete(name: String): Boolean = edit(name) { entries -> entries - name }

    /** Writes [change] of the stored entries when an own sprite [name] is among them; a file that is not a library is left as it is. */
    private suspend fun edit(name: String, change: (Map<String, List<String>>) -> Map<String, List<String>>): Boolean = io {
        val entries = stored()
        if (entries == null || name in builtIn || name !in entries) return@io false
        AtomicFiles.write(file, SpriteLibraryJson.encodeStored(change(entries)).toByteArray())
        true
    }

    /**
     * Every entry on disk, usable or not; empty when there is no file, null when it is not a library.
     * A failed read throws, so a file that is fine is never moved aside.
     */
    private fun stored(): Map<String, List<String>>? {
        if (!file.isFile) return emptyMap()
        val text = file.readText()
        return try {
            SpriteLibraryJson.stored(text)
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    /** Moves the file that is not a library aside under a name no earlier one has, so none is replaced. */
    private fun moveAside() {
        val base = file.nameWithoutExtension + ".broken"
        val target = generateSequence(1) { it + 1 }
            .map { n -> File(file.parentFile, if (n == 1) "$base.json" else "$base-$n.json") }
            .first { !it.exists() }
        Files.move(file.toPath(), target.toPath())
    }

    private suspend fun <T> io(block: suspend () -> T): T = withContext(Dispatchers.IO) { lock.withLock { block() } }
}
