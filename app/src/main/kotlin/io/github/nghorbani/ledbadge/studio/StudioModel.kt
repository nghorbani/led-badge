package io.github.nghorbani.ledbadge.studio

import io.github.nghorbani.ledbadge.core.Bank
import io.github.nghorbani.ledbadge.core.BankMode
import io.github.nghorbani.ledbadge.core.BankRenderer
import io.github.nghorbani.ledbadge.core.BadgeLimits
import io.github.nghorbani.ledbadge.core.Bitmap1
import io.github.nghorbani.ledbadge.core.Compiled
import io.github.nghorbani.ledbadge.core.Project
import io.github.nghorbani.ledbadge.core.ProjectCompiler
import io.github.nghorbani.ledbadge.data.Autosaver
import io.github.nghorbani.ledbadge.data.ProjectInfo
import io.github.nghorbani.ledbadge.data.ProjectSink
import io.github.nghorbani.ledbadge.data.ProjectStore
import io.github.nghorbani.ledbadge.send.SendBar
import io.github.nghorbani.ledbadge.send.SendLedger
import io.github.nghorbani.ledbadge.update.Offer
import io.github.nghorbani.ledbadge.update.UpdateChecker
import io.github.nghorbani.ledbadge.usb.SendResult
import java.io.IOException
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

/** The project and bank the Studio reopens on, and whether the first-start tip is done with. */
interface StudioSession {
    var projectId: String?
    var bank: Int
    var tipDismissed: Boolean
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
    /** The bank (0-based) just cleared, while its undo is still possible. */
    val cleared: Int? = null,
    /** Every bank as the badge draws it, one pixel per light, for the bank rows; empty until the first compile. */
    val thumbnails: List<Bitmap1?> = emptyList(),
    /** The open bank's messages as the badge will draw them, for the field hints; empty while it compiles. */
    val hints: List<MessageHints> = emptyList(),
    /** The first-start tip on how to plug the badge in; it goes when closed or after a send went through. */
    val tip: Boolean = false,
)

/**
 * What the Studio screen shows and does: the open project and bank, its compiled buffer, the send
 * bar and sheet, and the update offer. Edits are saved by an [Autosaver] and recompiled off the
 * main thread (the latest edit wins); [SendLedger] is only touched from [scope]'s thread.
 */
class StudioModel(
    private val scope: CoroutineScope,
    private val store: ProjectStore,
    /** Where the autosaver writes: [store] in the app, a stand-in in tests. */
    sink: ProjectSink = store,
    /** Party A and Party B; read only when they are copied in or a project is made from one. */
    private val presets: () -> List<Project>,
    /** Read off the main thread only, so loading the font and drawings never blocks the screen. */
    private val compiler: () -> ProjectCompiler,
    private val renderer: () -> BankRenderer,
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

    private val autosaver = Autosaver(
        scope,
        sink,
        autosaveDelayMs,
        onError = { _state.update { it.copy(saveFailed = true) } },
        onSaved = { _state.update { it.copy(saveFailed = false) } },
    )
    private var compileJob: Job? = null
    private var isConnected = false

    /** The project the current [StudioState.compiled] was made from; a send uses only that. */
    private var compiledFor: Project? = null

    /** Send was pressed while the project on screen was still compiling; it goes out once that compile lands. */
    private var sendQueued = false

    private var scrollMemory = ScrollMemory()

    /** The bank a clear emptied, kept until the next edit so the clear can be undone. */
    private var undo: Pair<Int, Bank>? = null

    /** Copies the presets in on the first start and opens the saved project and bank. */
    suspend fun open() {
        val projects = try {
            store.ensurePresets(presets())
            store.list()
        } catch (e: IOException) {
            _state.update { it.copy(saveFailed = true) }
            return
        }
        val (id, bank) = Restore.pick(projects, session.projectId, session.bank) ?: return
        isConnected = connected()
        _state.update { it.copy(tip = !session.tipDismissed) }
        show(projects, id, store.load(id), bank)
    }

    /**
     * Opens [id] once the open project's pending edits are saved. Nothing happens while a send runs,
     * for the open project itself, or when a save fails: the open project stays, with the warning.
     */
    suspend fun switchTo(id: String) {
        if (id == _state.value.projectId || !mayLeave()) return
        val project = store.load(id) ?: return
        val projects = store.list()
        // A send may have started while the save and the reads ran; its project stays open.
        if (sending()) return
        show(projects, id, project, bank = 0)
    }

    /** A new project from preset [index] (0 is Party A), opened on bank 1; a failed write shows the warning. */
    suspend fun newFromPreset(index: Int) {
        if (!mayLeave()) return
        val id = try {
            store.create(presets()[index])
        } catch (e: IOException) {
            _state.update { it.copy(saveFailed = true) }
            return
        }
        val project = store.load(id)
        val projects = store.list()
        // A send that started meanwhile keeps its project open; the new one waits in the list.
        if (sending()) {
            _state.update { it.copy(projects = projects) }
            return
        }
        show(projects, id, project, bank = 0)
    }

    private fun sending() = _state.value.sheet is SendSheet.Sending

    /** True when no send runs and every pending edit is saved; a failing save sets the warning again. */
    private suspend fun mayLeave(): Boolean {
        if (sending()) return false
        _state.update { it.copy(saveFailed = false) }
        autosaver.flush()
        return !_state.value.saveFailed
    }

    fun selectBank(bank: Int) {
        if (bank !in 0 until BadgeLimits.BANKS) return
        session.bank = bank
        _state.update { it.copy(bank = bank, hints = emptyList()) }
        _state.value.project?.let(::compile)
    }

    /** Sets message [index] of the open bank; [index] one past the end adds a message. */
    fun setMessage(index: Int, text: String) = editBank { bank ->
        if (index == bank.messages.size) Messages.add(bank, text) else Messages.set(bank, index, text)
    }

    fun addMessage() = editBank { Messages.add(it) }

    fun removeMessage(index: Int) = editBank { Messages.remove(it, index) }

    /** The Effects sheet's choice for the open bank, applied on "Done". */
    fun applyEffect(effect: Effect) {
        val bank = _state.value.bank
        val old = _state.value.project?.banks?.getOrNull(bank) ?: return
        if (effect.mode !in BankMode.ALL || effect.speed !in BadgeLimits.SPEEDS) return
        scrollMemory.remember(bank, old.mode)
        editBank { Effects.apply(it, effect) }
    }

    /** "Back to scroll": the open bank scrolls again, the way it last scrolled. */
    fun backToScroll() {
        val bank = _state.value.project?.banks?.getOrNull(_state.value.bank) ?: return
        applyEffect(Effects.of(bank).copy(mode = scrollMemory.scrollFor(_state.value.bank)))
    }

    /** Moves bank [from] to place [to]; the selection stays on the bank it was on. */
    fun moveBank(from: Int, to: Int) {
        val range = 0 until BadgeLimits.BANKS
        if (from !in range || to !in range || from == to) return
        scrollMemory.move(from, to)
        editProject(bank = Banks.selectionAfterMove(_state.value.bank, from, to)) { Banks.move(it, from, to) }
    }

    /** Copies bank [index] into the next empty bank after it; false when every bank is in use. */
    fun duplicateBank(index: Int): Boolean {
        val project = _state.value.project ?: return false
        if (index !in 0 until BadgeLimits.BANKS) return false
        val (copied, slot) = Banks.duplicate(project, index) ?: return false
        scrollMemory.copy(index, slot)
        editProject { copied }
        return true
    }

    /**
     * Gives message [message] of the open bank its own [effect]: it moves into a bank of its own in
     * the place it plays ([Banks.split]) and that bank opens. True when done or when the message plays
     * with that effect already; false when there are not enough empty banks ([Banks.roomNeeded]).
     */
    fun setMessageEffect(message: Int, effect: Effect): Boolean {
        val project = _state.value.project ?: return false
        val open = _state.value.bank
        val source = project.banks.getOrNull(open) ?: return false
        if (effect.mode !in BankMode.ALL || effect.mode == BankMode.ANIMATION || effect.speed !in BadgeLimits.SPEEDS) return false
        // A message that plays already has the bank's effect; one a one-message effect leaves out still needs its own bank.
        if (effect == Effects.of(source) && message !in Effects.hiddenMessages(source)) return true
        val split = Banks.split(project, open, message, effect) ?: return false
        val kept = split.places[open] ?: return false
        scrollMemory.remap(split.places)
        split.rest?.let { scrollMemory.copy(kept, it) }
        // "Back to scroll" on the message's bank scrolls the way the bank it came from did.
        scrollMemory.copy(kept, split.opened)
        scrollMemory.remember(split.opened, source.mode)
        editProject(bank = split.opened) { split.project }
        return true
    }

    /** Empties bank [index]; [undoClear] brings it back until the next edit. */
    fun clearBank(index: Int) {
        val bank = _state.value.project?.banks?.getOrNull(index) ?: return
        editProject { Banks.clear(it, index) }
        undo = index to bank
        _state.update { it.copy(cleared = index) }
    }

    fun undoClear() {
        val (index, bank) = undo ?: return
        editProject { project -> project.copy(banks = project.banks.toMutableList().also { it[index] = bank }) }
    }

    fun setBrightness(percent: Int) {
        if (percent !in BadgeLimits.BRIGHTNESS) return
        editProject { it.copy(brightness = percent) }
    }

    fun dismissTip() {
        session.tipDismissed = true
        _state.update { it.copy(tip = false) }
    }

    /** Saves every pending edit now: the screen calls this when the app goes to the background. */
    suspend fun flush() = autosaver.flush()

    /**
     * The drawings changed (an own sprite was added): draws the open project again with them. No
     * thumbnail is kept, since a bank that did not change may hold the new sprite's shortcode, and
     * a Send waits for this compile as it does after an edit.
     */
    fun redraw() {
        val project = _state.value.project ?: return
        compiledFor = null
        compile(project)
    }

    fun refreshConnection() {
        isConnected = connected()
        refreshBar()
    }

    fun send() {
        val current = _state.value
        if (sending() || current.project == null) return
        // Only a compile of exactly what is on screen goes out; while a newer edit compiles, the press waits for it.
        if (compiledFor !== current.project) {
            sendQueued = true
            return
        }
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
                is SendResult.Sent -> SendSheet.Sent.also {
                    ledger.succeeded(ticket)
                    // The cable worked once; the tip about it has done its job.
                    if (_state.value.tip) dismissTip()
                }
                is SendResult.Error -> SendSheet.Failed(result.error.text).also { ledger.failed(ticket) }
                null -> SendSheet.Failed(UNEXPECTED).also { ledger.failed(ticket) }
            }
            _state.update { it.copy(sheet = sheet) }
            refreshBar()
        }
    }

    fun closeSheet() {
        if (sending()) return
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
        compiledFor = null
        sendQueued = false
        scrollMemory = ScrollMemory()
        undo = null
        // A finished send sheet belongs to the project it sent; it goes with it.
        _state.update {
            it.copy(
                projects = projects, projectId = id, project = project, bank = bank,
                compiled = null, bar = null, sheet = null, cleared = null, hints = emptyList(),
            )
        }
        project?.let(::compile)
    }

    private fun editBank(change: (Bank) -> Bank) {
        val index = _state.value.bank
        editProject { project -> project.copy(banks = project.banks.toMutableList().also { it[index] = change(it[index]) }) }
    }

    /** Every edit goes through here: saved, recompiled, and the end of a pending undo. */
    private fun editProject(bank: Int = _state.value.bank, change: (Project) -> Project) {
        val current = _state.value
        val id = current.projectId ?: return
        val project = current.project ?: return
        val edited = change(project)
        undo = null
        if (bank != current.bank) session.bank = bank
        _state.update { it.copy(project = edited, bank = bank, cleared = null) }
        autosaver.edit(id, edited)
        compile(edited)
    }

    /** Compiles [project], renders the open bank and finds its hints off the main thread; a newer call cancels this one. */
    private fun compile(project: Project) {
        compileJob?.cancel()
        val bank = _state.value.bank
        // A bank that did not change since the last compile keeps its thumbnail.
        val before = compiledFor?.banks
        val thumbnailsBefore = _state.value.thumbnails
        compileJob = scope.launch {
            val result = withContext(compileDispatcher) {
                val open = project.banks[bank]
                Compile(
                    compiled = compiler().compile(project, clock()),
                    preview = renderer().render(open),
                    hints = MessageHints.of(open, renderer()),
                    thumbnails = project.banks.mapIndexed { i, b ->
                        if (before?.getOrNull(i) == b && i < thumbnailsBefore.size) thumbnailsBefore[i] else renderer().render(b)
                    },
                )
            }
            compiledFor = project
            _state.update {
                it.copy(compiled = result.compiled, preview = result.preview, hints = result.hints, thumbnails = result.thumbnails)
            }
            refreshBar()
            if (sendQueued) {
                sendQueued = false
                send()
            }
        }
    }

    private fun refreshBar() {
        val current = _state.value
        val compiled = current.compiled ?: return
        val progress = (current.sheet as? SendSheet.Sending)?.let { it.sent to it.total }
        _state.update { it.copy(bar = ledger.bar(isConnected, compiled, progress)) }
    }

    /** One compile's results, made off the main thread together. */
    private class Compile(val compiled: Compiled, val preview: Bitmap1?, val hints: List<MessageHints>, val thumbnails: List<Bitmap1?>)

    private companion object {
        const val UNEXPECTED = "Sending stopped unexpectedly. Plug the badge in again and send again."
    }
}
