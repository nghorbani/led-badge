package io.github.nghorbani.ledbadge.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.nghorbani.ledbadge.BadgeStudioApp
import io.github.nghorbani.ledbadge.core.BadgeAssets
import io.github.nghorbani.ledbadge.core.Bitmap1
import io.github.nghorbani.ledbadge.core.SpriteNameProblem
import io.github.nghorbani.ledbadge.studio.BadgeSender
import io.github.nghorbani.ledbadge.studio.StudioModel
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

    /** One change to the drawings at a time: a sprite saved during the first load lands after it. */
    private val drawings = Mutex()

    init {
        viewModelScope.launch {
            // The font, drawings and presets load off the main thread before the first compile.
            drawings.withLock {
                emojiChoices.value = withContext(Dispatchers.Default) {
                    graph.loadOwnSprites()
                    graph.compiler
                    graph.presets
                    EmojiChoice.all(graph.assets)
                }
            }
            model.open()
            model.checkForUpdate()
        }
    }

    /** Every sprite name in use, built-in and own; a new sprite needs another. */
    val spriteNames: Set<String> get() = graph.assets.sprites.keys

    /**
     * Adds a sprite drawn in the pixel editor: null when added, else why the name cannot be used. The
     * emoji bar shows it and the open project is drawn again, so a shortcode already typed lights up.
     * Once started it runs to the end even when the editor goes (a rotation): a sprite on disk is
     * always in the bar too.
     */
    suspend fun addSprite(name: String, image: Bitmap1): SpriteNameProblem? = withContext(NonCancellable) {
        drawings.withLock {
            val problem = graph.addSprite(name, image)
            if (problem == null) {
                emojiChoices.value = withContext(Dispatchers.Default) { EmojiChoice.all(graph.assets) }
                model.redraw()
            }
            problem
        }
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
