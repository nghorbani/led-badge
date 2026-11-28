package io.github.nghorbani.ledbadge.data

import io.github.nghorbani.ledbadge.core.Project
import io.github.nghorbani.ledbadge.core.ProjectJson
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** A project in the list: its file id and its name. */
data class ProjectInfo(val id: String, val name: String)

/**
 * Projects as JSON files in one folder, one file per project (`<id>.json`), plus `index.txt` with
 * the order of the list and whether the presets were copied in. Every write goes through one lock
 * and [AtomicFiles], so two saves never interleave and a crash keeps the last good file. A save
 * carries a revision; one older than the last saved revision of that project is dropped, so a
 * late save of an old snapshot never overwrites newer content.
 */
class ProjectStore(private val dir: File) : ProjectSink {
    private val lock = Mutex()
    private val revisions = HashMap<String, Long>()
    private val indexFile = File(dir, "index.txt")

    private class Index(val presetsCopied: Boolean, val order: List<String>)

    /** Copies [presets] in as new projects the first time the app starts; returns their ids. */
    suspend fun ensurePresets(presets: List<Project>): List<String> = io {
        val index = readIndex()
        if (index.presetsCopied) return@io emptyList()
        val ids = presets.map { writeNew(it) }
        writeIndex(Index(presetsCopied = true, order = index.order + ids))
        ids
    }

    /** Every project that loads, in list order; a damaged file is left out, not fatal. */
    suspend fun list(): List<ProjectInfo> = io {
        val onDisk = dir.listFiles { f -> f.name.endsWith(".json") }.orEmpty().map { it.name.removeSuffix(".json") }
        val order = readIndex().order
        val ordered = order.filter { it in onDisk } + onDisk.filter { it !in order }.sorted()
        ordered.mapNotNull { id -> read(id)?.let { ProjectInfo(id, it.name) } }
    }

    suspend fun load(id: String): Project? = io { read(id) }

    suspend fun create(project: Project): String = io {
        val id = writeNew(project)
        val index = readIndex()
        writeIndex(Index(index.presetsCopied, index.order + id))
        id
    }

    /** Writes [project] unless a newer [revision] of it was saved already; true when written. */
    override suspend fun save(id: String, project: Project, revision: Long): Boolean = io {
        if (revision < (revisions[id] ?: Long.MIN_VALUE)) return@io false
        AtomicFiles.write(file(id), ProjectJson.encode(project).toByteArray())
        revisions[id] = revision
        true
    }

    suspend fun delete(id: String): Unit = io {
        file(id).delete()
        revisions.remove(id)
        val index = readIndex()
        writeIndex(Index(index.presetsCopied, index.order - id))
    }

    private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { lock.withLock { block() } }

    private fun file(id: String) = File(dir, "$id.json")

    private fun writeNew(project: Project): String {
        val id = UUID.randomUUID().toString()
        AtomicFiles.write(file(id), ProjectJson.encode(project).toByteArray())
        revisions[id] = 0
        return id
    }

    private fun read(id: String): Project? {
        if (!ID.matches(id)) return null
        val file = file(id)
        if (!file.isFile) return null
        return try {
            ProjectJson.decode(file.readText())
        } catch (e: IllegalArgumentException) {
            null // kotlinx.serialization reports bad JSON and bad fields as IllegalArgumentException.
        }
    }

    private fun readIndex(): Index {
        if (!indexFile.isFile) return Index(presetsCopied = false, order = emptyList())
        val lines = indexFile.readLines().filter { it.isNotBlank() }
        return Index(presetsCopied = lines.firstOrNull() == PRESETS_COPIED, order = lines.drop(1))
    }

    private fun writeIndex(index: Index) {
        val text = (listOf(if (index.presetsCopied) PRESETS_COPIED else "presets=0") + index.order).joinToString("\n")
        AtomicFiles.write(indexFile, text.toByteArray())
    }

    private companion object {
        const val PRESETS_COPIED = "presets=1"
        val ID = Regex("[A-Za-z0-9-]{1,64}")
    }
}
