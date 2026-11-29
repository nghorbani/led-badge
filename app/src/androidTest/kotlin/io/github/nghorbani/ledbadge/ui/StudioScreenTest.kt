package io.github.nghorbani.ledbadge.ui

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.view.KeyEvent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.nghorbani.ledbadge.core.BadgeAssets
import io.github.nghorbani.ledbadge.core.BankMode
import io.github.nghorbani.ledbadge.core.BankRenderer
import io.github.nghorbani.ledbadge.core.Bitmap1
import io.github.nghorbani.ledbadge.core.Compiled
import io.github.nghorbani.ledbadge.core.ProjectCompiler
import io.github.nghorbani.ledbadge.core.TextLayout
import io.github.nghorbani.ledbadge.data.ProjectStore
import io.github.nghorbani.ledbadge.render.PaintGlyphRasterizer
import io.github.nghorbani.ledbadge.send.LastSent
import io.github.nghorbani.ledbadge.send.LastSentStore
import io.github.nghorbani.ledbadge.send.SendLedger
import io.github.nghorbani.ledbadge.studio.BadgeSender
import io.github.nghorbani.ledbadge.studio.Effects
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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

    private class FakeBadge(var result: SendResult) : BadgeSender {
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

    /** Counts confirm ticks, so a test can see how often the success moment played. */
    private class CountingHaptics : HapticFeedback {
        var confirms = 0

        override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
            if (hapticFeedbackType == HapticFeedbackType.Confirm) confirms++
        }
    }

    private fun start(
        badge: FakeBadge,
        choices: List<EmojiChoice> = emptyList(),
        shown: MutableState<Boolean>? = null,
        haptics: HapticFeedback? = null,
    ): StudioModel {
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
            sender = badge,
            connected = { true },
            session = object : StudioSession {
                override var projectId: String? = null
                override var bank: Int = 0
                override var tipDismissed = false
            },
        )
        runBlocking { model.open() }
        // The preview animates without end; a paused clock lets the screen count as idle.
        rule.mainClock.autoAdvance = false
        rule.setContent {
            val screen: @Composable () -> Unit = { MaterialTheme { StudioScreen(model, choices, onUsbTest = {}) } }
            val withHaptics: @Composable () -> Unit = {
                if (haptics == null) screen() else CompositionLocalProvider(LocalHapticFeedback provides haptics, content = screen)
            }
            // [shown] takes the screen out and back with only its saved state, as a rotation does.
            if (shown == null) {
                withHaptics()
            } else {
                val holder = rememberSaveableStateHolder()
                if (shown.value) holder.SaveableStateProvider("studio", withHaptics)
            }
        }
        waitFor { model.state.value.bar != null }
        return model
    }

    /** Taps [text] and lets the paused clock run, so a sheet, dialog or menu has finished opening. */
    private fun tap(text: String) {
        rule.onNode(hasText(text) and hasClickAction()).performClick()
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
    }

    private fun tapLabel(label: String) {
        rule.onNode(hasContentDescription(label)).performClick()
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
    }

    @Test
    fun theEffectsSheetTurnsABankToLaserAndBackToScroll() {
        val model = start(FakeBadge(SendResult.Sent(110, viaSetReport = false)))
        rule.onNodeWithText("Scroll left · speed 4").assertExists()
        tap("Effects")
        tap("Laser")
        tap("Done")
        tap("Show message 1") // bank 1 holds six messages, Laser shows one
        waitFor { model.state.value.project!!.banks[0].mode == BankMode.LASER }
        rule.onNodeWithText("Not shown with Laser").assertExists()
        assertEquals(6, model.state.value.project!!.banks[0].messages.size)
        tap("Back to scroll")
        waitFor { model.state.value.project!!.banks[0].mode == BankMode.SCROLL_LEFT }
    }

    @Test
    fun closingTheEffectsSheetWithoutDoneChangesNothing() {
        val model = start(FakeBadge(SendResult.Sent(110, viaSetReport = false)))
        val before = model.state.value.project!!.banks[0]
        tap("Effects")
        tap("Still")
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        assertEquals(before, model.state.value.project!!.banks[0])
    }

    @Test
    fun theArrangeSheetMovesClearsUndoesAndSetsBrightness() {
        val model = start(FakeBadge(SendResult.Sent(110, viaSetReport = false)))
        val before = model.state.value.project!!.banks
        tap("Arrange")
        rule.onNode(hasText("Badge space", substring = true)).assertExists()
        tapLabel("Actions for bank 1")
        tap("Move down")
        waitFor { model.state.value.project!!.banks[1] == before[0] }
        assertEquals(1, model.state.value.bank) // the selection went with its bank
        tapLabel("Actions for bank 3")
        tap("Clear")
        waitFor { model.state.value.project!!.banks[2].messages.isEmpty() }
        tap("Undo")
        waitFor { model.state.value.project!!.banks[2] == before[2] }
        tap("100%")
        waitFor { model.state.value.project!!.brightness == 100 }
    }

    @Test
    fun keepingTheEffectAppliesTheOtherChoicesButNotTheOneMessageEffect() {
        val model = start(FakeBadge(SendResult.Sent(110, viaSetReport = false)))
        tap("Effects")
        tap("Laser")
        tapLabel("Blink")
        tap("Done")
        tap("Keep as it is")
        waitFor { model.state.value.project!!.banks[0].blink }
        assertEquals(BankMode.SCROLL_LEFT, model.state.value.project!!.banks[0].mode)
    }

    @Test
    fun theEveryBankIsInUseWarningGoesOnceABankIsFree() {
        val model = start(FakeBadge(SendResult.Sent(110, viaSetReport = false)))
        val warning = "Every bank is in use. Clear one first to duplicate into it."
        tap("Arrange")
        tapLabel("Actions for bank 1")
        tap("Duplicate") // Party A uses all eight banks
        rule.onNodeWithText(warning).assertExists()
        tapLabel("Actions for bank 3")
        tap("Clear")
        waitFor { model.state.value.project!!.banks[2].messages.isEmpty() }
        rule.onNodeWithText(warning).assertDoesNotExist()
        tapLabel("Actions for bank 1")
        tap("Duplicate")
        waitFor { model.state.value.project!!.banks[2] == model.state.value.project!!.banks[0] }
        rule.onNodeWithText(warning).assertDoesNotExist()
    }

    @Test
    fun typingAMessageUpdatesThePreview() {
        val model = start(FakeBadge(SendResult.Sent(110, viaSetReport = false)))
        rule.onNode(hasSetTextAction() and hasText("Message 1")).performTextReplacement("HELLO PARTY")
        waitFor { model.state.value.project!!.banks[0].messages[0] == "HELLO PARTY" }
        // A scrolling bank reads every message it shows, the typed one first.
        rule.onNode(hasContentDescription("Badge preview, bank 1, Scroll left: HELLO PARTY, ", substring = true)).assertExists()
    }

    @Test
    fun sendIsOffWhileSendingAndAFailureShowsItsCauseAndRetry() {
        val badge = FakeBadge(SendResult.Error(SendError.NotFound))
        val model = start(badge)
        rule.onNodeWithText(sendLabel).assertIsEnabled().performClick()
        waitFor { model.state.value.sheet is SendSheet.Sending }
        rule.mainClock.advanceTimeBy(1_000) // the sheet slides in
        rule.onNodeWithText(sendLabel).assertIsNotEnabled()
        rule.onNodeWithText("Block 1 of 110").assertIsDisplayed()
        badge.gate.complete(Unit)
        waitFor { model.state.value.sheet is SendSheet.Failed }
        rule.onNodeWithText(SendError.NotFound.text).assertIsDisplayed()
        rule.onNodeWithText("Retry").assertIsDisplayed()
    }

    @Test
    fun afterAMessageIsRemovedTheEmojiBarDoesNotTypeIntoTheFieldThatMovedUp() {
        val mug = EmojiChoice("mug", "🍺", Bitmap1(3))
        val model = start(FakeBadge(SendResult.Sent(110, viaSetReport = false)), choices = listOf(mug))
        val before = model.state.value.project!!.banks[0].messages
        rule.onNode(hasSetTextAction() and hasText("Message 3")).performClick()
        // The keyboard opens and the list scrolls to keep the field in view; a tap before that settles
        // lands on whatever moved under it.
        rule.mainClock.advanceTimeBy(1_000)
        rule.onNode(hasScrollToIndexAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
            .performScrollToNode(hasContentDescription("Remove message 1"))
        rule.mainClock.advanceTimeBy(1_000)
        rule.onNode(hasContentDescription("Remove message 1")).performClick()
        waitFor { model.state.value.project!!.banks[0].messages == before.drop(1) }
        rule.mainClock.advanceTimeBy(1_000) // let the bars settle above the keyboard
        rule.onNode(hasContentDescription("Badge emoji mug")).performClick()
        waitFor { model.state.value.project!!.banks[0].messages != before.drop(1) }
        val after = model.state.value.project!!.banks[0].messages
        assertEquals(before[1] + mug.emoji, after[0]) // message 1 now, the bar's target with no field focused
        assertEquals(before.drop(2), after.drop(1)) // the message that took the focused field's place is untouched
    }

    @Test
    fun theFirstStartTipGoesWhenClosed() {
        val model = start(FakeBadge(SendResult.Sent(110, viaSetReport = false)))
        val tip = "Plug the badge in with a USB-C OTG cable"
        rule.onNodeWithText(tip, substring = true).assertIsDisplayed()
        tap("Got it")
        rule.onNodeWithText(tip, substring = true).assertDoesNotExist()
        assertEquals(false, model.state.value.tip)
    }

    @Test
    fun aPhoneFontCharacterIsNamedAndCanBeSwappedForABadgeEmoji() {
        val mug = EmojiChoice("mug", "🍺", Bitmap1(3))
        val model = start(FakeBadge(SendResult.Sent(110, viaSetReport = false)), choices = listOf(mug))
        rule.runOnIdle { model.setMessage(0, "HI 語") }
        waitFor { model.state.value.hints.firstOrNull()?.fallbacks?.isNotEmpty() == true }
        rule.onNodeWithText("The phone font draws 語; it may look rough.").assertExists()
        rule.onNode(hasText("Pick a badge emoji instead") and hasClickAction()).performScrollTo().performClick()
        rule.mainClock.advanceTimeBy(1_000) // the keyboard opens and the bars settle above it
        rule.waitForIdle()
        rule.onNode(hasContentDescription("Badge emoji mug")).performClick()
        waitFor { model.state.value.project!!.banks[0].messages[0] == "HI 🍺" }
        waitFor { model.state.value.hints.firstOrNull()?.fallbacks?.isEmpty() == true }
        rule.onNodeWithText("The phone font draws", substring = true).assertDoesNotExist()
    }

    @Test
    fun anUnknownShortcodeIsNamed() {
        val model = start(FakeBadge(SendResult.Sent(110, viaSetReport = false)))
        rule.runOnIdle { model.setMessage(0, "HI :nosuch:") }
        waitFor { model.state.value.hints.firstOrNull()?.unknown?.isNotEmpty() == true }
        rule.onNodeWithText("No sprite called :nosuch:").assertExists()
        // Only a phone-font character can be swapped for a badge emoji.
        rule.onNodeWithText("Pick a badge emoji instead").assertDoesNotExist()
    }

    @Test
    fun anEmptyBankOffersItsFirstField() {
        val model = start(FakeBadge(SendResult.Sent(110, viaSetReport = false)))
        rule.runOnIdle {
            model.clearBank(2)
            model.selectBank(2)
        }
        waitFor { model.state.value.bank == 2 }
        rule.onNodeWithText("Bank 3 is empty").assertExists()
        rule.onNode(hasContentDescription("Remove message 1")).assertDoesNotExist()
        rule.onNodeWithText("Add message").assertDoesNotExist()
        rule.onNode(hasSetTextAction() and hasText("Message 1")).performTextInput("YO")
        waitFor { model.state.value.project!!.banks[2].messages == listOf("YO") }
        rule.onNode(hasContentDescription("Remove message 1")).assertExists()
    }

    @Test
    fun thePreviewSaysWhatItShowsAndPauses() {
        start(FakeBadge(SendResult.Sent(110, viaSetReport = false)))
        rule.onNode(hasContentDescription("Badge preview, bank 1, Scroll left: ", substring = true)).assertExists()
        tapLabel("Pause preview")
        rule.onNode(hasContentDescription("Play preview")).assertExists()
        tapLabel("Play preview")
        rule.onNode(hasContentDescription("Pause preview")).assertExists()
    }

    @Test
    fun theSentSheetShowsTheStepsAndItsDoneButtonCanBeReached() {
        val badge = FakeBadge(SendResult.Sent(110, viaSetReport = false))
        val model = start(badge)
        tap(sendLabel)
        badge.gate.complete(Unit)
        waitFor { model.state.value.sheet == SendSheet.Sent }
        rule.mainClock.advanceTimeBy(1_000)
        rule.onNodeWithText("Sent to the badge").assertExists()
        rule.onNodeWithText("1. Unplug the badge.").assertExists()
        // The sheet scrolls, so the steps and Done stay reachable on a short screen.
        rule.onNode(hasText("Done") and hasClickAction()).performScrollTo().performClick()
        waitFor { model.state.value.sheet == null }
    }

    @Test
    fun theSuccessTickAndRisePlayOncePerSendNotAgainWhenTheScreenIsRecreated() {
        val badge = FakeBadge(SendResult.Sent(110, viaSetReport = false))
        val haptics = CountingHaptics()
        val shown = mutableStateOf(true)
        val model = start(badge, shown = shown, haptics = haptics)
        tap(sendLabel)
        badge.gate.complete(Unit)
        waitFor { model.state.value.sheet == SendSheet.Sent }
        rule.mainClock.advanceTimeBy(1_000)
        assertEquals(1, haptics.confirms)
        rule.runOnIdle { shown.value = false } // a rotation: the screen goes and comes back
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        rule.runOnIdle { shown.value = true }
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        rule.onNodeWithText("Sent to the badge").assertExists()
        assertEquals(1, haptics.confirms)
        // The drawing is back in full, not stuck before its rise.
        val drawing = rule.onNodeWithTag(SENT_BADGE).captureToImage().asAndroidBitmap()
        assertTrue("the badge drawing shows after a recreate", litRedPixels(drawing) > 0)
    }

    @Test
    fun aRetryThatGoesThroughPlaysTheSuccessMomentOnce() {
        val badge = FakeBadge(SendResult.Error(SendError.NotFound))
        val haptics = CountingHaptics()
        val model = start(badge, haptics = haptics)
        tap(sendLabel)
        badge.gate.complete(Unit)
        waitFor { model.state.value.sheet is SendSheet.Failed }
        assertEquals(0, haptics.confirms)
        badge.result = SendResult.Sent(110, viaSetReport = false)
        tap("Retry")
        waitFor { model.state.value.sheet == SendSheet.Sent }
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        rule.onNodeWithText("Sent to the badge").assertExists()
        assertEquals(1, haptics.confirms)
    }

    @Test
    fun aDecomposedAccentIsNamedButNotOfferedForSwapping() {
        val model = start(FakeBadge(SendResult.Sent(110, viaSetReport = false)))
        // The layout composes the accent, so its offsets no longer match the field.
        rule.runOnIdle { model.setMessage(0, "e\u0301 \u8A9E") }
        waitFor { model.state.value.hints.firstOrNull()?.fallbacks?.isNotEmpty() == true }
        rule.onNodeWithText("The phone font draws \u00E9 \u8A9E; it may look rough.").assertExists()
        rule.onNodeWithText("Pick a badge emoji instead").assertDoesNotExist()
    }

    /** Pixels in the lights' red, so a test can tell a drawn badge from an invisible one. */
    private fun litRedPixels(image: Bitmap): Int {
        var lit = 0
        for (y in 0 until image.height step 2) for (x in 0 until image.width step 2) {
            val c = image.getPixel(x, y)
            if (AndroidColor.red(c) > 200 && AndroidColor.green(c) < 100 && AndroidColor.blue(c) < 90) lit++
        }
        return lit
    }

    @Test
    fun aStillOrAnimationBankSaysWhatItShowsAndOnlyAMovingOneHasAPauseButton() {
        val model = start(FakeBadge(SendResult.Sent(110, viaSetReport = false)))
        rule.runOnIdle { model.selectBank(1) } // Party A's bank 2 is an animation
        waitFor { model.state.value.bank == 1 }
        val frames = model.state.value.project!!.banks[1].frames.size
        rule.onNode(hasContentDescription("Badge preview, bank 2, Animation: $frames frames")).assertExists()
        rule.onNode(hasContentDescription("Pause preview")).assertExists()
        rule.runOnIdle {
            model.selectBank(0)
            model.applyEffect(Effects.of(model.state.value.project!!.banks[0]).copy(mode = BankMode.STILL))
        }
        waitFor { model.state.value.project!!.banks[0].mode == BankMode.STILL }
        rule.onNode(hasContentDescription("Badge preview, bank 1, Still: DANCE LIKE NOBODY'S FILMING dance up")).assertExists()
        rule.onNode(hasContentDescription("Pause preview")).assertDoesNotExist()
        rule.onNode(hasContentDescription("Play preview")).assertDoesNotExist()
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
