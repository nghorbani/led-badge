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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.nghorbani.ledbadge.ui.DiagnosticsScreen
import io.github.nghorbani.ledbadge.ui.DiagnosticsViewModel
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
                var usbTest by rememberSaveable { mutableStateOf(false) }
                var drawing by rememberSaveable { mutableStateOf(false) }
                // The Studio keeps its saved state (the message being edited, its cursor) while another
                // screen is open, so a sprite drawn meanwhile goes where the cursor was.
                val screens = rememberSaveableStateHolder()
                if (drawing) {
                    PixelEditorScreen(
                        taken = studio.spriteNames,
                        onSave = studio::addSprite,
                        onClose = { drawing = false },
                    )
                } else if (usbTest) {
                    val test by diagnostics.state.collectAsStateWithLifecycle()
                    // Back waits while the USB test writes the badge, so the Studio cannot start a second transfer.
                    BackHandler {
                        if (test.send !is SendState.Sending) {
                            usbTest = false
                            studio.model.refreshConnection()
                        }
                    }
                    DiagnosticsScreen(diagnostics)
                } else {
                    val choices by studio.emojiChoices.collectAsStateWithLifecycle()
                    screens.SaveableStateProvider("studio") {
                        StudioScreen(
                            studio.model,
                            choices,
                            onUsbTest = {
                                diagnostics.refresh()
                                usbTest = true
                            },
                            onDraw = { drawing = true },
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
