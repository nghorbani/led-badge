package io.github.nghorbani.ledbadge.ui

import android.text.format.DateFormat
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.nghorbani.ledbadge.R
import io.github.nghorbani.ledbadge.core.Bank
import io.github.nghorbani.ledbadge.core.BankMode
import io.github.nghorbani.ledbadge.core.Bitmap1
import io.github.nghorbani.ledbadge.core.Budget
import io.github.nghorbani.ledbadge.core.DeviceFacts
import io.github.nghorbani.ledbadge.send.ContentState
import io.github.nghorbani.ledbadge.send.SendBar
import io.github.nghorbani.ledbadge.studio.Banks
import io.github.nghorbani.ledbadge.studio.Effects
import io.github.nghorbani.ledbadge.studio.MessageHints
import io.github.nghorbani.ledbadge.studio.SendSheet
import io.github.nghorbani.ledbadge.studio.StudioModel
import io.github.nghorbani.ledbadge.studio.StudioState
import java.util.Date
import kotlinx.coroutines.launch

/**
 * The start screen: the badge memory as eight bank rows, the open bank unfolded with its preview
 * and messages, the badge-emoji bar and the send bar. [reducedMotion] reads the phone's "Remove
 * animations"; tests pass their own. [onDraw] opens the pixel editor for a new sprite and
 * [onLibrary] the sprite library.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudioScreen(
    model: StudioModel,
    choices: List<EmojiChoice>,
    onUsbTest: () -> Unit,
    reducedMotion: () -> Boolean = systemReducedMotion(),
    onDraw: () -> Unit = {},
    onLibrary: () -> Unit = {},
) {
    val state by model.state.collectAsStateWithLifecycle()
    // The open bank's preview runs unless "Remove animations" is on; a pause holds across banks.
    var playing by rememberSaveable { mutableStateOf(!reducedMotion()) }
    val currentReducedMotion by rememberUpdatedState(reducedMotion)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        var reduced = currentReducedMotion()
        // The setting may change while the app is away; turning it on pauses the preview on return.
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val now = currentReducedMotion()
                if (now && !reduced) playing = false
                reduced = now
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    // The text fields keep their own cursor; the model holds the text. Reset when the bank changes,
    // kept while the pixel editor is open, so its sprite goes where the cursor was.
    val fields = rememberSaveable(state.projectId, state.bank, saver = FieldsSaver) { mutableStateMapOf() }
    var focused by rememberSaveable(state.projectId, state.bank) { mutableIntStateOf(0) }
    val focusManager = LocalFocusManager.current
    val requesters = remember(state.projectId, state.bank) { mutableMapOf<Int, FocusRequester>() }
    val bank = state.project?.banks?.getOrNull(state.bank)
    // A sheet belongs to the project it was opened on; another project closes it.
    var effectsOpen by remember(state.projectId) { mutableStateOf(false) }
    var arrangeOpen by remember(state.projectId) { mutableStateOf(false) }
    // The message whose own Effects sheet is open; it closes with its bank.
    var messageEffects by remember(state.projectId, state.bank) { mutableStateOf<Int?>(null) }
    // A message's own effect found too few empty banks: the message and how many banks it needs. The
    // note goes once the open bank (its messages or its effect) or the number of empty banks change.
    val emptyBanks = state.project?.banks?.count(Banks::isEmpty)
    var noRoom by remember(state.projectId, state.bank, bank, emptyBanks) { mutableStateOf<NoRoom?>(null) }
    // The rows above the banks: the update row, the save warning and the badge memory line.
    val rowsAbove = (if (state.offer != null) 1 else 0) + (if (state.saveFailed) 1 else 0) + 1
    // A bank opened from its row comes into view, with the row above it as a landmark. A screen
    // recreated on the same bank (a rotation) keeps the place the list restored.
    var broughtIntoView by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(state.projectId, state.bank) {
        val opened = "${state.projectId}/${state.bank}"
        if (state.project != null && broughtIntoView != opened) {
            broughtIntoView = opened
            listState.animateScrollToItem((rowsAbove + state.bank - 1).coerceAtLeast(0))
        }
    }

    fun type(index: Int, value: TextFieldValue) {
        fields[index] = value
        model.setMessage(index, value.text)
    }

    fun insert(text: String) {
        val messages = bank?.messages ?: return
        val index = focused.coerceIn(0, messages.size)
        val current = fields[index]?.takeIf { it.text == messages.getOrNull(index) }
            ?: TextFieldValue(messages.getOrElse(index) { "" }, TextRange(messages.getOrElse(index) { "" }.length))
        val start = current.selection.min
        val after = current.text.replaceRange(start, current.selection.max, text)
        type(index, TextFieldValue(after, TextRange(start + text.length)))
    }

    // "Pick a badge emoji instead": the character is selected, so the next emoji bar tap replaces it.
    fun select(index: Int, mark: MessageHints.Mark) {
        val text = bank?.messages?.getOrNull(index) ?: return
        // Offered only for hints whose offsets match this text (MessageHints.aligned); clamped all the same.
        fields[index] = TextFieldValue(text, TextRange(mark.start.coerceIn(0, text.length), mark.end.coerceIn(0, text.length)))
        focused = index
        requesters[index]?.requestFocus()
    }

    Scaffold(
        topBar = {
            StudioTopBar(
                state = state,
                onSwitch = { id -> scope.launch { model.switchTo(id) } },
                onNew = { index -> scope.launch { model.newFromPreset(index) } },
                onArrange = { arrangeOpen = true },
                onUsbTest = onUsbTest,
                onLibrary = onLibrary,
            )
        },
        bottomBar = {
            Column(Modifier.navigationBarsPadding().imePadding()) {
                // A lambda, not ::insert: references to a local function compare equal, so the bar would be
                // skipped and keep the first insert with the bank from before a removal.
                if (bank != null && bank.mode != BankMode.ANIMATION) EmojiBar(choices, onPick = { insert(it) }, onDraw = onDraw)
                if (state.tip && !imeVisible()) TipRow(onClose = model::dismissTip)
                SendBarView(state.bar, onSend = model::send)
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                Modifier.widthIn(max = 600.dp).fillMaxWidth(),
                state = listState,
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                state.offer?.let { offer -> item(key = "offer") { UpdateRow(offer.version, offer.url) } }
                if (state.saveFailed) item(key = "saveFailed") { Text(stringResource(R.string.save_failed), color = MaterialTheme.colorScheme.error) }
                item(key = "memory") { BadgeMemory(state.compiled?.budget) }
                val budget = state.compiled?.budget
                itemsIndexed(state.project?.banks.orEmpty(), key = { index, _ -> "bank$index" }) { index, each ->
                    val share = budget?.byteColumns?.getOrNull(index)?.let { it * 100 / Budget.MAX_BYTE_COLUMNS }
                    if (index != state.bank) {
                        BankRow(index, each, state.thumbnails.getOrNull(index), share, onOpen = { model.selectBank(index) })
                        return@itemsIndexed
                    }
                    val motion = motionOf(each)
                    OpenBank(index, each, share, onEffects = { effectsOpen = true }) {
                        LedPreview(strip = state.preview, motion = motion, description = previewDescription(index, each), playing = playing)
                        val moving = state.preview != null && motion != PreviewMotion.Still
                        val together = each.mode in BankMode.SCROLL && each.messages.count { it.isNotBlank() } > 1
                        if (moving || together) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    if (together) stringResource(R.string.bank_plays_all, each.speed) else "",
                                    Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (moving) PreviewPlayButton(playing, onToggle = { playing = !playing })
                            }
                        }
                        if (each.mode == BankMode.ANIMATION) {
                            Text(pluralStringResource(R.plurals.animation_bank, each.frames.size, each.frames.size))
                            return@OpenBank
                        }
                        if (each.messages.all { it.isEmpty() }) {
                            Text(stringResource(R.string.bank_empty, index + 1), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        val hidden = Effects.hiddenMessages(each).toSet()
                        // An empty bank offers its first field; typing into it adds the message.
                        each.messages.ifEmpty { listOf("") }.forEachIndexed { message, text ->
                            key(message) {
                                // The messages a one-message effect leaves out are grouped under this line.
                                if (message == 1 && hidden.isNotEmpty()) NotShownHeader(modeName(each.mode), onBackToScroll = model::backToScroll)
                                val value = fields[message]?.takeIf { it.text == text } ?: TextFieldValue(text, TextRange(text.length))
                                // Hints were found for the text as it was compiled; a newer keystroke waits for its own.
                                val hint = state.hints.getOrNull(message)?.takeIf { it.text == text && !it.isEmpty }
                                val requester = remember { FocusRequester() }
                                SideEffect { requesters[message] = requester }
                                val real = message < each.messages.size
                                MessageField(
                                    index = message,
                                    value = value,
                                    hidden = message in hidden,
                                    marks = hint?.takeIf { it.aligned }?.let { (it.fallbacks + it.unknown).map { mark -> mark.start until mark.end } }.orEmpty(),
                                    requester = requester,
                                    onChange = { type(message, it) },
                                    onFocus = { focused = message },
                                    onRemove = if (!real) null else fun() {
                                        // The fields below move up a place, so no field may keep the focus
                                        // (and the bar's target) of the one removed: the bar types into message 1.
                                        focusManager.clearFocus()
                                        focused = 0
                                        fields.clear()
                                        model.removeMessage(message)
                                    },
                                    // A message that decides its bank's effect edits the bank's; one that shares it gets its own sheet.
                                    onEffects = if (!real) null else fun() {
                                        focusManager.clearFocus()
                                        if (Effects.sharesBank(each, message)) {
                                            // A refusal before goes; a new one comes into view again.
                                            noRoom = null
                                            messageEffects = message
                                        } else {
                                            effectsOpen = true
                                        }
                                    },
                                )
                                hint?.let { HintLines(it, onPick = { mark -> select(message, mark) }) }
                                noRoom?.takeIf { it.message == message }?.let { NoRoomNote(it.needed) }
                            }
                        }
                        // A one-message effect shows only message 1, so it offers no second field (E7).
                        if (!BankMode.isSingleMessage(each.mode) && each.messages.isNotEmpty()) {
                            TextButton(onClick = model::addMessage) { Text(stringResource(R.string.add_message)) }
                        }
                    }
                }
            }
        }
    }

    if (effectsOpen && bank != null) {
        EffectsSheet(
            bank,
            onDone = { effect ->
                effectsOpen = false
                model.applyEffect(effect)
            },
            onDismiss = { effectsOpen = false },
        )
    }
    messageEffects?.let { message ->
        if (bank != null && Effects.sharesBank(bank, message)) {
            EffectsSheet(
                bank,
                message = message,
                onDone = { effect ->
                    messageEffects = null
                    if (model.setMessageEffect(message, effect)) {
                        // The open bank may keep its number with fewer messages: the bar types into message 1.
                        focused = 0
                        fields.clear()
                        noRoom = null
                    } else {
                        noRoom = NoRoom(message, Banks.roomNeeded(bank, message))
                    }
                },
                onDismiss = { messageEffects = null },
            )
        }
    }
    val project = state.project
    if (arrangeOpen && project != null) {
        ArrangeSheet(
            project = project,
            budget = state.compiled?.budget,
            cleared = state.cleared,
            actions = ArrangeActions(
                move = model::moveBank,
                duplicate = model::duplicateBank,
                clear = model::clearBank,
                undoClear = model::undoClear,
                brightness = model::setBrightness,
            ),
            onDismiss = { arrangeOpen = false },
        )
    }

    state.sheet?.let { sheet ->
        SendSheetView(
            sheet,
            onRetry = {
                model.refreshConnection()
                model.send()
            },
            onClose = model::closeSheet,
        )
    }
}

private fun motionOf(bank: Bank): PreviewMotion = when {
    bank.mode in BankMode.SCROLL -> PreviewMotion.Scroll(DeviceFacts.scrollColumnsPerSecond(bank.speed).value)
    bank.mode == BankMode.ANIMATION -> PreviewMotion.Frames(DeviceFacts.framesPerSecond(bank.speed).value)
    else -> PreviewMotion.Still
}

/** The badge drawing on the success sheet, for tests. */
internal const val SENT_BADGE = "sentBadge"

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun imeVisible(): Boolean = WindowInsets.isImeVisible

/** "Badge preview, bank 1, Scroll left: TALK NERDY TO ME heart": the effect and what it shows. */
@Composable
private fun previewDescription(index: Int, bank: Bank?): String {
    if (bank == null) return stringResource(R.string.bank, index + 1)
    val shows = when {
        bank.mode == BankMode.ANIMATION -> pluralStringResource(R.plurals.frames, bank.frames.size, bank.frames.size)
        BankMode.isSingleMessage(bank.mode) -> spoken(bank.messages.firstOrNull().orEmpty())
        else -> bank.messages.filter { it.isNotBlank() }.joinToString(", ") { spoken(it) }
    }
    return stringResource(R.string.preview, index + 1, modeName(bank.mode), shows)
}

@Composable
private fun TipRow(onClose: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.tertiaryContainer) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.tip_otg), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = onClose) { Text(stringResource(R.string.got_it)) }
        }
    }
}

/** Under a field: shortcodes with no drawing, and characters the phone font draws with a way to swap them. */
@Composable
private fun HintLines(hints: MessageHints, onPick: (MessageHints.Mark) -> Unit) {
    Column(Modifier.padding(start = 4.dp, top = 2.dp)) {
        hints.unknown.distinctBy { it.text }.forEach {
            Text(stringResource(R.string.hint_unknown, it.text), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        hints.fallbacks.firstOrNull()?.let { first ->
            val characters = hints.fallbacks.map { it.text }.distinct().joinToString(" ")
            Text(stringResource(R.string.hint_rough, characters), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            // Selecting needs the hint's offsets to match the field.
            if (hints.aligned) TextButton(onClick = { onPick(first) }) { Text(stringResource(R.string.hint_pick)) }
        }
    }
}

/** Underlines [marks] in a field: characters the phone font draws and shortcodes with no drawing. */
private data class Underlined(val marks: List<IntRange>) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val styled = buildAnnotatedString {
            append(text)
            for (mark in marks) {
                if (mark.last < text.length) addStyle(SpanStyle(textDecoration = TextDecoration.Underline), mark.first, mark.last + 1)
            }
        }
        return TransformedText(styled, OffsetMapping.Identity)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StudioTopBar(state: StudioState, onSwitch: (String) -> Unit, onNew: (Int) -> Unit, onArrange: () -> Unit, onUsbTest: () -> Unit, onLibrary: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    TopAppBar(
        title = {
            Box {
                TextButton(onClick = { open = true }) {
                    Text(state.project?.name ?: stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge)
                }
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    state.projects.forEach { info ->
                        DropdownMenuItem(text = { Text(info.name) }, onClick = { open = false; onSwitch(info.id) })
                    }
                    listOf("Party A", "Party B").forEachIndexed { index, name ->
                        DropdownMenuItem(text = { Text(stringResource(R.string.new_from_preset, name)) }, onClick = { open = false; onNew(index) })
                    }
                }
            }
        },
        actions = {
            TextButton(onClick = onArrange) { Text(stringResource(R.string.arrange)) }
            Box {
                val label = stringResource(R.string.more)
                TextButton(onClick = { more = true }, modifier = Modifier.semantics { contentDescription = label }) { Text("⋮") }
                DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.library)) }, onClick = { more = false; onLibrary() })
                    DropdownMenuItem(text = { Text(stringResource(R.string.usb_test)) }, onClick = { more = false; onUsbTest() })
                }
            }
        },
    )
}

@Composable
private fun NotShownHeader(effect: String, onBackToScroll: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 4.dp)) {
        Text(stringResource(R.string.not_shown_with, effect), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        TextButton(onClick = onBackToScroll) { Text(stringResource(R.string.back_to_scroll)) }
    }
}

@Composable
private fun UpdateRow(version: String, url: String) {
    val uri = LocalUriHandler.current
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(12.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.update_ready, version), Modifier.weight(1f))
            TextButton(onClick = { uri.openUri(url) }) { Text(stringResource(R.string.get_it)) }
        }
    }
}

/** Message [message] found too few empty banks for its own effect; it needs [needed]. */
private data class NoRoom(val message: Int, val needed: Int)

/** Says how many empty banks a message needs, under the message; the sheet that asked has closed, so it scrolls into view. */
@Composable
private fun NoRoomNote(needed: Int) {
    val requester = remember { BringIntoViewRequester() }
    LaunchedEffect(needed) {
        withFrameNanos { } // laid out first, so there is a place to bring into view
        requester.bringIntoView()
    }
    Text(
        pluralStringResource(R.plurals.message_effect_none, needed, needed),
        Modifier.bringIntoViewRequester(requester),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error,
    )
}

/** "Badge space 84%" over a row of lights: how full the badge's memory is. */
@Composable
private fun BadgeMemory(budget: Budget?) = BadgeSpaceMeter(budget, MaterialTheme.typography.labelLarge)

/** "Scroll left · speed 4": the bank's effect and speed, which hold for every message in it. */
@Composable
private fun effectLine(bank: Bank): String = stringResource(R.string.effect_summary, modeName(bank.mode), bank.speed)

/** "6 messages · 13% of memory": what the bank holds and how much of the memory it takes. */
@Composable
private fun contentsLine(bank: Bank, share: Int?): String {
    val holds = when {
        Banks.isEmpty(bank) -> stringResource(R.string.empty)
        bank.mode == BankMode.ANIMATION -> pluralStringResource(R.plurals.frames, bank.frames.size, bank.frames.size)
        else -> pluralStringResource(R.plurals.messages, bank.messages.size, bank.messages.size)
    }
    return if (share == null) holds else stringResource(R.string.contents_share, holds, share)
}

/** A bank's number, its effect and speed, and what it holds; [trailing] is a thumbnail or the Effects button. */
@Composable
private fun BankHeader(index: Int, bank: Bank, share: Int?, open: Boolean, trailing: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(40.dp).background(if (open) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                stringResource(R.string.bank_short, index + 1),
                style = MaterialTheme.typography.labelLarge,
                color = if (open) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(effectLine(bank), style = MaterialTheme.typography.titleSmall)
            Text(contentsLine(bank, share), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        trailing()
    }
}

/** A closed bank: one row with a still thumbnail; tapping it opens the bank. */
@Composable
private fun BankRow(index: Int, bank: Bank, thumbnail: Bitmap1?, share: Int?, onOpen: () -> Unit) {
    // An animation bank or a blank first message has nothing to read after the contents.
    val first = bank.messages.firstOrNull().orEmpty().takeIf { bank.mode != BankMode.ANIMATION && it.isNotBlank() }
    val summary = stringResource(R.string.bank_row, index + 1, effectLine(bank), contentsLine(bank, share))
    val description = if (first == null) summary else stringResource(R.string.bank_row_message, summary, spoken(first))
    Surface(
        onClick = onOpen,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = description },
    ) {
        Box(Modifier.padding(12.dp)) {
            BankHeader(index, bank, share, open = false) {
                LedThumbnail(thumbnail, columns = 30, start = thumbnailStart(thumbnail?.width ?: 0, 30, bank.mode), modifier = Modifier.width(104.dp).height(28.dp))
            }
        }
    }
}

/** The open bank, unfolded: its header with the Effects button, then [content] (preview and messages). */
@Composable
private fun OpenBank(index: Int, bank: Bank, share: Int?, onEffects: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            BankHeader(index, bank, share, open = true) {
                FilledTonalButton(onClick = onEffects) { Text(stringResource(R.string.effects)) }
            }
            content()
        }
    }
}

@Composable
private fun MessageField(
    index: Int,
    value: TextFieldValue,
    hidden: Boolean,
    marks: List<IntRange>,
    requester: FocusRequester,
    onChange: (TextFieldValue) -> Unit,
    onFocus: () -> Unit,
    onRemove: (() -> Unit)?,
    onEffects: (() -> Unit)?,
) {
    Column {
        if (hidden) Text(stringResource(R.string.not_shown), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = value,
                onValueChange = onChange,
                label = { Text(stringResource(R.string.message, index + 1)) },
                visualTransformation = if (marks.isEmpty()) VisualTransformation.None else Underlined(marks),
                modifier = Modifier.weight(1f).focusRequester(requester).onFocusChanged { if (it.isFocused) onFocus() },
            )
            if (onRemove != null || onEffects != null) {
                Box {
                    var open by remember { mutableStateOf(false) }
                    val label = stringResource(R.string.message_actions, index + 1)
                    TextButton(onClick = { open = true }, modifier = Modifier.semantics { contentDescription = label }) { Text("⋮") }
                    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                        onEffects?.let { DropdownMenuItem(text = { Text(stringResource(R.string.effects)) }, onClick = { open = false; it() }) }
                        onRemove?.let { DropdownMenuItem(text = { Text(stringResource(R.string.remove)) }, onClick = { open = false; it() }) }
                    }
                }
            }
        }
    }
}

/** The message fields' cursors as plain values: index, text, selection start and end for each. */
private val FieldsSaver = Saver<SnapshotStateMap<Int, TextFieldValue>, ArrayList<Any>>(
    save = { fields ->
        ArrayList<Any>().apply {
            fields.forEach { (index, value) -> addAll(listOf(index, value.text, value.selection.start, value.selection.end)) }
        }
    },
    restore = { saved ->
        // Saved state that does not read as fields starts empty rather than failing the screen.
        runCatching {
            mutableStateMapOf<Int, TextFieldValue>().apply {
                saved.chunked(4).forEach { (index, text, start, end) -> put(index as Int, TextFieldValue(text as String, TextRange(start as Int, end as Int))) }
            }
        }.getOrElse { mutableStateMapOf() }
    },
)

@Composable
private fun EmojiBar(choices: List<EmojiChoice>, onPick: (String) -> Unit, onDraw: () -> Unit) {
    LazyRow(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        contentPadding = PaddingValues(horizontal = 12.dp),
    ) {
        items(choices, key = { it.name }) { choice ->
            val label = stringResource(R.string.badge_emoji, choice.name.replace('_', ' '))
            Column(
                Modifier.width(56.dp).heightIn(min = 48.dp).clickable { onPick(choice.insert) }.semantics { contentDescription = label },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                PixelArt(choice.bitmap, Modifier.size(width = 48.dp, height = 24.dp))
                Text(choice.emoji ?: ":${choice.name}:", style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
        }
        // Last in the bar: a sprite of your own, drawn in the pixel editor, joins the bar when saved. The
        // key has a colon, which no sprite name can, so an own sprite called "draw" keeps its own key.
        item(key = ":draw") {
            TextButton(onClick = onDraw, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.draw)) }
        }
    }
}

/** A badge drawing as small square lights on the dark panel. */
@Composable
internal fun PixelArt(bitmap: Bitmap1, modifier: Modifier) {
    Canvas(modifier.background(Color(0xFF111111), RoundedCornerShape(4.dp))) {
        val pitch = minOf(size.width / bitmap.width.coerceAtLeast(1), size.height / Bitmap1.HEIGHT)
        val left = (size.width - pitch * bitmap.width) / 2
        val top = (size.height - pitch * Bitmap1.HEIGHT) / 2
        for (y in 0 until Bitmap1.HEIGHT) for (x in 0 until bitmap.width) {
            if (bitmap[x, y]) {
                drawRect(LED_ON, topLeft = Offset(left + x * pitch, top + y * pitch), size = Size(pitch * 0.9f, pitch * 0.9f))
            }
        }
    }
}

@Composable
private fun SendBarView(bar: SendBar?, onSend: () -> Unit) {
    val context = LocalContext.current
    val content = bar?.content
    val unplugged = bar != null && !bar.connected && content !is ContentState.Sending && content !is ContentState.TooLarge
    val status = when (content) {
        null -> ""
        is ContentState.Sending -> stringResource(R.string.sending)
        is ContentState.TooLarge -> if (content.overByColumns > 0) {
            pluralStringResource(R.plurals.too_large, content.overByColumns, content.overByColumns)
        } else {
            pluralStringResource(R.plurals.too_many_frames, content.banksOverFrames.size, content.banksOverFrames.joinToString())
        }
        else -> if (bar?.connected != true) {
            stringResource(R.string.plug_in)
        } else {
            when (content) {
                is ContentState.UpToDate -> stringResource(R.string.up_to_date, DateFormat.getTimeFormat(context).format(Date(content.at)))
                ContentState.LastSendFailed -> stringResource(R.string.last_send_failed)
                else -> stringResource(R.string.changes_not_sent)
            }
        }
    }
    Surface(tonalElevation = 3.dp) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (unplugged) BadgeDrawing(Modifier.padding(end = 8.dp).size(width = 56.dp, height = 18.dp), cable = true)
                Text(status, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }
            Button(onClick = onSend, enabled = bar?.canSend == true, modifier = Modifier.fillMaxWidth().height(56.dp).padding(top = 4.dp)) {
                Text(stringResource(R.string.send_all))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SendSheetView(sheet: SendSheet, onRetry: () -> Unit, onClose: () -> Unit) {
    // The remembered sheet state keeps its first callback, so the callback reads the current sheet.
    val current by rememberUpdatedState(sheet)
    // It may always open; while sending it may not be swiped or backed away.
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { it != SheetValue.Hidden || current !is SendSheet.Sending },
    )
    // The success moment plays once per send. The flag lives here, in the screen's saved state:
    // the sheet's own window keeps none across a rotation. Any state but Sent ends that send.
    var played by rememberSaveable { mutableStateOf(false) }
    SideEffect { if (sheet != SendSheet.Sent) played = false }
    ModalBottomSheet(onDismissRequest = onClose, sheetState = sheetState) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp).semantics { liveRegion = LiveRegionMode.Polite },
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (sheet) {
                is SendSheet.Sending -> {
                    Text(stringResource(R.string.sheet_sending), style = MaterialTheme.typography.headlineSmall)
                    if (sheet.total > 0) {
                        LedDotBar(sheet.sent.toFloat() / sheet.total)
                        Text(stringResource(R.string.sheet_block, sheet.sent, sheet.total), style = MaterialTheme.typography.bodySmall)
                    } else {
                        LedDotBar(null)
                        Text(stringResource(R.string.sheet_permission))
                    }
                }
                SendSheet.Sent -> {
                    val haptic = LocalHapticFeedback.current
                    val rise = remember { Animatable(if (played) 1f else 0f) }
                    LaunchedEffect(Unit) {
                        if (!played) {
                            played = true
                            haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                            rise.animateTo(1f, tween(300, easing = EaseOut))
                        }
                    }
                    LedDotBar(1f)
                    Text(stringResource(R.string.sheet_sent), style = MaterialTheme.typography.headlineSmall)
                    BadgeDrawing(
                        Modifier
                            .align(Alignment.CenterHorizontally)
                            .testTag(SENT_BADGE)
                            .widthIn(max = 280.dp)
                            .fillMaxWidth(0.7f)
                            .aspectRatio(3f)
                            .graphicsLayer {
                                alpha = rise.value
                                translationY = (1 - rise.value) * 24.dp.toPx()
                            },
                        highlightButton = true,
                    )
                    Text(stringResource(R.string.sheet_step_unplug))
                    Text(stringResource(R.string.sheet_step_button))
                    Button(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.done)) }
                }
                is SendSheet.Failed -> {
                    Text(stringResource(R.string.sheet_failed), style = MaterialTheme.typography.headlineSmall)
                    Text(sheet.text, textAlign = TextAlign.Start)
                    Button(onClick = onRetry, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.retry)) }
                    OutlinedButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.close)) }
                }
            }
        }
    }
}
