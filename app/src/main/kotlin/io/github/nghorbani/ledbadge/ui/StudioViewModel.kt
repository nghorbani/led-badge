package io.github.nghorbani.ledbadge.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.nghorbani.ledbadge.BadgeStudioApp
import io.github.nghorbani.ledbadge.studio.BadgeSender
import io.github.nghorbani.ledbadge.studio.StudioModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The Studio's [StudioModel] in the screen's lifetime; the app graph outlives it. */
class StudioViewModel(application: Application) : AndroidViewModel(application) {
    private val graph = (application as BadgeStudioApp).graph

    val model = StudioModel(
        scope = viewModelScope,
        store = graph.store,
        presets = { graph.presets },
        compiler = graph.compiler,
        renderer = graph.renderer,
        ledger = graph.ledger,
        sender = BadgeSender { buffer, progress -> graph.usb.send(buffer, onProgress = progress) },
        connected = { graph.usb.findBadge() != null },
        session = graph.session,
        updates = graph.updates,
    )

    init {
        viewModelScope.launch {
            // The font, drawings and presets load off the main thread before the first compile.
            withContext(Dispatchers.Default) {
                graph.compiler
                graph.presets
            }
            model.open()
            model.checkForUpdate()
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
