package io.github.nghorbani.ledbadge.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.nghorbani.ledbadge.core.BadgeAssets
import io.github.nghorbani.ledbadge.core.Bitmap1
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LibraryScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val builtIn = BadgeAssets.load()
    private val dot = Bitmap1.fromRows(listOf("#"))

    private var edited: String? = null
    private var copied: String? = null
    private var drew = false
    private var deleted: String? = null
    private var closed = false

    private fun show(
        own: Map<String, Bitmap1>,
        uses: Int = 0,
        countUses: suspend (String) -> Int = { uses },
        delete: suspend (String) -> Unit = { deleted = it },
    ) {
        val contents = LibraryContents.of(builtIn.withOwnSprites(own), builtIn.sprites.keys)
        rule.setContent {
            MaterialTheme {
                LibraryScreen(
                    contents = contents,
                    uses = countUses,
                    onEdit = { edited = it },
                    onCopy = { copied = it },
                    onDraw = { drew = true },
                    onDelete = delete,
                    onClose = { closed = true },
                )
            }
        }
    }

    private fun tap(text: String) {
        rule.onAllNodes(hasText(text) and hasClickAction()).onFirst().performClick()
        rule.waitForIdle()
    }

    @Test
    fun withNoOwnSpritesTheLibrarySaysSoAndOffersToDrawOne() {
        show(emptyMap())
        rule.onNodeWithText("No sprites of your own yet").assertExists()
        tap("Draw one")
        assertTrue(drew)
    }

    @Test
    fun anOwnSpriteComesFirstAndOpensInTheEditor() {
        show(mapOf("my_dot" to dot))
        rule.onNodeWithText("No sprites of your own yet").assertDoesNotExist()
        rule.onNodeWithText(":my_dot:").assertExists()
        tap("Edit")
        assertEquals("my_dot", edited)
    }

    @Test
    fun anOwnSpriteCanBeCopiedToGetAnotherName() {
        show(mapOf("my_dot" to dot))
        tap("Copy to edit") // the own rows come first
        assertEquals("my_dot", copied)
    }

    @Test
    fun deleteWaitsForTheCountThenAnUnusedSpriteGoes() {
        val count = CompletableDeferred<Int>()
        show(mapOf("my_dot" to dot), countUses = { count.await() })
        tap("Delete")
        rule.onNode(hasText("Delete") and hasClickAction() and hasAnyAncestor(isDialog())).assertIsNotEnabled()
        count.complete(0)
        rule.waitUntil(5_000) { rule.onAllNodesWithText("No project uses it.").fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasText("Delete") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        rule.waitUntil(5_000) { deleted != null }
        assertEquals("my_dot", deleted)
    }

    @Test
    fun aCountThatFailsSaysSoAndStillLetsYouDelete() {
        show(mapOf("my_dot" to dot), countUses = { throw IOException("disk") })
        tap("Delete")
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Couldn't check which projects use it.").fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasText("Delete") and hasClickAction() and hasAnyAncestor(isDialog())).assertIsEnabled()
    }

    @Test
    fun aDeleteThatFailsSaysSoAndTheScreenStays() {
        show(mapOf("my_dot" to dot), delete = { throw IOException("disk full") })
        tap("Delete")
        rule.waitUntil(5_000) { rule.onAllNodesWithText("No project uses it.").fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasText("Delete") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Couldn't delete :my_dot:. Try again.").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText(":my_dot:").assertExists()
    }

    @Test
    fun aBuiltInIsCopiedBeforeEditing() {
        show(emptyMap())
        val first = LibraryContents.of(builtIn, builtIn.sprites.keys).badgeEmojis.first()
        rule.onAllNodesWithText("Copy to edit").onFirst().assertExists()
        tap("Copy to edit")
        assertEquals(first.name, copied)
        assertNull(edited)
    }

    @Test
    fun deletingAUsedSpriteSaysHowManyProjectsUseIt() {
        show(mapOf("my_dot" to dot), uses = 2)
        tap("Delete")
        rule.onNodeWithText("Delete :my_dot:?").assertExists()
        rule.onNodeWithText("Used in 2 projects. Delete anyway? Its shortcode then shows as plain text.").assertExists()
        rule.onNode(hasText("Delete") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        rule.waitUntil(5_000) { deleted != null }
        assertEquals("my_dot", deleted)
    }

    @Test
    fun keepLeavesAnUnusedSpriteInPlace() {
        show(mapOf("my_dot" to dot), uses = 0)
        tap("Delete")
        rule.onNodeWithText("No project uses it.").assertExists()
        tap("Keep")
        rule.onNodeWithText("Delete :my_dot:?").assertDoesNotExist()
        assertNull(deleted)
    }

    @Test
    fun closeGoesBack() {
        show(emptyMap())
        tap("Close")
        assertTrue(closed)
    }
}
