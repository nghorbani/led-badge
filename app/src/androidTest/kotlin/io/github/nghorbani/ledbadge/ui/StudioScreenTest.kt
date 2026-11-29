package io.github.nghorbani.ledbadge.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.nghorbani.ledbadge.core.BadgeAssets
import io.github.nghorbani.ledbadge.core.BankRenderer
import io.github.nghorbani.ledbadge.core.Compiled
import io.github.nghorbani.ledbadge.core.ProjectCompiler
import io.github.nghorbani.ledbadge.core.TextLayout
import io.github.nghorbani.ledbadge.data.ProjectStore
import io.github.nghorbani.ledbadge.render.PaintGlyphRasterizer
import io.github.nghorbani.ledbadge.send.LastSent
import io.github.nghorbani.ledbadge.send.LastSentStore
import io.github.nghorbani.ledbadge.send.SendLedger
import io.github.nghorbani.ledbadge.studio.BadgeSender
import io.github.nghorbani.ledbadge.studio.SendSheet
import io.github.nghorbani.ledbadge.studio.StudioModel
import io.github.nghorbani.ledbadge.studio.StudioSession
import io.github.nghorbani.ledbadge.usb.SendError
import io.github.nghorbani.ledbadge.usb.SendResult
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StudioScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val dir = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "studio-test-${System.nanoTime()}")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val sendLabel = "Send all 8 banks to badge"

    @After
    fun cleanUp() {
        scope.cancel()
        dir.deleteRecursively()
    }

    private class FakeBadge(val result: SendResult) : BadgeSender {
        val gate = CompletableDeferred<Unit>()

        override suspend fun send(buffer: ByteArray, progress: (Int, Int) -> Unit): SendResult {
            progress(1, 110)
            gate.await()
            return result
        }
    }

    /** Waits for the model, then lets the paused clock draw one frame so the screen shows it. */
    private fun waitFor(condition: () -> Boolean) {
        rule.waitUntil(10_000, condition)
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
    }

    private fun start(badge: FakeBadge): StudioModel {
        val renderer = BankRenderer(TextLayout(BadgeAssets.load(), PaintGlyphRasterizer()))
        val model = StudioModel(
            scope = scope,
            store = ProjectStore(dir),
            presets = { listOf(BadgeAssets.preset("A"), BadgeAssets.preset("B")) },
            compiler = ProjectCompiler(renderer),
            renderer = renderer,
            ledger = SendLedger(object : LastSentStore {
                var value: LastSent? = null
                override fun read() = value
                override fun write(value: LastSent?) {
                    this.value = value
                }
            }),
            sender = badge,
            connected = { true },
            session = object : StudioSession {
                override var projectId: String? = null
                override var bank: Int = 0
            },
        )
        runBlocking { model.open() }
        // The preview animates without end; a paused clock lets the screen count as idle.
        rule.mainClock.autoAdvance = false
        rule.setContent { MaterialTheme { StudioScreen(model, emptyList(), onUsbTest = {}) } }
        waitFor { model.state.value.bar != null }
        return model
    }

    @Test
    fun typingAMessageUpdatesThePreview() {
        val model = start(FakeBadge(SendResult.Sent(110, viaSetReport = false)))
        rule.onNode(hasSetTextAction() and hasText("Message 1")).performTextReplacement("HELLO PARTY")
        waitFor { model.state.value.project!!.banks[0].messages[0] == "HELLO PARTY" }
        rule.onNode(hasContentDescription("Badge preview, bank 1: HELLO PARTY")).assertExists()
    }

    @Test
    fun sendIsOffWhileSendingAndAFailureShowsItsCauseAndRetry() {
        val badge = FakeBadge(SendResult.Error(SendError.NotFound))
        val model = start(badge)
        rule.onNodeWithText(sendLabel).assertIsEnabled().performClick()
        waitFor { model.state.value.sheet is SendSheet.Sending }
        // The sheet lives in its own window, which slides in on its own clock: check its content.
        rule.onNodeWithText(sendLabel).assertIsNotEnabled()
        rule.onNodeWithText("Block 1 of 110").assertExists()
        badge.gate.complete(Unit)
        waitFor { model.state.value.sheet is SendSheet.Failed }
        rule.onNodeWithText(SendError.NotFound.text).assertExists()
        rule.onNodeWithText("Retry").assertExists()
    }

    @Test
    fun sendIsOffWhenTheContentIsOverTheBadgesMemory() {
        val model = start(FakeBadge(SendResult.Sent(110, viaSetReport = false)))
        rule.runOnIdle { model.setMessage(0, "W".repeat(1000)) }
        waitFor { model.state.value.compiled is Compiled.TooLarge && model.state.value.bar?.canSend == false }
        rule.onNodeWithText(sendLabel).assertIsNotEnabled()
        rule.onNodeWithText("Shorten a message or remove frames.", substring = true).assertIsDisplayed()
    }
}
