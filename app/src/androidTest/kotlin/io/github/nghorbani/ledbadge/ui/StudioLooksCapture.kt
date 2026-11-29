package io.github.nghorbani.ledbadge.ui

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.nghorbani.ledbadge.core.BadgeAssets
import io.github.nghorbani.ledbadge.core.BankRenderer
import io.github.nghorbani.ledbadge.core.ProjectCompiler
import io.github.nghorbani.ledbadge.core.TextLayout
import io.github.nghorbani.ledbadge.data.ProjectStore
import io.github.nghorbani.ledbadge.render.PaintGlyphRasterizer
import io.github.nghorbani.ledbadge.send.LastSent
import io.github.nghorbani.ledbadge.send.LastSentStore
import io.github.nghorbani.ledbadge.send.SendLedger
import io.github.nghorbani.ledbadge.studio.StudioModel
import io.github.nghorbani.ledbadge.studio.StudioSession
import io.github.nghorbani.ledbadge.ui.theme.BadgeStudioTheme
import io.github.nghorbani.ledbadge.ui.theme.Look
import io.github.nghorbani.ledbadge.ui.theme.PICKED
import io.github.nghorbani.ledbadge.update.HttpReply
import io.github.nghorbani.ledbadge.update.UpdateChecker
import io.github.nghorbani.ledbadge.update.UpdateSchedule
import io.github.nghorbani.ledbadge.update.UpdateStateStore
import io.github.nghorbani.ledbadge.usb.SendResult
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Renders the Studio in every look, light and dark, plus 200 % text and a 360 dp wide screen in
 * the picked look, as PNGs for DESIGN.md. Run by hand only:
 * `gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.looks=1`,
 * then `adb pull /sdcard/Android/data/io.github.nghorbani.ledbadge/files/looks`.
 */
@RunWith(AndroidJUnit4::class)
class StudioLooksCapture {
    @get:Rule
    val rule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val dir = File(context.cacheDir, "looks-${System.nanoTime()}")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @After
    fun cleanUp() {
        scope.cancel()
        dir.deleteRecursively()
    }

    private companion object {
        const val RELEASE = """{"tag_name":"v0.4.0","assets":[{"name":"BadgeStudio-0.4.0.apk"}]}"""
    }

    private data class Shot(val name: String, val look: Look, val dark: Boolean, val fontScale: Float = 1f, val narrow: Boolean = false)

    @Test
    fun captureTheLooks() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("looks") == "1")
        val renderer = BankRenderer(TextLayout(BadgeAssets.load(), PaintGlyphRasterizer()))
        val model = StudioModel(
            scope = scope,
            store = ProjectStore(dir),
            presets = { listOf(BadgeAssets.preset("A"), BadgeAssets.preset("B")) },
            compiler = { ProjectCompiler(renderer) },
            renderer = { renderer },
            ledger = SendLedger(object : LastSentStore {
                var value: LastSent? = null
                override fun read() = value
                override fun write(value: LastSent?) {
                    this.value = value
                }
            }),
            sender = { _, _ -> SendResult.Sent(110, viaSetReport = false) },
            connected = { true },
            session = object : StudioSession {
                override var projectId: String? = null
                override var bank: Int = 0
                override var tipDismissed = false
            },
            // The update row shows too, as on a phone with an older version.
            updates = UpdateChecker(
                source = { HttpReply(200, emptyMap(), RELEASE) },
                state = object : UpdateStateStore {
                    var schedule = UpdateSchedule(null)
                    override fun read() = schedule
                    override fun write(schedule: UpdateSchedule) {
                        this.schedule = schedule
                    }
                },
                installed = "0.3.0",
                scope = scope,
            ),
        )
        runBlocking { model.open() }
        model.checkForUpdate()
        rule.mainClock.autoAdvance = false
        val shots = Look.entries.flatMap { look -> listOf(Shot("${look.name.lowercase()}-light", look, false), Shot("${look.name.lowercase()}-dark", look, true)) } +
            listOf(Shot("${PICKED.name.lowercase()}-text200", PICKED, false, fontScale = 2f), Shot("${PICKED.name.lowercase()}-360dp", PICKED, false, narrow = true))
        var shot by mutableStateOf(shots.first())
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, shot.fontScale)) {
                BadgeStudioTheme(look = shot.look, dark = shot.dark) {
                    val modifier = if (shot.narrow) Modifier.requiredWidth(360.dp).fillMaxHeight() else Modifier
                    Box(modifier) { StudioScreen(model, emptyList(), onUsbTest = {}) }
                }
            }
        }
        rule.waitUntil(10_000) { model.state.value.bar != null && model.state.value.preview != null && model.state.value.offer != null }
        val out = File(context.getExternalFilesDir(null), "looks").apply { mkdirs() }
        for (next in shots) {
            shot = next
            rule.mainClock.advanceTimeBy(500)
            rule.waitForIdle()
            val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
            File(out, "${next.name}.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
