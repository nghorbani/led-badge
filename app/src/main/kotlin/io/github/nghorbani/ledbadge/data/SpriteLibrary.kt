package io.github.nghorbani.ledbadge.data

import io.github.nghorbani.ledbadge.core.Bitmap1
import io.github.nghorbani.ledbadge.core.SpriteLibraryJson
import io.github.nghorbani.ledbadge.core.SpriteNameProblem
import io.github.nghorbani.ledbadge.core.SpriteRules
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The one owner of own sprites: `library.json` in the app's files ([SpriteLibraryJson]). Every
 * write goes through one lock and [AtomicFiles]. A file that cannot be read loads as an empty
 * library, and the next save moves it aside to `library.broken.json` first, so nothing in it is lost.
 * Like [ProjectStore], a file has one SpriteLibrary for the life of the process.
 */
class SpriteLibrary(private val file: File, private val builtIn: Set<String>) {
    private val lock = Mutex()
    private val broken = File(file.parentFile, file.nameWithoutExtension + ".broken.json")

    /** The own sprites in the order they were added. */
    suspend fun load(): Map<String, Bitmap1> = io { read() ?: emptyMap() }

    /**
     * Adds [image] as the new sprite [name]: null when saved, else why the name cannot be used (a
     * built-in or own sprite has it, or it breaks the rule). Throws for an image outside the width
     * rule and when the write fails.
     */
    suspend fun add(name: String, image: Bitmap1): SpriteNameProblem? {
        require(SpriteRules.fits(image)) { "a sprite is 1 to ${SpriteRules.MAX_WIDTH} columns wide, got ${image.width}" }
        return io {
            val current = read()
            if (current == null && file.isFile) Files.move(file.toPath(), broken.toPath(), StandardCopyOption.REPLACE_EXISTING)
            val own = current.orEmpty()
            SpriteRules.nameProblem(name, builtIn + own.keys)?.let { return@io it }
            AtomicFiles.write(file, SpriteLibraryJson.encode(own + (name to image)).toByteArray())
            null
        }
    }

    /** The library on disk; empty when there is none, null when the file cannot be read. */
    private fun read(): Map<String, Bitmap1>? {
        if (!file.isFile) return emptyMap()
        return try {
            SpriteLibraryJson.decode(file.readText(), builtIn)
        } catch (e: Exception) {
            null
        }
    }

    private suspend fun <T> io(block: suspend () -> T): T = withContext(Dispatchers.IO) { lock.withLock { block() } }
}
