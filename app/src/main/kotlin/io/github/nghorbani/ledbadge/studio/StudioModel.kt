package io.github.nghorbani.ledbadge.studio

import io.github.nghorbani.ledbadge.core.Bank
import io.github.nghorbani.ledbadge.core.BankRenderer
import io.github.nghorbani.ledbadge.core.BadgeLimits
import io.github.nghorbani.ledbadge.core.Bitmap1
import io.github.nghorbani.ledbadge.core.Compiled
import io.github.nghorbani.ledbadge.core.Project
import io.github.nghorbani.ledbadge.core.ProjectCompiler
import io.github.nghorbani.ledbadge.data.Autosaver
import io.github.nghorbani.ledbadge.data.ProjectInfo
import io.github.nghorbani.ledbadge.data.ProjectStore
import io.github.nghorbani.ledbadge.send.SendBar
import io.github.nghorbani.ledbadge.send.SendLedger
import io.github.nghorbani.ledbadge.update.Offer
import io.github.nghorbani.ledbadge.update.UpdateChecker
import io.github.nghorbani.ledbadge.usb.SendResult
import java.time.LocalDateTime
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Writes a buffer to the badge; `BadgeUsb` in the app, a fake in tests. */
fun interface BadgeSender {
    suspend fun send(buffer: ByteArray, progress: (sent: Int, total: Int) -> Unit): SendResult
}

/** The project and bank the Studio reopens on. */
interface StudioSession {
    var projectId: String?
    var bank: Int
}

/** The full-height send sheet: while sending, after success, after a failure. */
sealed interface SendSheet {
    data class Sending(val sent: Int, val total: Int) : SendSheet

    data object Sent : SendSheet

    data class Failed(val text: String) : SendSheet
}

data class StudioState(
    val projects: List<ProjectInfo> = emptyList(),
    val projectId: String? = null,
    val project: Project? = null,
    val bank: Int = 0,
    val compiled: Compiled? = null,
    /** The open bank as the badge draws it, one pixel per light; null while it renders or when over the memory. */
    val preview: Bitmap1? = null,
    val bar: SendBar? = null,
    val sheet: SendSheet? = null,
    val offer: Offer? = null,
    /** The last autosave failed; the last saved version is kept on disk. */
    val saveFailed: Boolean = false,
)

/**
 * What the Studio screen shows and does: the open project and bank, its compiled buffer, the send
 * bar and sheet, and the update offer. Edits are saved by an [Autosaver] and recompiled off the
 * main thread (the latest edit wins); [SendLedger] is only touched from [scope]'s thread.
 */
class StudioModel(
    private val scope: CoroutineScope,
    private val store: ProjectStore,
    /** Party A and Party B; read only when they are copied in or a project is made from one. */
    private val presets: () -> List<Project>,
    private val compiler: ProjectCompiler,
    private val renderer: BankRenderer,
    private val ledger: SendLedger,
    private val sender: BadgeSender,
    private val connected: () -> Boolean,
    private val session: StudioSession,
    private val updates: UpdateChecker? = null,
    private val clock: () -> LocalDateTime = LocalDateTime::now,
    private val compileDispatcher: CoroutineDispatcher = Dispatchers.Default,
    autosaveDelayMs: Long = 500,
) {
    private val _state = MutableStateFlow(StudioState())
    val state: StateFlow<StudioState> = _state.asStateFlow()

    private val autosaver = Autosaver(scope, store, autosaveDelayMs, onError = { _state.update { it.copy(saveFailed = true) } })
    private var compileJob: Job? = null
    private var isConnected = false

    /** Copies the presets in on the first start and opens the saved project and bank. */
    suspend fun open() {
        store.ensurePresets(presets())
        val projects = store.list()
        val (id, bank) = Restore.pick(projects, session.projectId, session.bank) ?: return
        isConnected = connected()
        show(projects, id, store.load(id), bank)
    }

    /** Saves the pending edit of the open project first, then opens [id]. */
    suspend fun switchTo(id: String) {
        autosaver.flush()
        val project = store.load(id) ?: return
        show(store.list(), id, project, bank = 0)
    }

    /** A new project from preset [index] (0 is Party A), opened on bank 1. */
    suspend fun newFromPreset(index: Int) {
        autosaver.flush()
        val id = store.create(presets()[index])
        show(store.list(), id, store.load(id), bank = 0)
    }

    fun selectBank(bank: Int) {
        if (bank !in 0 until BadgeLimits.BANKS) return
        session.bank = bank
        _state.update { it.copy(bank = bank) }
        _state.value.project?.let(::compile)
    }

    /** Sets message [index] of the open bank; [index] one past the end adds a message. */
    fun setMessage(index: Int, text: String) = editBank { bank ->
        if (index == bank.messages.size) Messages.add(bank, text) else Messages.set(bank, index, text)
    }

    fun addMessage() = editBank { Messages.add(it) }

    fun removeMessage(index: Int) = editBank { Messages.remove(it, index) }

    /** Saves every pending edit now: the screen calls this when the app goes to the background. */
    suspend fun flush() = autosaver.flush()

    fun refreshConnection() {
        isConnected = connected()
        refreshBar()
    }

    fun send() {
        val current = _state.value
        val ready = current.compiled as? Compiled.Ready ?: return
        if (current.bar?.canSend != true) return
        val ticket = ledger.begin(ready)
        _state.update { it.copy(sheet = SendSheet.Sending(0, 0)) }
        refreshBar()
        scope.launch {
            val result = try {
                sender.send(ready.buffer) { sent, total -> _state.update { it.copy(sheet = SendSheet.Sending(sent, total)) } }
            } catch (e: CancellationException) {
                ledger.failed(ticket)
                throw e
            } catch (e: Exception) {
                null
            }
            val sheet = when (result) {
                is SendResult.Sent -> SendSheet.Sent.also { ledger.succeeded(ticket) }
                is SendResult.Error -> SendSheet.Failed(result.error.text).also { ledger.failed(ticket) }
                null -> SendSheet.Failed(UNEXPECTED).also { ledger.failed(ticket) }
            }
            _state.update { it.copy(sheet = sheet) }
            refreshBar()
        }
    }

    fun closeSheet() {
        if (_state.value.sheet is SendSheet.Sending) return
        _state.update { it.copy(sheet = null) }
    }

    /** Asks for a newer release when one is due; the offer stays until that version is installed. */
    fun checkForUpdate() {
        val checker = updates ?: return
        scope.launch {
            val offer = checker.checkIfDue()
            _state.update { it.copy(offer = offer) }
        }
    }

    private fun show(projects: List<ProjectInfo>, id: String, project: Project?, bank: Int) {
        session.projectId = id
        session.bank = bank
        _state.update { it.copy(projects = projects, projectId = id, project = project, bank = bank, compiled = null, bar = null) }
        project?.let(::compile)
    }

    private fun editBank(change: (Bank) -> Bank) {
        val current = _state.value
        val id = current.projectId ?: return
        val project = current.project ?: return
        val banks = project.banks.toMutableList().also { it[current.bank] = change(it[current.bank]) }
        val edited = project.copy(banks = banks)
        _state.update { it.copy(project = edited) }
        autosaver.edit(id, edited)
        compile(edited)
    }

    /** Compiles [project] and renders the open bank off the main thread; a newer call cancels this one. */
    private fun compile(project: Project) {
        compileJob?.cancel()
        val bank = _state.value.bank
        compileJob = scope.launch {
            val (compiled, preview) = withContext(compileDispatcher) {
                compiler.compile(project, clock()) to renderer.render(project.banks[bank])
            }
            _state.update { it.copy(compiled = compiled, preview = preview) }
            refreshBar()
        }
    }

    private fun refreshBar() {
        val current = _state.value
        val compiled = current.compiled ?: return
        val progress = (current.sheet as? SendSheet.Sending)?.let { it.sent to it.total }
        _state.update { it.copy(bar = ledger.bar(isConnected, compiled, progress)) }
    }

    private companion object {
        const val UNEXPECTED = "Sending stopped unexpectedly. Plug the badge in again and send again."
    }
}
