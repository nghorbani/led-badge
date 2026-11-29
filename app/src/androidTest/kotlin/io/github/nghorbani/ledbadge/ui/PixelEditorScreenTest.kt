package io.github.nghorbani.ledbadge.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.nghorbani.ledbadge.core.Bitmap1
import io.github.nghorbani.ledbadge.core.SpriteNameProblem
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PixelEditorScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private var saved: Pair<String, Bitmap1>? = null
    private var closed = false

    private fun start(taken: Set<String> = setOf("mug"), answer: SpriteNameProblem? = null) {
        rule.setContent { Editor(taken, answer) }
    }

    /**
     * The editor with its name field focusable but no keyboard: the keyboard window would cover Save
     * once the error line pushes it down, and a tap there never reaches the screen.
     */
    @OptIn(ExperimentalComposeUiApi::class)
    @Composable
    private fun Editor(
        taken: Set<String> = setOf("mug"),
        answer: SpriteNameProblem? = null,
        onSave: (suspend (String, Bitmap1) -> SpriteNameProblem?)? = null,
        onClose: () -> Unit = { closed = true },
    ) {
        MaterialTheme {
            InterceptPlatformTextInput({ _, _ -> awaitCancellation() }) {
                PixelEditorScreen(
                    taken = taken,
                    onSave = onSave ?: { name, image ->
                        saved = name to image
                        answer
                    },
                    onClose = onClose,
                )
            }
        }
    }

    private val saveButton get() = rule.onNode(hasText("Save") and hasClickAction())

    private fun tap(text: String) {
        rule.onNode(hasText(text) and hasClickAction()).performClick()
        rule.waitForIdle()
    }

    /** One finger from cell [from] to cell [to] on the top row, in one jump, as a fast stroke. */
    private fun stroke(from: Int, to: Int) {
        rule.onNodeWithTag(PIXEL_GRID).performTouchInput {
            val cell = width / 11f // a new drawing is 11 columns wide
            down(Offset(cell * (from + 0.5f), cell * 0.5f))
            moveTo(Offset(cell * (to + 0.5f), cell * 0.5f))
            up()
        }
        rule.waitForIdle()
    }

    @Test
    fun aSpriteIsDrawnNamedAndSavedInOneGo() {
        start()
        stroke(from = 0, to = 3)
        rule.onNode(hasSetTextAction()).performTextInput("My Star")
        rule.onNodeWithText("Type it in a message as :my_star:").assertExists()
        tap("Save")
        rule.waitUntil(5_000) { closed }
        val (name, image) = saved!!
        assertEquals("my_star", name)
        assertEquals("####.......", image.rows()[0]) // the cells the fast stroke skipped are lit too
        assertEquals("...........", image.rows()[1])
    }

    @Test
    fun aMissingNameStopsSaveAndATakenOneIsLeftToTheLibrary() {
        start(answer = SpriteNameProblem.TAKEN)
        stroke(from = 0, to = 0)
        tap("Save")
        rule.onNodeWithText("Give it a name.").assertExists()
        assertNull(saved) // nothing to ask the library about
        rule.onNode(hasSetTextAction()).performTextInput("mug")
        rule.onNodeWithText("There is a sprite called :mug: already.").assertExists() // said as it is typed
        tap("Save")
        rule.waitUntil(5_000) { saved != null } // the library decides, and refuses
        rule.onNodeWithText("There is a sprite called :mug: already.").assertExists()
        assertFalse(closed)
    }

    @Test
    fun aSpriteSavedAlreadyUnderItsNameStillClosesOnSave() {
        // A save whose answer a rotation hid: the restored editor finds its own name in use, and the
        // library knows it is this very sprite.
        start(taken = setOf("mug", "star"))
        stroke(from = 0, to = 0)
        rule.onNode(hasSetTextAction()).performTextInput("star")
        tap("Save")
        rule.waitUntil(5_000) { closed }
        assertEquals("star", saved!!.first)
    }

    @Test
    fun aNameTheLibraryRefusesStaysOpenWithTheReason() {
        start(answer = SpriteNameProblem.TAKEN)
        rule.onNode(hasSetTextAction()).performTextInput("star")
        tap("Save")
        rule.waitUntil(5_000) { saved != null }
        rule.onNodeWithText("There is a sprite called :star: already.").assertExists()
        assertFalse(closed)
    }

    @Test
    fun clearAndLeavingWithADrawingAskFirst() {
        start()
        stroke(from = 2, to = 2)
        tap("Clear")
        rule.onNodeWithText("Clear the drawing?").assertExists()
        tap("Keep")
        rule.onNodeWithText("Undo").assertIsEnabled() // the light is still there
        tap("Close")
        rule.onNodeWithText("Leave without saving? The drawing is lost.").assertExists()
        tap("Keep drawing")
        assertFalse(closed)
        tap("Clear")
        rule.onNode(hasText("Clear") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        rule.waitForIdle()
        tap("Close") // nothing lit and no name: it closes at once
        assertTrue(closed)
    }

    @Test
    fun twoFingersZoomTheGridAndLightNothing() {
        start()
        val before = rule.onNodeWithTag(PIXEL_GRID).fetchSemanticsNode().size.width
        rule.onNodeWithTag(PIXEL_GRID).performTouchInput {
            pinch(
                start0 = center - Offset(20f, 0f),
                end0 = center - Offset(120f, 0f),
                start1 = center + Offset(20f, 0f),
                end1 = center + Offset(120f, 0f),
            )
        }
        rule.waitForIdle()
        assertTrue(rule.onNodeWithTag(PIXEL_GRID).fetchSemanticsNode().size.width > before)
        rule.onNodeWithText("Undo").assertIsNotEnabled() // the pinch drew nothing
    }

    @Test
    fun aPinchKeepsZoomingWhileTheFingersMove() {
        start()
        val grid = rule.onNodeWithTag(PIXEL_GRID)
        val before = grid.fetchSemanticsNode().size.width
        val y = before / 11f * 5.5f // the middle row
        // One pinch over many frames, as real fingers move: the screen draws between the steps.
        grid.performTouchInput {
            down(0, Offset(200f, y))
            down(1, Offset(300f, y))
        }
        rule.waitForIdle()
        for (step in 1..20) {
            grid.performTouchInput {
                moveTo(0, Offset(200f - step * 7.5f, y))
                moveTo(1, Offset(300f + step * 22.5f, y))
            }
            rule.waitForIdle()
        }
        grid.performTouchInput {
            up(0)
            up(1)
        }
        rule.waitForIdle()
        val after = grid.fetchSemanticsNode().size.width
        // The fingers spread sevenfold; the cells grow to their largest, more than twice the start.
        assertTrue("the grid grew from $before to $after", after >= before * 2)
        rule.onNodeWithText("Undo").assertIsNotEnabled() // the pinch drew nothing
    }

    @Test
    fun aSecondFingerTakesBackTheStrokeItCutsInto() {
        start()
        rule.onNodeWithTag(PIXEL_GRID).performTouchInput {
            val cell = width / 11f
            down(0, Offset(cell * 0.5f, cell * 0.5f))
            moveTo(0, Offset(cell * 3.5f, cell * 0.5f))
            down(1, Offset(cell * 8.5f, cell * 5.5f))
            moveTo(1, Offset(cell * 9.5f, cell * 6.5f))
            up(0)
            moveTo(1, Offset(cell * 2.5f, cell * 0.5f)) // the finger left after the pinch draws nothing
            up(1)
        }
        rule.waitForIdle()
        rule.onNodeWithText("Undo").assertIsNotEnabled() // the stroke is gone, not an undo step
        tap("Close") // nothing lit and no name: it closes at once
        assertTrue(closed)
    }

    @Test
    fun aNameAgainstTheRulesSaysWhyAsItIsTyped() {
        start()
        rule.onNode(hasSetTextAction()).performTextInput("Star!")
        rule.onNodeWithText("Use small letters, digits and _ only.").assertExists()
        rule.onNode(hasSetTextAction()).performTextReplacement("a".repeat(40))
        rule.onNodeWithText("At most 32 characters.").assertExists()
        tap("Save")
        assertNull(saved)
        assertFalse(closed)
    }

    @Test
    fun aFailedSaveSaysSoAndSaveWorksAgain() {
        var attempts = 0
        rule.setContent {
            Editor(onSave = { _, _ ->
                attempts++
                if (attempts == 1) throw IOException("disk full") else throw IllegalArgumentException("too wide")
            })
        }
        rule.onNode(hasSetTextAction()).performTextInput("star")
        tap("Save")
        rule.waitUntil(5_000) { attempts == 1 }
        rule.onNodeWithText("Couldn't save the sprite. Try again.").assertExists()
        saveButton.assertIsEnabled()
        tap("Save")
        rule.waitUntil(5_000) { attempts == 2 }
        rule.onNodeWithText("Couldn't save the sprite. Try again.").assertExists()
        saveButton.assertIsEnabled()
        assertFalse(closed)
    }

    @Test
    fun aSaveThatEndsAfterTheEditorClosedLeavesANewEditorOpen() {
        // The app's save runs to the end once started; the editor that started it may be gone by then.
        val gate = CompletableDeferred<Unit>()
        var open by mutableStateOf(true)
        var opened by mutableIntStateOf(0)
        rule.setContent {
            if (open) {
                key(opened) {
                    Editor(onSave = { _, _ -> withContext(NonCancellable) { gate.await() }; null }, onClose = { open = false })
                }
            }
        }
        rule.onNode(hasSetTextAction()).performTextInput("star")
        tap("Save")
        tap("Close")
        tap("Leave")
        assertFalse(open)
        rule.runOnIdle {
            opened++
            open = true
        }
        rule.onNode(hasSetTextAction()).performTextInput("moon") // a new drawing in a new editor
        rule.runOnIdle { gate.complete(Unit) }
        rule.waitForIdle()
        assertTrue("the old save closed the new editor", open)
        rule.onNodeWithText("Type it in a message as :moon:").assertExists()
    }

    @Test
    fun oneFingerInMoveModeLightsNothing() {
        start()
        tap("Move")
        stroke(from = 0, to = 3)
        rule.onNodeWithText("Undo").assertIsNotEnabled()
    }

    @Test
    fun aSaveCutShortByARotationLeavesSaveUsable() {
        val restore = StateRestorationTester(rule)
        restore.setContent { Editor(onSave = { _, _ -> awaitCancellation() }) }
        rule.onNode(hasSetTextAction()).performTextInput("star")
        tap("Save")
        saveButton.assertIsNotEnabled() // the save is running
        restore.emulateSavedInstanceStateRestore() // a rotation: the save goes with the old screen
        saveButton.assertIsEnabled()
        rule.onNodeWithText("Type it in a message as :star:").assertExists() // the name came back
    }
}
