package io.github.nghorbani.ledbadge.ui

import android.text.format.DateFormat
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.nghorbani.ledbadge.R
import io.github.nghorbani.ledbadge.core.Bank
import io.github.nghorbani.ledbadge.core.BankMode
import io.github.nghorbani.ledbadge.core.Bitmap1
import io.github.nghorbani.ledbadge.core.DeviceFacts
import io.github.nghorbani.ledbadge.send.ContentState
import io.github.nghorbani.ledbadge.send.SendBar
import io.github.nghorbani.ledbadge.studio.Effects
import io.github.nghorbani.ledbadge.studio.MessageHints
import io.github.nghorbani.ledbadge.studio.SendSheet
import io.github.nghorbani.ledbadge.studio.StudioModel
import io.github.nghorbani.ledbadge.studio.StudioState
import java.util.Date
import kotlinx.coroutines.launch

/** The start screen: the open bank's preview, its messages, the badge-emoji bar and the send bar. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudioScreen(model: StudioModel, choices: List<EmojiChoice>, onUsbTest: () -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    // The text fields keep their own cursor; the model holds the text. Reset when the bank changes.
    val fields = remember(state.projectId, state.bank) { mutableStateMapOf<Int, TextFieldValue>() }
    var focused by remember(state.projectId, state.bank) { mutableIntStateOf(0) }
    val focusManager = LocalFocusManager.current
    val requesters = remember(state.projectId, state.bank) { mutableMapOf<Int, FocusRequester>() }
    val bank = state.project?.banks?.getOrNull(state.bank)
    // A sheet belongs to the project it was opened on; another project closes it.
    var effectsOpen by remember(state.projectId) { mutableStateOf(false) }
    var arrangeOpen by remember(state.projectId) { mutableStateOf(false) }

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
            )
        },
        bottomBar = {
            Column(Modifier.navigationBarsPadding().imePadding()) {
                // A lambda, not ::insert: references to a local function compare equal, so the bar would be
                // skipped and keep the first insert with the bank from before a removal.
                if (bank != null && bank.mode != BankMode.ANIMATION) EmojiBar(choices, onPick = { insert(it) })
                if (state.tip && !imeVisible()) TipRow(onClose = model::dismissTip)
                SendBarView(state.bar, onSend = model::send)
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                Modifier.widthIn(max = 600.dp).fillMaxWidth(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                state.offer?.let { offer -> item { UpdateRow(offer.version, offer.url) } }
                if (state.saveFailed) item { Text(stringResource(R.string.save_failed), color = MaterialTheme.colorScheme.error) }
                item { BankChips(state, onSelect = model::selectBank) }
                item {
                    LedPreview(
                        strip = state.preview,
                        motion = bank?.let(::motionOf) ?: PreviewMotion.Still,
                        description = previewDescription(state.bank, bank),
                    )
                }
                if (bank != null) {
                    item { EffectSummary(bank, onOpen = { effectsOpen = true }) }
                    if (bank.mode == BankMode.ANIMATION) {
                        item { Text(pluralStringResource(R.plurals.animation_bank, bank.frames.size, bank.frames.size)) }
                    } else {
                        if (bank.messages.all { it.isEmpty() }) {
                            item { Text(stringResource(R.string.bank_empty, state.bank + 1), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                        val hidden = Effects.hiddenMessages(bank).toSet()
                        // An empty bank offers its first field; typing into it adds the message.
                        itemsIndexed(bank.messages.ifEmpty { listOf("") }) { index, text ->
                            Column {
                                // The messages a one-message effect leaves out are grouped under this line.
                                if (index == 1 && hidden.isNotEmpty()) NotShownHeader(modeName(bank.mode), onBackToScroll = model::backToScroll)
                                val value = fields[index]?.takeIf { it.text == text } ?: TextFieldValue(text, TextRange(text.length))
                                // Hints were found for the text as it was compiled; a newer keystroke waits for its own.
                                val hint = state.hints.getOrNull(index)?.takeIf { it.text == text && !it.isEmpty }
                                val requester = remember { FocusRequester() }
                                SideEffect { requesters[index] = requester }
                                MessageField(
                                    index = index,
                                    value = value,
                                    hidden = index in hidden,
                                    marks = hint?.takeIf { it.aligned }?.let { (it.fallbacks + it.unknown).map { mark -> mark.start until mark.end } }.orEmpty(),
                                    requester = requester,
                                    onChange = { type(index, it) },
                                    onFocus = { focused = index },
                                    onRemove = if (index >= bank.messages.size) null else fun() {
                                        // The fields below move up a place, so no field may keep the focus
                                        // (and the bar's target) of the one removed: the bar types into message 1.
                                        focusManager.clearFocus()
                                        focused = 0
                                        fields.clear()
                                        model.removeMessage(index)
                                    },
                                )
                                hint?.let { HintLines(it, onPick = { mark -> select(index, mark) }) }
                            }
                        }
                        // A one-message effect shows only message 1, so it offers no second field (E7).
                        if (!BankMode.isSingleMessage(bank.mode) && bank.messages.isNotEmpty()) {
                            item { TextButton(onClick = model::addMessage) { Text(stringResource(R.string.add_message)) } }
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
private fun StudioTopBar(state: StudioState, onSwitch: (String) -> Unit, onNew: (Int) -> Unit, onArrange: () -> Unit, onUsbTest: () -> Unit) {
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

@Composable
private fun BankChips(state: StudioState, onSelect: (Int) -> Unit) {
    val banks = state.project?.banks.orEmpty()
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(banks) { index, bank ->
            val label = stringResource(R.string.bank, index + 1) + ", " + spoken(bank.messages.firstOrNull().orEmpty())
            FilterChip(
                selected = index == state.bank,
                onClick = { onSelect(index) },
                label = { Text("${index + 1}") },
                modifier = Modifier.height(48.dp).semantics { contentDescription = label },
            )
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
            if (onRemove != null) {
                val remove = stringResource(R.string.remove_message, index + 1)
                TextButton(onClick = onRemove, modifier = Modifier.semantics { contentDescription = remove }) { Text("✕") }
            }
        }
    }
}

@Composable
private fun EmojiBar(choices: List<EmojiChoice>, onPick: (String) -> Unit) {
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
    }
}

/** A badge drawing as small square lights on the dark panel. */
@Composable
private fun PixelArt(bitmap: Bitmap1, modifier: Modifier) {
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
