package io.github.nghorbani.ledbadge.data

import io.github.nghorbani.ledbadge.core.Project
import io.github.nghorbani.ledbadge.core.ProjectJson
import java.io.File
import java.io.IOException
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
 * and [AtomicFiles], so two saves never interleave and a crash keeps the last good file.
 *
 * A save carries a revision from [Autosaver.nextRevision]; one older than the last revision saved
 * for that project in this process is dropped, so a late save of an old snapshot never overwrites
 * newer content. The guard lives in memory only: no save outlives the process, so nothing older
 * can arrive after a restart. A save of a project that is not on disk (deleted, or never created)
 * is refused, so a pending edit cannot bring a deleted project back.
 *
 * A folder has exactly one ProjectStore for the life of the process (the app keeps it at
 * application scope): the lock and the revision guard belong to the instance, so a second store
 * over the same folder would bypass both, even one made after the first was dropped.
 */
class ProjectStore(private val dir: File) : ProjectSink {
    private val lock = Mutex()
    private val revisions = HashMap<String, Long>()
    private val indexFile = File(dir, "index.txt")

    private class Index(val presetsCopied: Boolean, val order: List<String>)

    /**
     * Copies [presets] in the first time the app starts and returns their ids (`preset-1` and on).
     * The ids are fixed and the index is written last, so a copy cut short by a crash is finished
     * on the next start without a second set; a preset file already there is kept as it is.
     */
    suspend fun ensurePresets(presets: List<Project>): List<String> = io {
        val index = readIndex()
        if (index.presetsCopied) return@io emptyList()
        val ids = presets.mapIndexed { i, preset ->
            val id = "$PRESET${i + 1}"
            val file = file(id)!!
            if (!file.isFile) AtomicFiles.write(file, ProjectJson.encode(preset).toByteArray())
            id
        }
        writeIndex(Index(presetsCopied = true, order = index.order + ids.filter { it !in index.order }))
        ids
    }

    /**
     * Every project that loads, in list order; a damaged file is left out, not fatal. Temp files
     * a crash left behind are removed here: no write is running while the lock is held.
     */
    suspend fun list(): List<ProjectInfo> = io {
        dir.listFiles { f -> f.name.startsWith(".") && f.name.endsWith(".tmp") }.orEmpty().forEach { it.delete() }
        val onDisk = dir.listFiles { f -> f.name.endsWith(".json") }.orEmpty().map { it.name.removeSuffix(".json") }
        val order = readIndex().order
        val ordered = order.filter { it in onDisk } + onDisk.filter { it !in order }.sorted()
        ordered.mapNotNull { id -> read(id)?.let { ProjectInfo(id, it.name) } }
    }

    suspend fun load(id: String): Project? = io { read(id) }

    /** Writes [project] as a new file and returns its id; throws for a project that breaks a rule, as [save] does. */
    suspend fun create(project: Project): String = io {
        checkRules(project)
        val id = writeNew(project)
        val index = readIndex()
        writeIndex(Index(index.presetsCopied, index.order + id))
        id
    }

    /**
     * Writes [project] over the saved one; true when written. Refused when the project is not on
     * disk or a newer [revision] of it was saved already. Throws [IllegalArgumentException] for a
     * project that breaks a rule ([Project.firstProblem]): reading would skip it, so the whole
     * project would vanish from the list; the last good file stays instead.
     */
    override suspend fun save(id: String, project: Project, revision: Long): Boolean = io {
        checkRules(project)
        val file = file(id)?.takeIf { it.isFile } ?: return@io false
        if (revision < (revisions[id] ?: Long.MIN_VALUE)) return@io false
        AtomicFiles.write(file, ProjectJson.encode(project).toByteArray())
        revisions[id] = revision
        true
    }

    /**
     * Removes project [id]; one that is not there is left as it is. Throws [IOException] when the
     * file stays on disk, and then keeps the project in the list and its revision guard.
     */
    suspend fun delete(id: String): Unit = io {
        val file = file(id) ?: return@io
        if (!file.delete() && file.exists()) throw IOException("could not delete project $id")
        revisions.remove(id)
        val index = readIndex()
        writeIndex(Index(index.presetsCopied, index.order - id))
    }

    private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { lock.withLock { block() } }

    /** The file of project [id], or null when [id] is not a plain name (it could point outside [dir]). */
    private fun file(id: String): File? = if (ID.matches(id)) File(dir, "$id.json") else null

    private fun checkRules(project: Project) {
        project.firstProblem()?.let { throw IllegalArgumentException("project not saved: $it") }
    }

    private fun writeNew(project: Project): String {
        val id = UUID.randomUUID().toString()
        AtomicFiles.write(file(id)!!, ProjectJson.encode(project).toByteArray())
        return id
    }

    /** The project, or null when it is missing, not JSON, or breaks a rule ([Project.firstProblem]). */
    private fun read(id: String): Project? {
        val file = file(id)?.takeIf { it.isFile } ?: return null
        val project = try {
            ProjectJson.decode(file.readText())
        } catch (e: IllegalArgumentException) {
            return null // kotlinx.serialization reports bad JSON and bad fields as IllegalArgumentException.
        }
        return project.takeIf { it.firstProblem() == null }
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
        const val PRESET = "preset-"
        val ID = Regex("[A-Za-z0-9-]{1,64}")
    }
}
