package io.github.nghorbani.ledbadge.ui

import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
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
                SendBarView(state.bar, onSend = model::send)
            }
        },
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxWidth(),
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
                    description = stringResource(R.string.preview, state.bank + 1, bank?.messages?.firstOrNull().orEmpty()),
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
                    itemsIndexed(bank.messages) { index, text ->
                        Column {
                            // The messages a one-message effect leaves out are grouped under this line.
                            if (index == 1 && hidden.isNotEmpty()) NotShownHeader(modeName(bank.mode), onBackToScroll = model::backToScroll)
                            val value = fields[index]?.takeIf { it.text == text } ?: TextFieldValue(text, TextRange(text.length))
                            MessageField(
                                index = index,
                                value = value,
                                hidden = index in hidden,
                                onChange = { type(index, it) },
                                onFocus = { focused = index },
                                onRemove = {
                                    // The fields below move up a place, so no field may keep the focus
                                    // (and the bar's target) of the one removed: the bar types into message 1.
                                    focusManager.clearFocus()
                                    focused = 0
                                    fields.clear()
                                    model.removeMessage(index)
                                },
                            )
                        }
                    }
                    // A one-message effect shows only message 1, so it offers no second field (E7).
                    if (!BankMode.isSingleMessage(bank.mode) || bank.messages.isEmpty()) {
                        item { TextButton(onClick = model::addMessage) { Text(stringResource(R.string.add_message)) } }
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
            val label = stringResource(R.string.bank, index + 1) + ", " + bank.messages.firstOrNull().orEmpty()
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
    onChange: (TextFieldValue) -> Unit,
    onFocus: () -> Unit,
    onRemove: () -> Unit,
) {
    Column {
        if (hidden) Text(stringResource(R.string.not_shown), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = value,
                onValueChange = onChange,
                label = { Text(stringResource(R.string.message, index + 1)) },
                modifier = Modifier.weight(1f).onFocusChanged { if (it.isFocused) onFocus() },
            )
            val remove = stringResource(R.string.remove_message, index + 1)
            TextButton(onClick = onRemove, modifier = Modifier.semantics { contentDescription = remove }) { Text("✕") }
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
                Modifier.width(56.dp).clickable { onPick(choice.insert) }.semantics { contentDescription = label },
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
    val status = when (val content = bar?.content) {
        null -> ""
        is ContentState.Sending -> stringResource(R.string.sending)
        is ContentState.TooLarge -> if (content.overByColumns > 0) {
            pluralStringResource(R.plurals.too_large, content.overByColumns, content.overByColumns)
        } else {
            pluralStringResource(R.plurals.too_many_frames, content.banksOverFrames.size, content.banksOverFrames.joinToString())
        }
        else -> if (!bar.connected) {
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
            Text(status, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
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
    ModalBottomSheet(onDismissRequest = onClose, sheetState = sheetState) {
        Column(
            Modifier.fillMaxWidth().padding(24.dp).semantics { liveRegion = LiveRegionMode.Polite },
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (sheet) {
                is SendSheet.Sending -> {
                    Text(stringResource(R.string.sheet_sending), style = MaterialTheme.typography.headlineSmall)
                    if (sheet.total > 0) {
                        LinearProgressIndicator(progress = { sheet.sent.toFloat() / sheet.total }, modifier = Modifier.fillMaxWidth())
                        Text(stringResource(R.string.sheet_block, sheet.sent, sheet.total), style = MaterialTheme.typography.bodySmall)
                    } else {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text(stringResource(R.string.sheet_permission))
                    }
                }
                SendSheet.Sent -> {
                    Text(stringResource(R.string.sheet_sent), style = MaterialTheme.typography.headlineSmall)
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
