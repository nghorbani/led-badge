package io.github.nghorbani.ledbadge.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.nghorbani.ledbadge.R
import io.github.nghorbani.ledbadge.core.Bitmap1
import io.github.nghorbani.ledbadge.core.SpriteNameProblem
import io.github.nghorbani.ledbadge.core.SpriteRules
import io.github.nghorbani.ledbadge.studio.PixelCanvas
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlin.math.floor
import kotlin.math.roundToInt

/** The drawing grid, for tests. */
internal const val PIXEL_GRID = "pixel-grid"

/** The magnified readout under a drawing finger, for tests. */
internal const val PIXEL_LOUPE = "pixel-loupe"

/** The tool rail beside the grid on a wide screen, for tests. */
internal const val PIXEL_RAIL = "pixel-rail"

/** A drawing keeps its lights across a rotation; its undo history starts over. */
private val CanvasSaver = Saver<PixelCanvas, ArrayList<String>>(
    save = { ArrayList(it.image.rows()) },
    restore = { rows -> PixelCanvas(Bitmap1.fromRows(rows, width = rows.firstOrNull()?.length ?: PixelCanvas.NEW_WIDTH)) },
)

/**
 * Draws a sprite on an 11 x W grid of lights. In Draw one finger paints (a stroke that starts on a
 * lit cell darkens) and a magnified readout shows the cells under the finger; in Move it pans the
 * grid; two fingers zoom either way, and a stroke they interrupt is taken back. Clear and leaving
 * with changes ask first. The name becomes the sprite's shortcode; [taken] holds the names in use,
 * and [onSave] stores the sprite (null when saved, else why the name cannot be used). While a save
 * runs the drawing cannot change, so what is saved is what is on screen.
 *
 * The editor starts on [start] (a blank 11 x 11 grid without one) and the name [startName]. With
 * [nameFixed] it edits that own sprite: the name stays and only the lights change. On a screen wider
 * than tall the tools sit in a rail beside the grid.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PixelEditorScreen(
    taken: Set<String>,
    onSave: suspend (String, Bitmap1) -> SpriteNameProblem?,
    onClose: () -> Unit,
    start: Bitmap1? = null,
    startName: String = "",
    nameFixed: Boolean = false,
) {
    val startImage = remember(start) { start ?: PixelCanvas().image }
    var canvas by rememberSaveable(stateSaver = CanvasSaver) { mutableStateOf(PixelCanvas(startImage)) }
    var name by rememberSaveable { mutableStateOf(startName) }
    var moving by rememberSaveable { mutableStateOf(false) }
    var cell by rememberSaveable { mutableFloatStateOf(DEFAULT_CELL) }
    var tried by rememberSaveable { mutableStateOf(false) }
    var refused by rememberSaveable { mutableStateOf<SpriteNameProblem?>(null) }
    var failed by rememberSaveable { mutableStateOf(false) }
    // Not saved across a rotation: the save's coroutine does not survive one, so Save must come back.
    var saving by remember { mutableStateOf(false) }
    var askClear by rememberSaveable { mutableStateOf(false) }
    var askLeave by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val changed = canvas.image != startImage || name != startName
    val problem = refused ?: SpriteRules.nameProblem(name, taken)?.takeIf { !nameFixed && (tried || name.isNotEmpty()) }

    fun leave() = if (changed) askLeave = true else onClose()
    BackHandler(onBack = ::leave)

    // While a save runs, nothing changes the drawing: the sprite saved is the one on screen.
    fun change(next: PixelCanvas) {
        if (!saving) canvas = next
    }

    fun save() {
        tried = true
        refused = null
        failed = false
        // Only the form of the name stops Save here. Whether it is taken is the library's call: it knows
        // when the sprite under that name is this very drawing (a save whose answer a rotation hid).
        if ((!nameFixed && SpriteRules.nameProblem(name, emptySet()) != null) || saving) return
        saving = true
        scope.launch {
            try {
                val answer = onSave(name, canvas.image)
                // The save runs to the end even when this editor left meanwhile; only an editor still
                // on screen acts on its answer, so it never closes one opened since.
                ensureActive()
                if (answer == null) onClose() else refused = answer
            } catch (e: Exception) {
                // A save cut short (the editor left the screen) is not a failure; any other one is shown.
                if (e is CancellationException) throw e
                failed = true
            } finally {
                saving = false
            }
        }
    }

    val grid: @Composable () -> Unit = {
        PixelGrid(
            canvas = canvas,
            moving = moving,
            cellDp = cell,
            onCanvas = ::change,
            onZoom = { factor -> cell = (cell * factor).coerceIn(MIN_CELL, MAX_CELL) },
        )
    }
    val modes: @Composable () -> Unit = {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = !moving, onClick = { moving = false }, label = { Text(stringResource(R.string.pixel_draw)) })
            FilterChip(selected = moving, onClick = { moving = true }, label = { Text(stringResource(R.string.pixel_move)) })
        }
    }
    val tools: @Composable () -> Unit = {
        val free = !saving
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { change(canvas.undo()) }, enabled = free && canvas.canUndo) { Text(stringResource(R.string.undo)) }
            Button(onClick = { change(canvas.redo()) }, enabled = free && canvas.canRedo) { Text(stringResource(R.string.redo)) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { change(canvas.shift(-1, 0)) }, enabled = free) { Text(stringResource(R.string.pixel_left)) }
            OutlinedButton(onClick = { change(canvas.shift(1, 0)) }, enabled = free) { Text(stringResource(R.string.pixel_right)) }
            OutlinedButton(onClick = { change(canvas.shift(0, -1)) }, enabled = free) { Text(stringResource(R.string.pixel_up)) }
            OutlinedButton(onClick = { change(canvas.shift(0, 1)) }, enabled = free) { Text(stringResource(R.string.pixel_down)) }
            OutlinedButton(onClick = { change(canvas.mirror()) }, enabled = free) { Text(stringResource(R.string.pixel_mirror)) }
            OutlinedButton(onClick = { change(canvas.invert()) }, enabled = free) { Text(stringResource(R.string.pixel_invert)) }
            OutlinedButton(onClick = { askClear = true }, enabled = free) { Text(stringResource(R.string.clear)) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val width = canvas.image.width
            OutlinedButton(onClick = { change(canvas.narrow()) }, enabled = free && width > 1) { Text(stringResource(R.string.pixel_narrower)) }
            OutlinedButton(onClick = { change(canvas.widen()) }, enabled = free && width < SpriteRules.MAX_WIDTH) { Text(stringResource(R.string.pixel_wider)) }
            Text(
                pluralStringResource(R.plurals.pixel_columns, width, width),
                Modifier.padding(top = 12.dp),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
    val naming: @Composable () -> Unit = {
        OutlinedTextField(
            value = name,
            onValueChange = { typed ->
                // A shortcode is small letters, digits and underscores; spaces become underscores.
                name = typed.lowercase().replace(' ', '_').take(SpriteRules.MAX_NAME + 1)
                refused = null
            },
            label = { Text(stringResource(R.string.sprite_name)) },
            singleLine = true,
            readOnly = nameFixed,
            enabled = !saving,
            isError = problem != null,
            supportingText = {
                Text(
                    when (problem) {
                        null -> when {
                            nameFixed -> stringResource(R.string.sprite_name_fixed, name)
                            name.isEmpty() -> stringResource(R.string.sprite_name_hint)
                            else -> stringResource(R.string.sprite_name_use, name)
                        }
                        SpriteNameProblem.EMPTY -> stringResource(R.string.sprite_name_empty)
                        SpriteNameProblem.CHARACTERS -> stringResource(R.string.sprite_name_characters)
                        SpriteNameProblem.TOO_LONG -> stringResource(R.string.sprite_name_too_long)
                        SpriteNameProblem.TAKEN -> stringResource(R.string.sprite_name_taken, name)
                    },
                )
            },
            modifier = Modifier.fillMaxWidth(),
        )
        if (failed) Text(stringResource(R.string.sprite_save_failed), color = MaterialTheme.colorScheme.error)
        Button(onClick = ::save, enabled = !saving, modifier = Modifier.fillMaxWidth().height(48.dp)) {
            Text(stringResource(if (saving) R.string.saving else R.string.save))
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (nameFixed) stringResource(R.string.edit_sprite, startName) else stringResource(R.string.draw_sprite)) },
                actions = { TextButton(onClick = ::leave) { Text(stringResource(R.string.close)) } },
            )
        },
    ) { padding ->
        // The layout is chosen from the room without the keyboard: measured with it, a screen that turns
        // wider than tall when the keyboard opens would move the name field and close the keyboard again.
        BoxWithConstraints(Modifier.padding(padding).fillMaxSize()) {
            val spacing = Arrangement.spacedBy(12.dp)
            if (maxWidth > maxHeight && maxWidth >= RAIL_MIN_WIDTH) {
                // Landscape: the grid takes the room left of a rail that holds the tools and the name.
                Row(Modifier.fillMaxSize().imePadding().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = spacing) {
                        grid()
                        modes()
                    }
                    Column(
                        Modifier.width(RAIL_WIDTH).fillMaxHeight().verticalScroll(rememberScrollState()).testTag(PIXEL_RAIL),
                        verticalArrangement = spacing,
                    ) {
                        tools()
                        naming()
                    }
                }
            } else {
                Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = spacing) {
                    grid()
                    modes()
                    tools()
                    naming()
                }
            }
        }
    }

    if (askClear) {
        AlertDialog(
            onDismissRequest = { askClear = false },
            title = { Text(stringResource(R.string.pixel_clear_question)) },
            confirmButton = { TextButton(onClick = { askClear = false; change(canvas.clear()) }) { Text(stringResource(R.string.clear)) } },
            dismissButton = { TextButton(onClick = { askClear = false }) { Text(stringResource(R.string.keep)) } },
        )
    }
    if (askLeave) {
        AlertDialog(
            onDismissRequest = { askLeave = false },
            title = { Text(stringResource(R.string.pixel_leave_question)) },
            confirmButton = { TextButton(onClick = { askLeave = false; onClose() }) { Text(stringResource(R.string.leave)) } },
            dismissButton = { TextButton(onClick = { askLeave = false }) { Text(stringResource(R.string.keep_drawing)) } },
        )
    }
}

/** The grid of lights; it scrolls sideways when wider than the screen. */
@Composable
private fun PixelGrid(canvas: PixelCanvas, moving: Boolean, cellDp: Float, onCanvas: (PixelCanvas) -> Unit, onZoom: (Float) -> Unit) {
    val image = canvas.image
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    val cellPx = with(density) { cellDp.dp.toPx() }
    // The gesture runs as long as the finger is down; it must see the canvas and cell size of each new
    // frame. Keying it on the cell size instead would restart it at every zoom step of a pinch.
    val current by rememberUpdatedState(canvas)
    val cellNow by rememberUpdatedState(cellPx)
    // Where a drawing finger is, in grid pixels; the readout shows the cells it covers.
    var finger by remember { mutableStateOf<Offset?>(null) }
    val label = pluralStringResource(R.plurals.pixel_grid, image.width, image.width)
    Box(
        Modifier
            .fillMaxWidth()
            .background(PANEL, RoundedCornerShape(12.dp))
            .padding(8.dp)
            .horizontalScroll(scroll, enabled = false),
    ) {
        Canvas(
            Modifier
                .size(width = (cellDp * image.width).dp, height = (cellDp * Bitmap1.HEIGHT).dp)
                .testTag(PIXEL_GRID)
                .semantics { contentDescription = label }
                .pointerInput(moving) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val before = current
                        // The stroke keeps its own canvas: two moves within one frame must not paint on a stale one.
                        var working = before
                        var stroke: Boolean? = null
                        var last: Pair<Int, Int>? = null
                        var zooming = false
                        fun paintAt(at: Offset) {
                            finger = at
                            val x = floor(at.x / cellNow).toInt()
                            val y = floor(at.y / cellNow).toInt()
                            val from = last
                            last = x to y
                            val inside = x in 0 until working.image.width && y in 0 until Bitmap1.HEIGHT
                            // The first cell on the grid decides: a stroke that starts on a light darkens, else it lights.
                            val on = stroke ?: if (inside) !working.image[x, y] else return
                            if (stroke == null) working = working.begin()
                            stroke = on
                            // A fast finger skips cells between two touches; the line fills them in.
                            working = if (from == null) working.paint(x, y, on) else working.line(from.first, from.second, x, y, on)
                            onCanvas(working)
                        }
                        try {
                            if (!moving) paintAt(down.position)
                            down.consume()
                            while (true) {
                                val event = awaitPointerEvent()
                                val pressed = event.changes.filter { it.pressed }
                                if (pressed.isEmpty()) break
                                if (pressed.size > 1) {
                                    // Two fingers zoom and pan; a stroke they cut into is taken back. The finger left
                                    // after a pinch draws nothing until it lifts, so a pinch leaves no stray stroke.
                                    if (!zooming && stroke != null) onCanvas(before)
                                    zooming = true
                                    finger = null
                                    onZoom(event.calculateZoom())
                                    scroll.dispatchRawDelta(-event.calculatePan().x)
                                } else if (!zooming) {
                                    val change = pressed.first()
                                    if (moving) scroll.dispatchRawDelta(-(change.position.x - change.previousPosition.x)) else paintAt(change.position)
                                }
                                event.changes.forEach { it.consume() }
                            }
                        } finally {
                            finger = null
                        }
                    }
                },
        ) {
            val radius = cellPx * 0.38f
            for (y in 0 until Bitmap1.HEIGHT) for (x in 0 until image.width) {
                val centre = Offset(cellPx * (x + 0.5f), cellPx * (y + 0.5f))
                drawCircle(if (image[x, y]) LED_ON else LED_OFF, radius, centre)
            }
            // A faint frame every 8 columns helps count across a wide sprite.
            for (x in 8 until image.width step 8) {
                drawRect(GRID_MARK, Offset(cellPx * x - 0.5f, 0f), Size(1f, size.height))
            }
        }
        finger?.let { at -> Loupe(image, at, cellPx) }
    }
}

/**
 * The cells around the finger, magnified: the finger hides the light it is on. The readout sits
 * above the finger, or below it near the top edge, inside the grid's panel.
 */
@Composable
private fun Loupe(image: Bitmap1, at: Offset, cellPx: Float) {
    val density = LocalDensity.current
    val sizePx = with(density) { LOUPE_SIZE.toPx() }
    val gapPx = with(density) { 16.dp.toPx() }
    val x = (at.x - sizePx / 2).coerceAtLeast(0f)
    val y = if (at.y - gapPx - sizePx >= 0f) at.y - gapPx - sizePx else at.y + gapPx
    val label = stringResource(R.string.pixel_loupe)
    Canvas(
        Modifier
            .offset { IntOffset(x.roundToInt(), y.roundToInt()) }
            .size(LOUPE_SIZE)
            .background(Color.Black, RoundedCornerShape(8.dp))
            .border(2.dp, LED_ON, RoundedCornerShape(8.dp))
            .testTag(PIXEL_LOUPE)
            .semantics { contentDescription = label },
    ) {
        val cx = floor(at.x / cellPx).toInt()
        val cy = floor(at.y / cellPx).toInt()
        val reach = LOUPE_CELLS / 2
        val pitch = size.width / LOUPE_CELLS
        for (dy in -reach..reach) for (dx in -reach..reach) {
            val px = cx + dx
            val py = cy + dy
            val inside = px in 0 until image.width && py in 0 until Bitmap1.HEIGHT
            if (!inside) continue
            val centre = Offset(pitch * (dx + reach + 0.5f), pitch * (dy + reach + 0.5f))
            drawCircle(if (image[px, py]) LED_ON else LED_OFF, pitch * 0.4f, centre)
        }
        // The cell under the finger is framed.
        drawRect(Color.White, Offset(pitch * reach, pitch * reach), Size(pitch, pitch), style = Stroke(2f))
    }
}

private const val DEFAULT_CELL = 28f
private const val MIN_CELL = 24f
private const val MAX_CELL = 64f
private const val LOUPE_CELLS = 5
private val LOUPE_SIZE = 100.dp
private val RAIL_WIDTH = 280.dp
private val RAIL_MIN_WIDTH = 600.dp
private val GRID_MARK = Color(0x33FFFFFF)
