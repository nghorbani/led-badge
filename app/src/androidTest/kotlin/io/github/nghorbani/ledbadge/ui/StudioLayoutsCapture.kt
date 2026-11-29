package io.github.nghorbani.ledbadge.ui

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.nghorbani.ledbadge.core.BadgeAssets
import io.github.nghorbani.ledbadge.core.BadgeLimits
import io.github.nghorbani.ledbadge.core.BankMode
import io.github.nghorbani.ledbadge.core.BankRenderer
import io.github.nghorbani.ledbadge.core.Bitmap1
import io.github.nghorbani.ledbadge.core.Budget
import io.github.nghorbani.ledbadge.core.Project
import io.github.nghorbani.ledbadge.core.ProjectCompiler
import io.github.nghorbani.ledbadge.core.TextLayout
import io.github.nghorbani.ledbadge.render.PaintGlyphRasterizer
import io.github.nghorbani.ledbadge.ui.theme.BadgeStudioTheme
import io.github.nghorbani.ledbadge.ui.theme.PICKED
import java.io.File
import java.time.LocalDateTime
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Three ways to show the eight memory banks and the messages inside them, rendered with Party A
 * in the picked look for a choice. Static mock-ups, not the app's screen. Run by hand only:
 * `gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.layouts=1`,
 * then `adb pull /sdcard/Android/data/io.github.nghorbani.ledbadge/files/layouts`.
 */
@RunWith(AndroidJUnit4::class)
class StudioLayoutsCapture {
    @get:Rule
    val rule = createComposeRule()

    private enum class Layout { TABS, LIST, MAP }

    @Test
    fun captureTheLayouts() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("layouts") == "1")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val renderer = BankRenderer(TextLayout(BadgeAssets.load(), PaintGlyphRasterizer()))
        val project = BadgeAssets.preset("A")
        val budget = ProjectCompiler(renderer).compile(project, LocalDateTime.of(2026, 11, 29, 12, 0)).budget
        val first = project.banks[0]
        val shown = Shown(
            project,
            budget,
            project.banks.map { renderer.render(it) },
            first.messages.map { renderer.render(first.copy(mode = BankMode.SCROLL_LEFT, messages = listOf(it))) },
        )
        rule.mainClock.autoAdvance = false
        var layout by mutableStateOf(Layout.TABS)
        rule.setContent {
            BadgeStudioTheme(look = PICKED, dark = false) {
                when (layout) {
                    Layout.TABS -> TabsLayout(shown)
                    Layout.LIST -> ListLayout(shown)
                    Layout.MAP -> MapLayout(shown)
                }
            }
        }
        val out = File(context.getExternalFilesDir(null), "layouts").apply { mkdirs() }
        for (next in Layout.entries) {
            layout = next
            rule.mainClock.advanceTimeBy(500)
            rule.waitForIdle()
            val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
            File(out, "layout-${next.name.lowercase()}.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}

/** Party A as the mock-ups show it: bank 1 open, each bank and message drawn once. */
private class Shown(val project: Project, val budget: Budget, val banks: List<Bitmap1?>, val strips: List<Bitmap1?>) {
    val open = 0
    val bank get() = project.banks[open]
}

private fun effectLine(mode: Int, speed: Int, name: String) = "$name · speed $speed"

private fun messageCount(mode: Int, messages: Int, frames: Int) = when {
    mode == BankMode.ANIMATION -> "$frames frames"
    messages == 1 -> "1 message"
    else -> "$messages messages"
}

/** A: today's bank chips, each with a lit thumbnail, and the open bank as one card holding its messages. */
@Composable
private fun TabsLayout(s: Shown) {
    Screen {
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(s.project.banks) { i, _ ->
                    val selected = i == s.open
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                        border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
                    ) {
                        Column(Modifier.width(72.dp).padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("M${i + 1}", style = MaterialTheme.typography.labelLarge)
                            Spacer(Modifier.height(4.dp))
                            LedStrip(s.banks[i], 22, Modifier.fillMaxWidth().height(16.dp), centred = s.project.banks[i].mode !in BankMode.SCROLL)
                        }
                    }
                }
            }
        }
        item { MemoryDots(s.budget) }
        item { LedPreview(s.banks[s.open], PreviewMotion.Still, "") }
        item {
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Bank 1", style = MaterialTheme.typography.titleLarge)
                            Text(effectLine(s.bank.mode, s.bank.speed, modeName(s.bank.mode)), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        FilledTonalButton(onClick = {}) { Text("Effects") }
                    }
                    Text(
                        "These ${s.bank.messages.size} messages scroll one after another, all at speed ${s.bank.speed}. " +
                            "For another effect or speed, give a message its own bank.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    s.bank.messages.forEachIndexed { i, m ->
                        OutlinedTextField(m, {}, label = { Text("Message ${i + 1}") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    }
                    TextButton(onClick = {}) { Text("Add message") }
                }
            }
        }
    }
}

/** B: the badge memory as a list of eight bank rows; the open bank unfolds in place with its messages. */
@Composable
private fun ListLayout(s: Shown) {
    Screen {
        item { MemoryDots(s.budget) }
        itemsIndexed(s.project.banks) { i, bank ->
            val open = i == s.open
            Surface(
                shape = MaterialTheme.shapes.large,
                color = if (open) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainerLow,
                border = if (open) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(40.dp).background(
                                if (open) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer,
                                CircleShape,
                            ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                "M${i + 1}",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (open) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(effectLine(bank.mode, bank.speed, modeName(bank.mode)), style = MaterialTheme.typography.titleSmall)
                            val share = s.budget.byteColumns[i] * 100 / Budget.MAX_BYTE_COLUMNS
                            Text(
                                "${messageCount(bank.mode, bank.messages.size, bank.frames.size)} · $share% of memory",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (open) FilledTonalButton(onClick = {}) { Text("Effects") } else LedStrip(s.banks[i], 30, Modifier.width(104.dp).height(28.dp), centred = bank.mode !in BankMode.SCROLL)
                    }
                    if (open) {
                        LedPreview(s.banks[i], PreviewMotion.Still, "")
                        Text(
                            "Shown one after another, all at speed ${bank.speed}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        bank.messages.forEachIndexed { n, m ->
                            if (n > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("${n + 1}", Modifier.width(28.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                Text(m, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("⋮", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        TextButton(onClick = {}) { Text("Add message") }
                    }
                }
            }
        }
    }
}

/** C: a memory map where each bank takes the room it uses; the messages below as a playlist of lit strips. */
@Composable
private fun MapLayout(s: Shown) {
    Screen {
        item { MemoryMap(s.budget, s.open) }
        item { LedPreview(s.banks[s.open], PreviewMotion.Still, "") }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Bank 1", style = MaterialTheme.typography.titleLarge)
                    Text(effectLine(s.bank.mode, s.bank.speed, modeName(s.bank.mode)), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                FilledTonalButton(onClick = {}) { Text("Effects") }
            }
        }
        item {
            Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.tertiaryContainer) {
                Text(
                    "${s.bank.messages.size} messages, one after another, all at speed ${s.bank.speed}",
                    Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
        itemsIndexed(s.bank.messages) { i, m ->
            Column {
                if (i > 0) Text("then", Modifier.padding(start = 16.dp, bottom = 4.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Column(Modifier.padding(12.dp)) {
                        LedStrip(s.strips[i], 64, Modifier.fillMaxWidth().height(24.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(m, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            TextButton(onClick = {}) { Text("Own bank") }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Screen(content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Party A", style = MaterialTheme.typography.titleLarge) },
                actions = {
                    TextButton(onClick = {}) { Text("Arrange") }
                    TextButton(onClick = {}) { Text("⋮") }
                },
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text("Badge connected · Changes not sent", style = MaterialTheme.typography.bodyMedium)
                    Button(onClick = {}, modifier = Modifier.fillMaxWidth().height(56.dp).padding(top = 4.dp)) { Text("Send all 8 banks to badge") }
                }
            }
        },
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

/** "Badge memory 85%" over a row of lights. */
@Composable
private fun MemoryDots(budget: Budget) {
    val percent = budget.totalByteColumns * 100 / Budget.MAX_BYTE_COLUMNS
    Column {
        Text("Badge memory $percent%", style = MaterialTheme.typography.labelLarge)
        Spacer(Modifier.height(4.dp))
        LedDotBar(budget.totalByteColumns.toFloat() / Budget.MAX_BYTE_COLUMNS)
    }
}

/** The memory as one bar: a block per bank as wide as the room it takes (never too thin to tap), then the free room. */
@Composable
private fun MemoryMap(budget: Budget, open: Int) {
    Column {
        Text("Badge memory", style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth().height(44.dp)) {
            budget.byteColumns.forEachIndexed { i, used ->
                val selected = i == open
                Box(
                    Modifier
                        .weight(maxOf(used, 40).toFloat())
                        .fillMaxHeight()
                        .padding(horizontal = 1.dp)
                        .background(
                            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer,
                            RoundedCornerShape(8.dp),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "${i + 1}",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
            val free = Budget.MAX_BYTE_COLUMNS - budget.totalByteColumns
            if (free > 0) {
                Box(
                    Modifier
                        .weight(free.toFloat())
                        .fillMaxHeight()
                        .padding(horizontal = 1.dp)
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(8.dp)),
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            "${budget.totalByteColumns * 8} of ${Budget.MAX_BYTE_COLUMNS * 8} columns used. Tap a bank to open it.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** [columns] columns of [bitmap] as lights on the dark panel: the start of a scrolling strip, or the middle of a bank's first frame. */
@Composable
private fun LedStrip(bitmap: Bitmap1?, columns: Int, modifier: Modifier, centred: Boolean = false) {
    Canvas(modifier.background(PANEL, RoundedCornerShape(6.dp)).padding(3.dp)) {
        val pitch = minOf(size.width / columns, size.height / Bitmap1.HEIGHT)
        val left = (size.width - pitch * columns) / 2
        val top = (size.height - pitch * Bitmap1.HEIGHT) / 2
        val start = if (centred && bitmap != null) (minOf(bitmap.width, BadgeLimits.FRAME_WIDTH) - columns) / 2 else 0
        for (y in 0 until Bitmap1.HEIGHT) for (c in 0 until columns) {
            val x = start + c
            val lit = bitmap != null && x in 0 until bitmap.width && bitmap[x, y]
            drawCircle(if (lit) LED_ON else LED_OFF, pitch * 0.38f, Offset(left + pitch * (c + 0.5f), top + pitch * (y + 0.5f)))
        }
    }
}
