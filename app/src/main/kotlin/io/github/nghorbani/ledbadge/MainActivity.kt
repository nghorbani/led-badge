package io.github.nghorbani.ledbadge

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.nghorbani.ledbadge.ui.DiagnosticsScreen
import io.github.nghorbani.ledbadge.ui.DiagnosticsViewModel
import io.github.nghorbani.ledbadge.ui.StudioScreen
import io.github.nghorbani.ledbadge.ui.StudioViewModel

class MainActivity : ComponentActivity() {
    private val studio: StudioViewModel by viewModels()
    private val diagnostics: DiagnosticsViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            BadgeStudioTheme {
                var usbTest by rememberSaveable { mutableStateOf(false) }
                if (usbTest) {
                    BackHandler { usbTest = false }
                    DiagnosticsScreen(diagnostics)
                } else {
                    val choices by studio.emojiChoices.collectAsStateWithLifecycle()
                    StudioScreen(studio.model, choices, onUsbTest = {
                        diagnostics.refresh()
                        usbTest = true
                    })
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
        studio.onForeground()
    }

    override fun onStop() {
        studio.onBackground()
        super.onStop()
    }
}

/** Placeholder theme until the look is picked: system light or dark, wallpaper colours on Android 12+. */
@Composable
private fun BadgeStudioTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val colors = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(LocalContext.current) else dynamicLightColorScheme(LocalContext.current)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = colors, content = content)
}
