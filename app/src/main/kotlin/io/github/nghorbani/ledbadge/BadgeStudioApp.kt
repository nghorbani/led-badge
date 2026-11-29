package io.github.nghorbani.ledbadge

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import io.github.nghorbani.ledbadge.core.BadgeAssets
import io.github.nghorbani.ledbadge.core.BankRenderer
import io.github.nghorbani.ledbadge.core.Bitmap1
import io.github.nghorbani.ledbadge.core.Project
import io.github.nghorbani.ledbadge.core.ProjectCompiler
import io.github.nghorbani.ledbadge.core.SpriteNameProblem
import io.github.nghorbani.ledbadge.core.TextLayout
import io.github.nghorbani.ledbadge.data.PrefsLastSentStore
import io.github.nghorbani.ledbadge.data.PrefsUpdateStateStore
import io.github.nghorbani.ledbadge.data.ProjectStore
import io.github.nghorbani.ledbadge.data.SpriteLibrary
import io.github.nghorbani.ledbadge.render.PaintGlyphRasterizer
import io.github.nghorbani.ledbadge.send.SendLedger
import io.github.nghorbani.ledbadge.studio.StudioSession
import io.github.nghorbani.ledbadge.update.GitHubReleaseSource
import io.github.nghorbani.ledbadge.update.UpdateChecker
import io.github.nghorbani.ledbadge.usb.BadgeUsb
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class BadgeStudioApp : Application() {
    val graph: AppGraph by lazy { AppGraph(this) }
}

/**
 * One of each for the whole process. The project store and the update check must exist once per
 * process (their locks and guards live in the instance), and the update request runs in [scope],
 * which outlives every screen.
 */
class AppGraph(app: Application) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val prefs = app.getSharedPreferences("badge-studio", Context.MODE_PRIVATE)
    val versionName: String = app.packageManager.getPackageInfo(app.packageName, 0).versionName ?: "0.0.0"

    /** The font and the built-in drawings; loading them takes a moment, so the Studio warms them off the main thread. */
    val builtIn: BadgeAssets by lazy { BadgeAssets.load() }
    val presets: List<Project> by lazy { listOf(BadgeAssets.preset("A"), BadgeAssets.preset("B")) }

    /** Own sprites: one library for the process, like the project store. */
    val library: SpriteLibrary by lazy { SpriteLibrary(File(app.filesDir, "library.json"), builtIn.sprites.keys) }

    /** The drawings in use, built-in and own, with the renderer and compiler that draw them. */
    class Drawing(val assets: BadgeAssets) {
        val renderer = BankRenderer(TextLayout(assets, PaintGlyphRasterizer()))
        val compiler = ProjectCompiler(renderer)
    }

    /** The current drawings; the built-ins alone until [loadOwnSprites] has run. */
    private val drawing = Reloadable { Drawing(builtIn) }
    val assets: BadgeAssets get() = drawing.current.assets
    val renderer: BankRenderer get() = drawing.current.renderer
    val compiler: ProjectCompiler get() = drawing.current.compiler

    /** Draws with the built-ins and the own sprites in the library from now on. */
    suspend fun loadOwnSprites() = drawing.reload { Drawing(builtIn.withOwnSprites(library.load())) }

    /** Adds an own sprite and draws with it: null when added, else why the name cannot be used. */
    suspend fun addSprite(name: String, image: Bitmap1): SpriteNameProblem? =
        library.add(name, image).also { if (it == null) loadOwnSprites() }

    /** Gives the own sprite [name] new lights and draws with them: false when no own sprite has the name. */
    suspend fun replaceSprite(name: String, image: Bitmap1): Boolean =
        library.replace(name, image).also { if (it) loadOwnSprites() }

    /** Removes the own sprite [name]; its shortcodes show as plain text from now on. False when there is none. */
    suspend fun deleteSprite(name: String): Boolean =
        library.delete(name).also { if (it) loadOwnSprites() }

    val store = ProjectStore(File(app.filesDir, "projects"))
    val ledger = SendLedger(PrefsLastSentStore(prefs))
    val updates = UpdateChecker(GitHubReleaseSource(versionName), PrefsUpdateStateStore(prefs), versionName, scope)
    val usb = BadgeUsb(app)
    val session: StudioSession = PrefsStudioSession(prefs)
}

/** The project and bank the Studio reopens on and the closed tip, kept across starts. */
private class PrefsStudioSession(private val prefs: SharedPreferences) : StudioSession {
    override var projectId: String?
        get() = prefs.getString(PROJECT, null)
        set(value) = prefs.edit { putString(PROJECT, value) }

    override var bank: Int
        get() = prefs.getInt(BANK, 0)
        set(value) = prefs.edit { putInt(BANK, value) }

    override var tipDismissed: Boolean
        get() = prefs.getBoolean(TIP, false)
        set(value) = prefs.edit { putBoolean(TIP, value) }

    private companion object {
        const val PROJECT = "studio.project"
        const val BANK = "studio.bank"
        const val TIP = "studio.tipDismissed"
    }
}
