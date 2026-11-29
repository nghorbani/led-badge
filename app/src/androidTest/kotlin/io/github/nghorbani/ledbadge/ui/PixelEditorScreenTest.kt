package io.github.nghorbani.ledbadge.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.nghorbani.ledbadge.core.Bitmap1
import io.github.nghorbani.ledbadge.core.SpriteNameProblem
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
        rule.setContent {
            MaterialTheme {
                PixelEditorScreen(
                    taken = taken,
                    onSave = { name, image ->
                        saved = name to image
                        answer
                    },
                    onClose = { closed = true },
                )
            }
        }
    }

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
    fun aMissingOrTakenNameSaysWhyAndSavesNothing() {
        start()
        stroke(from = 0, to = 0)
        tap("Save")
        rule.onNodeWithText("Give it a name.").assertExists()
        rule.onNode(hasSetTextAction()).performTextInput("mug")
        rule.onNodeWithText("There is a sprite called :mug: already.").assertExists()
        tap("Save")
        assertNull(saved)
        assertFalse(closed)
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
}
