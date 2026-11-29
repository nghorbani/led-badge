package io.github.nghorbani.ledbadge

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.nghorbani.ledbadge.core.SpriteRules
import io.github.nghorbani.ledbadge.ui.DiagnosticsScreen
import io.github.nghorbani.ledbadge.ui.DiagnosticsViewModel
import io.github.nghorbani.ledbadge.ui.LibraryScreen
import io.github.nghorbani.ledbadge.ui.PixelEditorScreen
import io.github.nghorbani.ledbadge.ui.SendState
import io.github.nghorbani.ledbadge.ui.StudioScreen
import io.github.nghorbani.ledbadge.ui.StudioViewModel
import io.github.nghorbani.ledbadge.ui.theme.BadgeStudioTheme

class MainActivity : ComponentActivity() {
    private val studio: StudioViewModel by viewModels()
    private val diagnostics: DiagnosticsViewModel by viewModels()

    /** Plugging the badge in or out while the app is in front updates the send bar at once. */
    private val usbChanges = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            studio.model.refreshConnection()
            diagnostics.refresh()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            BadgeStudioTheme {
                var screen by rememberSaveable { mutableStateOf(Screen.STUDIO) }
                var editing by rememberSaveable(stateSaver = EditTarget.Saver) { mutableStateOf<EditTarget?>(null) }
                // The Studio and the library keep their saved state (the message being edited, its cursor,
                // the library's scroll) while another screen is open, so a sprite drawn meanwhile goes where
                // the cursor was.
                val screens = rememberSaveableStateHolder()
                val target = editing
                if (target != null) {
                    PixelEditorScreen(
                        taken = studio.spriteNames,
                        onSave = if (target.mode == EditMode.EDIT) studio::replaceSprite else studio::addSprite,
                        onClose = {
                            editing = null
                            screen = target.from
                        },
                        start = if (target.mode == EditMode.NEW) null else studio.sprite(target.name),
                        startName = when (target.mode) {
                            EditMode.NEW -> ""
                            EditMode.EDIT -> target.name
                            EditMode.COPY -> SpriteRules.freeName(target.name, studio.spriteNames)
                        },
                        nameFixed = target.mode == EditMode.EDIT,
                    )
                } else if (screen == Screen.USB_TEST) {
                    val test by diagnostics.state.collectAsStateWithLifecycle()
                    // Back waits while the USB test writes the badge, so the Studio cannot start a second transfer.
                    BackHandler {
                        if (test.send !is SendState.Sending) {
                            screen = Screen.STUDIO
                            studio.model.refreshConnection()
                        }
                    }
                    DiagnosticsScreen(diagnostics)
                } else if (screen == Screen.LIBRARY) {
                    val contents by studio.library.collectAsStateWithLifecycle()
                    screens.SaveableStateProvider("library") {
                        LibraryScreen(
                            contents = contents,
                            uses = studio::spriteUses,
                            onEdit = { editing = EditTarget(EditMode.EDIT, it, Screen.LIBRARY) },
                            onCopy = { editing = EditTarget(EditMode.COPY, it, Screen.LIBRARY) },
                            onDraw = { editing = EditTarget(EditMode.NEW, "", Screen.LIBRARY) },
                            onDelete = studio::deleteSprite,
                            onClose = { screen = Screen.STUDIO },
                        )
                    }
                } else {
                    val choices by studio.emojiChoices.collectAsStateWithLifecycle()
                    screens.SaveableStateProvider("studio") {
                        StudioScreen(
                            studio.model,
                            choices,
                            onUsbTest = {
                                diagnostics.refresh()
                                screen = Screen.USB_TEST
                            },
                            onDraw = { editing = EditTarget(EditMode.NEW, "", Screen.STUDIO) },
                            onLibrary = { screen = Screen.LIBRARY },
                        )
                    }
                }
            }
        }
    }

    // Plugging the badge in while the app is open arrives here (launchMode singleTop); the
    // screen stays as it is and only the send bar learns about the badge.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        studio.onForeground()
        diagnostics.refresh()
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        ContextCompat.registerReceiver(this, usbChanges, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        studio.onForeground()
    }

    override fun onStop() {
        unregisterReceiver(usbChanges)
        studio.onBackground()
        super.onStop()
    }
}

private enum class Screen { STUDIO, USB_TEST, LIBRARY }

private enum class EditMode { NEW, EDIT, COPY }

/** What the pixel editor is open on: a new sprite, an own one to edit or a copy of [name]; it goes back to [from]. */
private data class EditTarget(val mode: EditMode, val name: String, val from: Screen) {
    companion object {
        val Saver = listSaver<EditTarget?, String>(
            save = { target -> target?.let { listOf(it.mode.name, it.name, it.from.name) }.orEmpty() },
            // No editor open saves an empty list.
            restore = { saved -> saved.takeIf { it.size == 3 }?.let { EditTarget(EditMode.valueOf(it[0]), it[1], Screen.valueOf(it[2])) } },
        )
    }
}
