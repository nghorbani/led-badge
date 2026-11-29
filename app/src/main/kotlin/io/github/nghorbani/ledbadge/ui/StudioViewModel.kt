package io.github.nghorbani.ledbadge.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.nghorbani.ledbadge.BadgeStudioApp
import io.github.nghorbani.ledbadge.core.BadgeAssets
import io.github.nghorbani.ledbadge.core.Bitmap1
import io.github.nghorbani.ledbadge.core.GlyphRasterizer
import io.github.nghorbani.ledbadge.core.SpriteNameProblem
import io.github.nghorbani.ledbadge.core.TextLayout
import io.github.nghorbani.ledbadge.studio.BadgeSender
import io.github.nghorbani.ledbadge.studio.StudioModel
import io.github.nghorbani.ledbadge.studio.countSpriteUses
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** One badge drawing in the emoji bar: [insert] is what tapping it types into the message. */
data class EmojiChoice(val name: String, val emoji: String?, val bitmap: Bitmap1) {
    val insert: String get() = emoji ?: ":$name:"

    companion object {
        /** Every drawing, labelled with the first phone emoji drawn by it, if any. */
        fun all(assets: BadgeAssets): List<EmojiChoice> {
            val emojiFor = assets.emoji.entries.groupBy({ it.value }, { it.key }).mapValues { it.value.first() }
            return assets.sprites.map { (name, bitmap) -> EmojiChoice(name, emojiFor[name], bitmap) }
        }
    }
}

/** The Studio's [StudioModel] in the screen's lifetime; the app graph outlives it. */
class StudioViewModel(application: Application) : AndroidViewModel(application) {
    private val graph = (application as BadgeStudioApp).graph

    val model = StudioModel(
        scope = viewModelScope,
        store = graph.store,
        presets = { graph.presets },
        compiler = { graph.compiler },
        renderer = { graph.renderer },
        ledger = graph.ledger,
        sender = BadgeSender { buffer, progress -> graph.usb.send(buffer, onProgress = progress) },
        connected = { graph.usb.findBadge() != null },
        session = graph.session,
        updates = graph.updates,
    )

    /** The badge drawings for the emoji bar, filled once the assets are loaded. */
    val emojiChoices = MutableStateFlow<List<EmojiChoice>>(emptyList())

    /** The drawings the library screen lists, filled with the emoji bar. */
    val library = MutableStateFlow(LibraryContents.EMPTY)

    /** One change to the drawings at a time: a sprite saved during the first load lands after it. */
    private val drawings = Mutex()

    init {
        viewModelScope.launch {
            // The font, drawings and presets load off the main thread before the first compile.
            drawings.withLock {
                withContext(Dispatchers.Default) {
                    graph.loadOwnSprites()
                    graph.compiler
                    graph.presets
                }
                showDrawings()
            }
            model.open()
            model.checkForUpdate()
        }
    }

    /** Every sprite name in use, built-in and own; a new sprite needs another. */
    val spriteNames: Set<String> get() = graph.assets.sprites.keys

    /** The lights of the sprite [name], built-in or own, or null when there is none. */
    fun sprite(name: String): Bitmap1? = graph.assets.sprites[name]

    /**
     * Adds a sprite drawn in the pixel editor: null when added, else why the name cannot be used. The
     * emoji bar shows it and the open project is drawn again, so a shortcode already typed lights up.
     * Once started it runs to the end even when the editor goes (a rotation): a sprite on disk is
     * always in the bar too.
     */
    suspend fun addSprite(name: String, image: Bitmap1): SpriteNameProblem? = changeDrawings {
        graph.addSprite(name, image).also { if (it == null) redraw() }
    }

    /**
     * Saves new lights for the own sprite [name] (the editor opened on it from the library); its name
     * stays. Throws when no own sprite has the name any more, which the editor shows as a failed save.
     */
    suspend fun replaceSprite(name: String, image: Bitmap1): SpriteNameProblem? = changeDrawings {
        check(graph.replaceSprite(name, image)) { "no own sprite :$name:" }
        redraw()
        null
    }

    /** Removes the own sprite [name]; its shortcodes in messages show as plain text with the unknown-shortcode hint. */
    suspend fun deleteSprite(name: String) {
        changeDrawings { if (graph.deleteSprite(name)) redraw() }
    }

    /**
     * How many projects show the sprite [name]. The open project counts as it is on screen, so a
     * shortcode typed a moment ago counts even when its save is still pending or failed. The drawings
     * are read once the own sprites have loaded (a dialog restored after the app was stopped asks
     * before they are back), so the sprite is known to the count.
     */
    suspend fun spriteUses(name: String): Int {
        val assets = drawings.withLock { graph.assets }
        val open = model.state.value.let { state -> state.projectId?.let { id -> state.project?.let { id to it } } }
        return withContext(Dispatchers.Default) {
            countSpriteUses(graph.store, TextLayout(assets, GlyphRasterizer.NONE), name, open)
        }
    }

    /** A change to the drawings runs to its end even when the screen that asked for it goes, one at a time. */
    private suspend fun <T> changeDrawings(change: suspend () -> T): T = withContext(NonCancellable) { drawings.withLock { change() } }

    private suspend fun redraw() {
        showDrawings()
        model.redraw()
    }

    private suspend fun showDrawings() {
        val (choices, contents) = withContext(Dispatchers.Default) {
            EmojiChoice.all(graph.assets) to LibraryContents.of(graph.assets, graph.builtIn.sprites.keys)
        }
        emojiChoices.value = choices
        library.value = contents
    }

    /** The app came to the front: the badge may have been plugged in, and a check may be due. */
    fun onForeground() {
        model.refreshConnection()
        model.checkForUpdate()
    }

    /** The app went to the background: save now, in the app's scope so closing the screen cannot cancel it. */
    fun onBackground() {
        graph.scope.launch { model.flush() }
    }
}
