package io.github.nghorbani.ledbadge.ui

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.view.KeyEvent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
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
import io.github.nghorbani.ledbadge.studio.Effect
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
import kotlinx.coroutines.awaitCancellation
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

    /** A lifecycle the test moves by hand, as the app going away and coming back. */
    private class TestOwner : LifecycleOwner {
        val registry = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
        override val lifecycle: Lifecycle get() = registry
    }

    @OptIn(ExperimentalComposeUiApi::class)
    private fun start(
        badge: FakeBadge,
        choices: List<EmojiChoice> = emptyList(),
        shown: MutableState<Boolean>? = null,
        haptics: HapticFeedback? = null,
        reducedMotion: () -> Boolean = { false },
        owner: LifecycleOwner? = null,
        keyboard: Boolean = true,
        height: Dp? = null,
        onDraw: () -> Unit = {},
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
            // [height] makes a short screen (a small phone, landscape or the keyboard up), where the open bank can leave the list.
            val bare: @Composable () -> Unit = {
                Box(if (height == null) Modifier.fillMaxSize() else Modifier.height(height)) {
                    MaterialTheme { StudioScreen(model, choices, onUsbTest = {}, reducedMotion = reducedMotion, onDraw = onDraw) }
                }
            }
            // Without the keyboard a field still takes the focus; the keyboard slides in on the system's
            // clock, not the test's, and moves the list under a tap.
            val studio: @Composable () -> Unit = {
                if (keyboard) bare() else InterceptPlatformTextInput({ _, _ -> awaitCancellation() }, bare)
            }
            val screen: @Composable () -> Unit = {
                if (owner == null) studio() else CompositionLocalProvider(LocalLifecycleOwner provides owner, content = studio)
            }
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

    /** Taps [text] in the open menu; the open bank's own button carries the word "Effects" too. */
    private fun tapInMenu(text: String) {
        rule.onNode(hasText(text) and hasClickAction() and hasAnyAncestor(isPopup())).performClick()
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
    }

    /**
     * Scrolls the bank list (not the emoji bar, which scrolls sideways) to the item with [key]
     * ("bank0" to "bank7"), then to [matcher] inside it. A search through a list that is not yet
     * composed never ends on this screen, so the key comes first.
     */
    private fun scrollTo(key: String, matcher: SemanticsMatcher? = null) {
        val list = rule.onNode(hasScrollToIndexAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
        list.performScrollToKey(key)
        if (matcher != null) list.performScrollToNode(matcher)
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
    }

    @Test
    fun theEffectsSheetTurnsABankToLaserAndBackToScroll() {
        val model = start(FakeBadge(SendResult.Sent(110, viaSetReport = false)))
        assertEquals(BankMode.SCROLL_LEFT, model.state.value.project!!.banks[0].mode)
        rule.onNode(hasContentDescription("Badge preview, bank 1, Scroll left:", substring = true)).assertExists()
        tap("Effects")
        tap("Laser")
        tap("Done")
        tap("Show message 1") // bank 1 holds six messages, Laser shows one
        waitFor { model.state.value.project!!.banks[0].mode == BankMode.LASER }
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        rule.onNode(hasContentDescription("Badge preview, bank 1, Laser:", substring = true)).assertExists()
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
        rule.onNode(hasText("100%") and hasClickAction()).assertExists() // the sheet's brightness chips
        rule.onAllNodes(hasText("Badge space", substring = true)).assertCountEquals(2) // the sheet's and the one above the banks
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
        // No keyboard: with it up, the menu can open under the keyboard's window, where a test cannot tap.
        val model = start(FakeBadge(SendResult.Sent(110, viaSetReport = false)), choices = listOf(mug), keyboard = false)
        val before = model.state.value.project!!.banks[0].messages
        rule.onNode(hasSetTextAction() and hasText("Message 3")).performClick() // the emoji bar's target
        rule.mainClock.advanceTimeBy(1_000)
        scrollTo("bank0", hasContentDescription("Actions for message 1"))
        tapLabel("Actions for message 1")
        tapInMenu("Remove")
        waitFor { model.state.value.project!!.banks[0].messages == before.drop(1) }
        rule.mainClock.advanceTimeBy(1_000)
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
        rule.onNode(hasContentDescription("Actions for message 1")).assertDoesNotExist()
        rule.onNodeWithText("Add message").assertDoesNotExist()
        rule.onNode(hasSetTextAction() and hasText("Message 1")).performTextInput("YO")
        waitFor { model.state.value.project!!.banks[2].messages == listOf("YO") }
        rule.onNode(hasContentDescription("Actions for message 1")).assertExists()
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
    fun aMessageGetsItsOwnEffectFromItsMenuAndKeepsItsPlace() {
        val model = start(FakeBadge(SendResult.Sent(110, viaSetReport = false)))
        rule.runOnIdle {
            model.clearBank(6)
            model.clearBank(7)
        }
        val before = model.state.value.project!!.banks[0].messages
        scrollTo("bank0", hasContentDescription("Actions for message 2"))
        tapLabel("Actions for message 2")
        tapInMenu("Effects")
        rule.onNodeWithText("Effects for message 2").assertExists()
        tap("Laser")
        tap("Done")
        waitFor { model.state.value.bank == 1 }
        val banks = model.state.value.project!!.banks
        assertEquals(listOf(before[0]), banks[0].messages)
        assertEquals(listOf(before[1]), banks[1].messages)
        assertEquals(BankMode.LASER, banks[1].mode)
        assertEquals(before.drop(2), banks[2].messages)
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        rule.onNode(hasContentDescription("Badge preview, bank 2, Laser:", substring = true)).assertExists()
    }

    @Test
    fun aMessageEffectWithoutEnoughEmptyBanksSaysHowManyAndChangesNothing() {
        val model = start(FakeBadge(SendResult.Sent(110, viaSetReport = false)))
        val before = model.state.value.project
        val note = "This message needs 2 empty banks for its own effect. Clear banks to make room."
        // Message 5 of six, with bank 1's header at the top: its menu sits at the bottom edge, so it
        // opens by its click action (a touch there lands on the bars below the list), and the note
        // under the message has to come into view by itself.
        fun tryLaser() {
            scrollTo("bank0")
            rule.onNode(hasContentDescription("Actions for message 5")).performSemanticsAction(SemanticsActions.OnClick)
            rule.mainClock.advanceTimeBy(1_000)
            rule.waitForIdle()
            tapInMenu("Effects")
            tap("Laser")
            tap("Done")
        }
        tryLaser() // Party A uses all eight banks; a message between two others needs two
        rule.onNodeWithText(note).assertIsDisplayed()
        assertEquals(before, model.state.value.project)
        tryLaser() // the same refusal again, with the note scrolled away first
        rule.onNodeWithText(note).assertIsDisplayed()
        rule.runOnIdle { model.clearBank(7) }
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        rule.onNodeWithText(note).assertDoesNotExist() // a bank came free, so the note goes
        tryLaser()
        rule.onNodeWithText(note).assertExists() // one is not enough
        assertEquals(0, model.state.value.bank)
    }

    @Test
    fun theNoRoomNoteGoesWhenTheBanksEffectChanges() {
        val model = start(FakeBadge(SendResult.Sent(110, viaSetReport = false)))
        rule.runOnIdle { model.clearBank(7) }
        val note = "This message needs 2 empty banks for its own effect. Clear banks to make room."
        scrollTo("bank0", hasContentDescription("Actions for message 2"))
        tapLabel("Actions for message 2")
        tapInMenu("Effects")
        tap("Laser")
        tap("Done") // one empty bank; a message between two others needs two
        rule.onNodeWithText(note).assertExists()
        scrollTo("bank0")
        tap("Effects")
        tap("Laser")
        tap("Done")
        tap("Show message 1") // message 2 is left out now, and one bank would do
        waitFor { model.state.value.project!!.banks[0].mode == BankMode.LASER }
        rule.onNodeWithText(note).assertDoesNotExist()
    }

    @Test
    fun aHiddenMessageGetsItsOwnBankFromItsMenuWithTheBanksEffect() {
        val model = start(FakeBadge(SendResult.Sent(110, viaSetReport = false)))
        rule.runOnIdle {
            model.clearBank(7)
            model.applyEffect(Effect(BankMode.LASER, speed = 4, blink = false, border = false))
        }
        waitFor { model.state.value.project!!.banks[0].mode == BankMode.LASER }
        val hidden = model.state.value.project!!.banks[0].messages[1]
        scrollTo("bank0", hasContentDescription("Actions for message 2"))
        tapLabel("Actions for message 2")
        tapInMenu("Effects")
        tap("Done") // the sheet starts on Laser, the bank's own effect
        waitFor { model.state.value.bank == 1 }
        assertEquals(listOf(hidden), model.state.value.project!!.banks[1].messages)
        assertEquals(BankMode.LASER, model.state.value.project!!.banks[1].mode)
    }

    @Test
    fun anOwnSpriteNamedDrawSitsBesideTheDrawButton() {
        var drew = false
        val own = EmojiChoice("draw", null, Bitmap1.fromRows(listOf("#")))
        val model = start(FakeBadge(SendResult.Sent(110, viaSetReport = false)), choices = listOf(own), onDraw = { drew = true })
        rule.onNode(hasText("Draw") and hasClickAction()).performClick()
        rule.waitForIdle()
        assertTrue("Draw opens the pixel editor", drew)
        rule.onNode(hasContentDescription("Badge emoji draw")).performClick()
        waitFor { model.state.value.project!!.banks[0].messages.any { ":draw:" in it } }
    }

    @Test
    fun theMessageBeingEditedStaysTheEmojiBarsTargetWhileTheEditorIsOpen() {
        val mug = EmojiChoice("mug", "🍺", Bitmap1(3))
        val shown = mutableStateOf(true)
        val model = start(FakeBadge(SendResult.Sent(110, viaSetReport = false)), choices = listOf(mug), shown = shown, keyboard = false)
        val before = model.state.value.project!!.banks[0].messages
        rule.onNode(hasSetTextAction() and hasText("Message 3")).performClick() // the emoji bar's target
        rule.onNode(hasSetTextAction() and hasText("Message 3")).performTextInputSelection(TextRange(3)) // after the third character
        rule.mainClock.advanceTimeBy(1_000)
        rule.runOnIdle { shown.value = false } // Draw: the pixel editor takes the screen
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        rule.runOnIdle { shown.value = true } // back from the editor with a new sprite
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        rule.onNode(hasContentDescription("Badge emoji mug")).performClick()
        waitFor { model.state.value.project!!.banks[0].messages != before }
        val after = model.state.value.project!!.banks[0].messages
        assertEquals(before[0], after[0]) // not the first message
        assertEquals(before[2].substring(0, 3) + mug.emoji + before[2].substring(3), after[2]) // at the cursor
    }

    @Test
    fun afterTheFirstMessageGetsItsOwnEffectTheEmojiBarTypesIntoItsBank() {
        val mug = EmojiChoice("mug", "\uD83C\uDF7A", Bitmap1(3))
        val model = start(FakeBadge(SendResult.Sent(110, viaSetReport = false)), choices = listOf(mug), keyboard = false)
        rule.runOnIdle { model.clearBank(7) }
        val before = model.state.value.project!!.banks[0].messages
        rule.onNode(hasSetTextAction() and hasText("Message 3")).performClick() // the emoji bar's target
        rule.mainClock.advanceTimeBy(1_000)
        scrollTo("bank0", hasContentDescription("Actions for message 1"))
        tapLabel("Actions for message 1")
        tapInMenu("Effects")
        tap("Laser")
        tap("Done")
        // Message 1 keeps the open bank's place, alone; the rest moved to the bank after it.
        waitFor { model.state.value.project!!.banks[0].messages == before.take(1) }
        assertEquals(0, model.state.value.bank)
        rule.mainClock.advanceTimeBy(1_000)
        rule.onNode(hasContentDescription("Badge emoji mug")).performClick()
        waitFor { model.state.value.project!!.banks[0].messages != before.take(1) }
        assertEquals(listOf(before[0] + mug.emoji), model.state.value.project!!.banks[0].messages)
    }

    @Test
    fun aRecreatedScreenKeepsItsPlaceInTheBankList() {
        val shown = mutableStateOf(true)
        start(FakeBadge(SendResult.Sent(110, viaSetReport = false)), shown = shown)
        val last = hasContentDescription("Bank 8,", substring = true) and hasClickAction()
        scrollTo("bank7", last)
        rule.onNode(last).assertIsDisplayed()
        rule.runOnIdle { shown.value = false } // a rotation: the screen goes and comes back
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        rule.runOnIdle { shown.value = true }
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        rule.onNode(last).assertIsDisplayed()
    }

    @Test
    fun anEmptyBanksRowSaysSoWithoutAnEmptyMessage() {
        val model = start(FakeBadge(SendResult.Sent(110, viaSetReport = false)))
        rule.runOnIdle { model.clearBank(7) }
        val row = hasContentDescription("Bank 8,", substring = true) and hasClickAction()
        scrollTo("bank7", row)
        val description = rule.onNode(row).fetchSemanticsNode().config[SemanticsProperties.ContentDescription].first()
        assertTrue(description, description.endsWith(", Empty · 0% of memory"))
    }

    @Test
    fun aMessageAloneInItsBankOpensTheBanksOwnEffects() {
        val model = start(FakeBadge(SendResult.Sent(110, viaSetReport = false)))
        rule.runOnIdle {
            model.clearBank(2)
            model.selectBank(2)
            model.setMessage(0, "YO")
        }
        waitFor { model.state.value.project!!.banks[2].messages == listOf("YO") }
        scrollTo("bank2", hasContentDescription("Actions for message 1"))
        tapLabel("Actions for message 1")
        tapInMenu("Effects")
        rule.onNodeWithText("Effects for message 1").assertDoesNotExist()
        rule.onNode(hasText("Animation") and hasClickAction()).assertExists() // the bank sheet's Text or Animation choice
    }

    @Test
    fun tappingABankRowOpensThatBank() {
        val model = start(FakeBadge(SendResult.Sent(110, viaSetReport = false)))
        val row = hasContentDescription("Bank 3,", substring = true) and hasClickAction()
        scrollTo("bank2", row)
        rule.onNode(row).performClick()
        waitFor { model.state.value.bank == 2 }
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        rule.onNode(hasContentDescription("Badge preview, bank 3,", substring = true)).assertExists()
    }

    @Test
    fun aPausedPreviewKeepsItsPlaceWhenTheScreenIsRecreated() {
        val shown = mutableStateOf(true)
        start(FakeBadge(SendResult.Sent(110, viaSetReport = false)), shown = shown)
        rule.mainClock.advanceTimeBy(6_000) // the strip scrolls well in
        tapLabel("Pause preview")
        val before = rule.onNodeWithTag(PREVIEW).captureToImage().asAndroidBitmap()
        assertTrue("the paused preview shows lights", litRedPixels(before) > 0)
        rule.runOnIdle { shown.value = false } // a rotation: the screen goes and comes back
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        rule.runOnIdle { shown.value = true }
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        rule.onNode(hasContentDescription("Play preview")).assertExists()
        val after = rule.onNodeWithTag(PREVIEW).captureToImage().asAndroidBitmap()
        assertTrue("the paused preview shows the same lights after a recreate", before.sameAs(after))
    }

    @Test
    fun aPausedPreviewEditedWhileOffScreenStartsOverWhenItComesBack() {
        val model = start(FakeBadge(SendResult.Sent(110, viaSetReport = false)), height = 560.dp)
        rule.mainClock.advanceTimeBy(6_000) // the strip scrolls well in
        // On the short screen the button sits under the bars below the list, where a tap lands on Send,
        // and scrolling it up animates, which the paused clock never finishes; press it through its action.
        rule.onNode(hasContentDescription("Pause preview")).performSemanticsAction(SemanticsActions.OnClick)
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        rule.onNode(hasContentDescription("Play preview")).assertExists()
        scrollTo("bank7") // on the short screen the open bank leaves the list, keeping only its saved state
        rule.onNodeWithTag(PREVIEW).assertDoesNotExist()
        rule.runOnIdle {
            model.clearBank(0)
            model.setMessage(0, "I")
        }
        waitFor { model.state.value.preview?.width?.let { it < 20 } == true }
        scrollTo("bank0")
        val back = rule.onNodeWithTag(PREVIEW).captureToImage().asAndroidBitmap()
        // The same content reached in view, where an edit starts the preview over.
        rule.runOnIdle { model.setMessage(0, "J") }
        waitFor { model.state.value.project!!.banks[0].messages == listOf("J") && model.state.value.hints.firstOrNull()?.text == "J" }
        rule.runOnIdle { model.setMessage(0, "I") }
        waitFor { model.state.value.project!!.banks[0].messages == listOf("I") && model.state.value.hints.firstOrNull()?.text == "I" }
        val fresh = rule.onNodeWithTag(PREVIEW).captureToImage().asAndroidBitmap()
        assertTrue("the edited preview starts over, as one edited in view does", back.sameAs(fresh))
    }

    @Test
    fun turningOnRemoveAnimationsWhileAwayPausesThePreviewOnReturn() {
        var reduced = false
        val owner = TestOwner()
        start(FakeBadge(SendResult.Sent(110, viaSetReport = false)), reducedMotion = { reduced }, owner = owner)
        rule.onNode(hasContentDescription("Pause preview")).assertExists()
        rule.runOnIdle {
            owner.registry.currentState = Lifecycle.State.STARTED
            reduced = true
            owner.registry.currentState = Lifecycle.State.RESUMED
        }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        rule.onNode(hasContentDescription("Play preview")).assertExists()
    }

    @Test
    fun sendIsOffWhenTheContentIsOverTheBadgesMemory() {
        val model = start(FakeBadge(SendResult.Sent(110, viaSetReport = false)))
        rule.runOnIdle { model.setMessage(0, "W".repeat(1000)) }
        waitFor { model.state.value.compiled is Compiled.TooLarge && model.state.value.bar?.canSend == false }
        rule.onNodeWithText(sendLabel).assertIsNotEnabled()
        rule.onNodeWithText("Shorten a message or remove frames.", substring = true).assertIsDisplayed()
        scrollTo("memory")
        val lights = rule.onAllNodesWithTag(BUDGET_LIGHTS).onFirst().captureToImage().asAndroidBitmap()
        assertTrue("the memory line turns amber over the limit", amberPixels(lights) > 0)
    }

    private fun amberPixels(image: Bitmap): Int {
        var lit = 0
        for (y in 0 until image.height) for (x in 0 until image.width) {
            val c = image.getPixel(x, y)
            if (AndroidColor.red(c) > 200 && AndroidColor.green(c) in 140..210 && AndroidColor.blue(c) < 80) lit++
        }
        return lit
    }
}
