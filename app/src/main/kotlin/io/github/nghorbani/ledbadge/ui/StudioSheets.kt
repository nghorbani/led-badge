package io.github.nghorbani.ledbadge.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import io.github.nghorbani.ledbadge.R
import io.github.nghorbani.ledbadge.core.Bank
import io.github.nghorbani.ledbadge.core.BankMode
import io.github.nghorbani.ledbadge.core.BadgeLimits
import io.github.nghorbani.ledbadge.core.Budget
import io.github.nghorbani.ledbadge.core.DeviceFacts
import io.github.nghorbani.ledbadge.core.Project
import io.github.nghorbani.ledbadge.studio.Effect
import io.github.nghorbani.ledbadge.studio.Effects
import io.github.nghorbani.ledbadge.studio.SpeedKind
import kotlin.math.roundToInt

/** The name of an effect as the app shows it: "Scroll left", "Laser". */
@Composable
fun modeName(mode: Int): String = stringResource(
    when (mode) {
        BankMode.SCROLL_LEFT -> R.string.mode_scroll_left
        BankMode.SCROLL_RIGHT -> R.string.mode_scroll_right
        BankMode.SCROLL_UP -> R.string.mode_scroll_up
        BankMode.SCROLL_DOWN -> R.string.mode_scroll_down
        BankMode.STILL -> R.string.mode_still
        BankMode.ANIMATION -> R.string.mode_animation
        BankMode.DROP -> R.string.mode_drop
        BankMode.CURTAIN -> R.string.mode_curtain
        else -> R.string.mode_laser
    },
)

/**
 * The Effects sheet: what the open bank shows and how. Nothing changes until "Done"; back or a
 * swipe down cancels. A one-message effect on a bank with several messages asks first. With
 * [message] it is that message's own effect, which gives the message a bank of its own; a message
 * is text, so the Text or Animation choice and the question are left out.
 */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun EffectsSheet(bank: Bank, onDone: (Effect) -> Unit, onDismiss: () -> Unit, message: Int? = null) {
    var draft by remember(bank) { mutableStateOf(Effects.of(bank)) }
    var asking by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (message == null) {
                Text(stringResource(R.string.effects), style = MaterialTheme.typography.headlineSmall)
            } else {
                Text(stringResource(R.string.effects_for_message, message + 1), style = MaterialTheme.typography.headlineSmall)
                Text(stringResource(R.string.message_effect_note), style = MaterialTheme.typography.bodyMedium)
            }
            val animation = draft.mode == BankMode.ANIMATION
            if (message == null) Text(stringResource(R.string.effects_shows), style = MaterialTheme.typography.labelLarge)
            if (message == null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = !animation,
                    onClick = { if (animation) draft = draft.copy(mode = if (bank.mode == BankMode.ANIMATION) BankMode.SCROLL_LEFT else bank.mode) },
                    label = { Text(stringResource(R.string.effects_text)) },
                )
                FilterChip(
                    selected = animation,
                    onClick = { draft = draft.copy(mode = BankMode.ANIMATION) },
                    label = { Text(stringResource(R.string.mode_animation)) },
                )
            }
            if (!animation) {
                val scrolling = draft.mode in BankMode.SCROLL
                Text(stringResource(R.string.effects_effect), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = scrolling,
                        onClick = { if (!scrolling) draft = draft.copy(mode = BankMode.SCROLL_LEFT) },
                        label = { Text(stringResource(R.string.mode_scroll)) },
                    )
                    for (mode in listOf(BankMode.STILL, BankMode.DROP, BankMode.CURTAIN, BankMode.LASER)) {
                        FilterChip(selected = draft.mode == mode, onClick = { draft = draft.copy(mode = mode) }, label = { Text(modeName(mode)) })
                    }
                }
                if (scrolling) {
                    Text(stringResource(R.string.effects_direction), style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val directions = listOf(
                            BankMode.SCROLL_LEFT to R.string.direction_left,
                            BankMode.SCROLL_RIGHT to R.string.direction_right,
                            BankMode.SCROLL_UP to R.string.direction_up,
                            BankMode.SCROLL_DOWN to R.string.direction_down,
                        )
                        for ((mode, label) in directions) {
                            FilterChip(selected = draft.mode == mode, onClick = { draft = draft.copy(mode = mode) }, label = { Text(stringResource(label)) })
                        }
                    }
                }
            }
            SpeedControl(draft, onSpeed = { draft = draft.copy(speed = it) })
            SwitchRow(stringResource(R.string.effects_blink), draft.blink) { draft = draft.copy(blink = it) }
            SwitchRow(stringResource(R.string.effects_border), draft.border) { draft = draft.copy(border = it) }
            Button(
                onClick = { if (message == null && Effects.asksFirst(bank, draft.mode)) asking = true else onDone(draft) },
                modifier = Modifier.fillMaxWidth().height(48.dp),
            ) { Text(stringResource(R.string.done)) }
        }
    }
    if (asking) {
        val name = modeName(draft.mode)
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text(stringResource(R.string.one_message_title, name)) },
            text = { Text(stringResource(R.string.one_message_text, name)) },
            confirmButton = { TextButton(onClick = { asking = false; onDone(draft) }) { Text(stringResource(R.string.one_message_first)) } },
            dismissButton = {
                TextButton(onClick = { asking = false; onDone(draft.copy(mode = bank.mode)) }) { Text(stringResource(R.string.one_message_keep)) }
            },
        )
    }
}

@Composable
private fun SpeedControl(draft: Effect, onSpeed: (Int) -> Unit) {
    val kind = Effects.speedKind(draft.mode)
    Text(
        stringResource(
            when (kind) {
                SpeedKind.SCROLL -> R.string.speed_scroll
                SpeedKind.FRAMES -> R.string.speed_frames
                SpeedKind.EFFECT -> R.string.speed_effect
            },
        ),
        style = MaterialTheme.typography.labelLarge,
    )
    val label = stringResource(R.string.speed_value, draft.speed)
    Slider(
        value = draft.speed.toFloat(),
        onValueChange = { onSpeed(it.roundToInt().coerceIn(BadgeLimits.SPEEDS)) },
        valueRange = 1f..8f,
        steps = 6,
        modifier = Modifier.semantics { contentDescription = label },
    )
    Row {
        Text(stringResource(R.string.speed_slow), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        Text(stringResource(R.string.speed_fast), style = MaterialTheme.typography.bodySmall)
    }
    val locale = LocalConfiguration.current.locales[0]
    val rate = when (kind) {
        SpeedKind.SCROLL -> DeviceFacts.scrollColumnsPerSecond(draft.speed).let { rate ->
            stringResource(if (rate.measured) R.string.rate_columns else R.string.rate_columns_approx, String.format(locale, "%.0f", rate.value))
        }
        SpeedKind.FRAMES -> DeviceFacts.framesPerSecond(draft.speed).let { rate ->
            stringResource(R.string.rate_frames_approx, String.format(locale, "%.1f", rate.value))
        }
        SpeedKind.EFFECT -> null
    }
    if (rate != null) Text(rate, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = onChange, modifier = Modifier.semantics { contentDescription = label })
    }
}

/** What the Arrange sheet does to the project; each call is one edit. */
class ArrangeActions(
    val move: (from: Int, to: Int) -> Unit,
    val duplicate: (Int) -> Boolean,
    val clear: (Int) -> Unit,
    val undoClear: () -> Unit,
    val brightness: (Int) -> Unit,
)

/** The eight banks as rows, the badge's memory as a bar of lights, and the brightness. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArrangeSheet(project: Project, budget: Budget?, cleared: Int?, actions: ArrangeActions, onDismiss: () -> Unit) {
    var full by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(stringResource(R.string.arrange), style = MaterialTheme.typography.headlineSmall)
            budget?.let { BadgeSpace(it) }
            if (cleared != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.bank_cleared, cleared + 1), Modifier.weight(1f))
                    TextButton(onClick = actions.undoClear) { Text(stringResource(R.string.undo)) }
                }
            }
            if (full) Text(stringResource(R.string.no_empty_bank), color = MaterialTheme.colorScheme.error)
            project.banks.forEachIndexed { index, bank ->
                BankRow(
                    index,
                    bank,
                    budget?.byteColumns?.getOrNull(index),
                    actions,
                    // The warning stays only while the last duplicate found no empty bank.
                    onDuplicate = { full = !actions.duplicate(it) },
                    onClear = {
                        full = false
                        actions.clear(it)
                    },
                )
                HorizontalDivider()
            }
            Text(stringResource(R.string.brightness), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (percent in BadgeLimits.BRIGHTNESS.sorted()) {
                    FilterChip(
                        selected = project.brightness == percent,
                        onClick = { actions.brightness(percent) },
                        label = { Text(stringResource(R.string.percent, percent)) },
                    )
                }
            }
        }
    }
}

@Composable
private fun BankRow(index: Int, bank: Bank, byteColumns: Int?, actions: ArrangeActions, onDuplicate: (Int) -> Unit, onClear: (Int) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val content = when {
        bank.mode == BankMode.ANIMATION -> pluralStringResource(R.plurals.frames, bank.frames.size, bank.frames.size)
        bank.messages.all { it.isEmpty() } -> stringResource(R.string.empty)
        else -> bank.messages.first { it.isNotEmpty() }
    }
    Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("${index + 1}", Modifier.width(32.dp), style = MaterialTheme.typography.titleMedium)
        Column(Modifier.weight(1f)) {
            Text(content, maxLines = 1, style = MaterialTheme.typography.bodyLarge)
            val size = byteColumns?.let { pluralStringResource(R.plurals.columns, it * 8, it * 8) }.orEmpty()
            Text(
                listOf(modeName(bank.mode), size).filter { it.isNotEmpty() }.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Box {
            val more = stringResource(R.string.bank_actions, index + 1)
            TextButton(onClick = { menu = true }, modifier = Modifier.semantics { contentDescription = more }) { Text("⋮") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                if (index > 0) DropdownMenuItem(text = { Text(stringResource(R.string.move_up)) }, onClick = { menu = false; actions.move(index, index - 1) })
                if (index < BadgeLimits.BANKS - 1) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.move_down)) }, onClick = { menu = false; actions.move(index, index + 1) })
                }
                DropdownMenuItem(text = { Text(stringResource(R.string.duplicate)) }, onClick = { menu = false; onDuplicate(index) })
                DropdownMenuItem(text = { Text(stringResource(R.string.clear)) }, onClick = { menu = false; onClear(index) })
            }
        }
    }
}

/** How much of the badge's memory [used] byte-columns take, in percent. */
private fun spacePercent(used: Int) = used * 100 / Budget.MAX_BYTE_COLUMNS

/**
 * "Badge space 85%" over a row of lights, amber once the content is over the badge's memory: the
 * line above the banks and the Arrange sheet's meter. Before the first compile it shows nothing used.
 */
@Composable
internal fun BadgeSpaceMeter(budget: Budget?, titleStyle: TextStyle) {
    val used = budget?.totalByteColumns ?: 0
    val over = (budget?.overBy ?: 0) > 0
    Column {
        Text(stringResource(R.string.badge_space, spacePercent(used)), style = titleStyle)
        Spacer(Modifier.height(4.dp))
        val dots = 30
        val lit = (used * dots + Budget.MAX_BYTE_COLUMNS - 1) / Budget.MAX_BYTE_COLUMNS
        Canvas(Modifier.fillMaxWidth().height(14.dp).testTag(BUDGET_LIGHTS)) {
            val pitch = size.width / dots
            val radius = minOf(pitch, size.height) * 0.4f
            for (i in 0 until dots) {
                val color = if (i < lit) (if (over) Color(0xFFFFB300) else LED_ON) else Color(0x33888888)
                drawCircle(color, radius, Offset(pitch * (i + 0.5f), size.height / 2))
            }
        }
    }
}

/** The Arrange sheet's meter, with columns in a details line. */
@Composable
private fun BadgeSpace(budget: Budget) {
    val used = budget.totalByteColumns
    val percent = spacePercent(used)
    BadgeSpaceMeter(budget, MaterialTheme.typography.titleMedium)
    val detail = when {
        budget.overBy > 0 -> pluralStringResource(R.plurals.too_large, budget.overBy * 8, budget.overBy * 8)
        percent > 90 -> stringResource(R.string.almost_full, used * 8, Budget.MAX_BYTE_COLUMNS * 8)
        else -> stringResource(R.string.space_detail, used * 8, Budget.MAX_BYTE_COLUMNS * 8)
    }
    Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
